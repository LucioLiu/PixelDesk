package home.desk.clock;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import org.json.*;
import java.io.*;
import java.util.*;

final class Desk {
    final List<Node> devices=new ArrayList<>();
    final JSONObject skin,meters,header,deviceSkins;
    final JSONArray actions;
    final int pollMs;
    private final Context context;
    private final File files;
    Desk(Context context) throws Exception {
        this.context=context;
        files=context.getExternalFilesDir(null);
        boolean standalone=files!=null && !new File(files,"desk.json").exists();
        JSONObject cfg=standalone ? new JSONObject().put("devices",new JSONArray())
                : new JSONObject(text(open("desk.json")));
        JSONObject layout=new JSONObject(text(open("layout.json")));
        header=cfg.has("header")?cfg.getJSONObject("header"):layout.getJSONObject("header");
        actions=cfg.has("actions")?cfg.getJSONArray("actions"):layout.getJSONArray("actions");
        skin=new JSONObject(text(open(cfg.optString("theme","skins/studio.json"))));
        deviceSkins=cfg.optJSONObject("deviceSkins");
        meters=new JSONObject(text(open(cfg.optString("meters","skins/meters.json"))));
        pollMs=1000*Math.min(300,Math.max(2,cfg.optInt("pollSeconds",4)));
        JSONArray nodes=cfg.getJSONArray("devices");
        HashSet<String> ids=new HashSet<>();
        for(int i=0;i<nodes.length();i++){
            Node node=new Node(nodes.getJSONObject(i),context.getSharedPreferences("Panel",0));
            if(!ids.add(node.id))throw new IOException("重复设备 ID");
            devices.add(node);
        }
        if(!standalone && devices.isEmpty())throw new IOException("设备列表为空");
    }
    private InputStream open(String path) throws IOException {
        if(path.startsWith("/")||path.contains(".."))throw new IOException("配置资源路径无效");
        File local=new File(files,path);
        return local.isFile()?new FileInputStream(local):context.getAssets().open(path);
    }
    JSONObject sprite(String type) throws Exception {
        if(deviceSkins!=null && deviceSkins.has(type)){
            return new JSONObject(text(open(deviceSkins.getString(type))));
        }
        return skin.getJSONObject("sprites").getJSONObject(type);
    }
    Bitmap bitmap(String path) throws IOException {
        try(InputStream stream=open(path)){
            Bitmap b=BitmapFactory.decodeStream(stream);if(b==null)throw new IOException("皮肤图无法读取");return b;
        }
    }
    static String text(InputStream stream) throws IOException {
        try(BufferedReader r=new BufferedReader(new InputStreamReader(stream,"UTF-8"))){
            StringBuilder b=new StringBuilder();String line;while((line=r.readLine())!=null)b.append(line);return b.toString();
        }
    }
    static class Node {
        final String id,name,type;
        final SharedPreferences prefs;final String prefix;
        final ConnectionSettings connections;
        ConnectionPoll poller;
        StatusRoute currentRoute;
        boolean retrying;
        long lastSuccess, lastQuotaAt;
        private long lastSaved;
        String state="unknown", connectionDetail="";
        JSONArray recent,live=new JSONArray(),limits;
        JSONArray sourceUnread=new JSONArray();
        JSONArray tasks;
        final JSONObject entries;
        Node(JSONObject cfg,SharedPreferences prefs)throws IOException,JSONException{
            this.prefs=prefs;id=cfg.getString("id");prefix="node."+id+".";
            name=cfg.getString("name");type=cfg.optString("skin","desktop");
            connections=new ConnectionSettings(cfg,prefs,prefix);
            entries=cfg.optJSONObject("agentEntries");
            int legacy=cfg.optInt("legacyIndex",-1);
            recent=new JSONArray(prefs.getString(prefix+"recent",legacy<0?"[]":prefs.getString("threads-v2-"+legacy,"[]")));
            limits=new JSONArray(prefs.getString(prefix+"limits",legacy<0?"[]":prefs.getString("limits"+legacy,"[]")));
            lastSuccess=prefs.getLong(prefix+"lastSuccess",0);
            lastSaved=lastSuccess;
            try {
                JSONObject cached=new JSONObject(prefs.getString(prefix+"snapshot","{}"));
                JSONArray previousLive=cached.optJSONArray("live");
                if(previousLive!=null)live=previousLive;
                tasks=cached.optJSONArray("tasks");
            } catch(JSONException ignored) {}
        }
        void update(JSONObject msg)throws JSONException{
            state=msg.getString("state");
            recent=msg.getJSONArray("recent");
            live=msg.getJSONArray("live");
            tasks=msg.optJSONArray("tasks");
            if(msg.has("quotas"))applyUnread(msg);
            else if(!quotasCurrent(android.os.SystemClock.elapsedRealtime()))sourceUnread=new JSONArray();
            lastSuccess=System.currentTimeMillis();
            String cache=new JSONObject().put("live",live).put("tasks",tasks).toString();
            String recentText=recent.toString();
            boolean changed=!cache.equals(prefs.getString(prefix+"snapshot","")) ||
                    !recentText.equals(prefs.getString(prefix+"recent",""));
            if(changed || lastSuccess-lastSaved>=60_000){
                prefs.edit().putString(prefix+"snapshot",cache).putString(prefix+"recent",recentText)
                        .putLong(prefix+"lastSuccess",lastSuccess).apply();
                lastSaved=lastSuccess;
            }
            updateLamps();
        }
        void updateDirectMetadata(JSONObject snapshot){
            limits=snapshot.optJSONArray("quotas");
            applyUnread(snapshot);
            updateLamps();
            lastQuotaAt=android.os.SystemClock.elapsedRealtime();
            String value=limits.toString();
            if(!value.equals(prefs.getString(prefix+"limits","")))prefs.edit().putString(prefix+"limits",value).apply();
        }
        private void applyUnread(JSONObject snapshot){
            JSONArray unread=snapshot.optJSONArray("unread");
            sourceUnread=unread==null?new JSONArray():unread;
        }
        void markOffline(String detail){
            state="offline";
            connectionDetail=detail;
            events.reconnect();
            if(lastSuccess!=lastSaved){
                prefs.edit().putLong(prefix+"lastSuccess",lastSuccess).apply();
                lastSaved=lastSuccess;
            }
        }
        boolean online(){return !"unknown".equals(state)&&!"offline".equals(state);}
        boolean quotasCurrent(long now){
            return online() && lastQuotaAt>0 && now-lastQuotaAt<=2*ConnectionPoll.PROBE_INTERVAL_MS+10_000;
        }
        static final class TaskLamp {
            final String id,state;

            TaskLamp(String id,String state){
                this.id=id;this.state=state;
            }
        }
        final ArrayList<TaskLamp> lamps=new ArrayList<>();
        void updateLamps(){
            Map<String,TaskLamp> next=new LinkedHashMap<>();
            if(tasks!=null){
                for(int i=0;i<tasks.length();i++){
                    JSONObject task=tasks.optJSONObject(i);
                    if(task==null)continue;
                    String status=task.optString("status"),id=task.optString("id");
                    if(status.equals("running")||status.equals("waiting"))
                        next.put(id,new TaskLamp(id,status.equals("waiting")?"wait":"busy"));
                }
            }else{
                for(int i=0;i<live.length();i++){
                    JSONArray task=live.optJSONArray(i);
                    if(task!=null){
                        String id="legacy:"+task.optString(0)+":"+i;
                        next.put(id,new TaskLamp(id,task.optInt(1)>0?"wait":"busy"));
                    }
                }
            }
            for(int i=0;i<sourceUnread.length();i++){
                JSONArray task=sourceUnread.optJSONArray(i);
                if(task==null)continue;
                String id=task.optString(0),status=task.optString(1);
                if("failed".equals(status)||"completed".equals(status))
                    next.putIfAbsent(id,new TaskLamp(id,status.equals("failed")?"error":"done"));
            }
            // Select active tasks first, then unread receipts, and retain their existing positions.
            int count=0;
            for(Iterator<String> ids=next.keySet().iterator();ids.hasNext();){
                ids.next();
                if(++count>10)ids.remove();
            }
            for(int i=0;i<lamps.size();i++){
                TaskLamp old=lamps.get(i);
                if(old==null)continue;
                TaskLamp fresh=next.remove(old.id);
                if(fresh==null||!old.state.equals(fresh.state))lamps.set(i,fresh);
            }
            for(TaskLamp fresh:next.values()){
                int hole=lamps.indexOf(null);
                if(hole<0)lamps.add(fresh);else lamps.set(hole,fresh);
            }
            while(!lamps.isEmpty()&&lamps.get(lamps.size()-1)==null)lamps.remove(lamps.size()-1);
        }
        List<JSONArray> unread(){
            List<JSONArray> rows=new ArrayList<>();
            if(!state.equals("offline"))for(int i=0;i<sourceUnread.length();i++){
                JSONArray row=sourceUnread.optJSONArray(i);
                if(row!=null)rows.add(row);
            }
            return rows;
        }
        final TaskEvents events=new TaskEvents();
        int taskCue(){
            events.completedThisSnapshot=false;
            boolean hasWait=false;
            if(tasks!=null)for(int i=0;i<tasks.length();i++){
                JSONObject task=tasks.optJSONObject(i);
                if(task==null)continue;
                String id="id:"+task.optString("id");
                if("waiting".equals(task.optString("status"))){
                    events.waitFor(id);hasWait=true;
                }else events.clearWait(id);
            }
            if(!hasWait&&"wait".equals(state))events.waitFor("host");
            else events.clearWait("host");
            // Recent receipts remain visible even if the same thread starts another turn.
            for(int i=0;i<recent.length();i++){
                JSONArray row=recent.optJSONArray(i);
                if(row==null)continue;
                String status=row.optString(1);
                if("completed".equals(status)||"failed".equals(status))
                    events.finished(row.optString(0),row.optString(4,row.optString(2)),"failed".equals(status));
            }
            return events.finishSnapshot();
        }
        String indicator(){
            if(state.equals("offline")||state.equals("unknown"))return state;
            if(state.equals("wait")||state.equals("busy"))return state;
            List<JSONArray> rows=unread();for(JSONArray r:rows)if("failed".equals(r.optString(1)))return "error";
            if(recent.length()>0){
                JSONArray last=recent.optJSONArray(0);
                if(last!=null&&"failed".equals(last.optString(1)))try{
                    long age=System.currentTimeMillis()-java.time.Instant.parse(last.optString(2)).toEpochMilli();
                    if(age>=0&&age<60000)return "error";
                }catch(java.time.DateTimeException ignored){}
            }
            if(state.equals("busy")||state.equals("done"))return state;
            return rows.isEmpty()?"idle":"done";
        }
    }
}
