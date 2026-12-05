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
        JSONObject cfg=new JSONObject(text(open("desk.json")));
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
        if(devices.isEmpty())throw new IOException("设备列表为空");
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
        final String id,name,type,host,key;final int port;
        final SharedPreferences prefs;final String prefix;
        String state="unknown", connectionDetail="";
        JSONArray recent,live=new JSONArray(),limits;
        JSONArray sourceUnread=new JSONArray();
        JSONArray tasks;
        final JSONObject entries;
        Node(JSONObject cfg,SharedPreferences prefs)throws JSONException{
            this.prefs=prefs;id=cfg.getString("id");prefix="node."+id+".";
            name=cfg.getString("name");type=cfg.optString("skin","desktop");host=cfg.getString("host");key=cfg.getString("key");port=cfg.optInt("port",13774);
            entries=cfg.optJSONObject("agentEntries");
            int legacy=cfg.optInt("legacyIndex",-1);
            recent=new JSONArray(prefs.getString(prefix+"recent",legacy<0?"[]":prefs.getString("threads-v2-"+legacy,"[]")));
            limits=new JSONArray(prefs.getString(prefix+"limits",legacy<0?"[]":prefs.getString("limits"+legacy,"[]")));
        }
        void update(JSONObject msg)throws JSONException{
            JSONArray r=msg.getJSONArray("recent"), l=msg.getJSONArray("live"), q=msg.getJSONArray("quotas");
            String next=msg.getString("state");SharedPreferences.Editor e=prefs.edit();
            sourceUnread=msg.optJSONArray("unread");
            if(sourceUnread==null)sourceUnread=new JSONArray();
            if(!r.toString().equals(prefs.getString(prefix+"recent","")))e.putString(prefix+"recent",r.toString());
            if(!q.toString().equals(prefs.getString(prefix+"limits","")))e.putString(prefix+"limits",q.toString());
            tasks=msg.optJSONArray("tasks");
            e.apply();state=next;recent=r;live=l;limits=q;
            updateLamps();
        }
        static final class TaskLamp {
            final String id,state;
            final long ends,changed;
            TaskLamp(String id,String state,long ends,long changed){
                this.id=id;this.state=state;this.ends=ends;this.changed=changed;
            }
        }
        final ArrayList<TaskLamp> lamps=new ArrayList<>();
        void updateLamps(){
            long now=System.currentTimeMillis();
            Map<String,TaskLamp> next=new LinkedHashMap<>();
            if(tasks!=null){
                for(int i=0;i<tasks.length();i++){
                    JSONObject task=tasks.optJSONObject(i);
                    if(task==null)continue;
                    String status=task.optString("status"),id=task.optString("id");
                    if(status.equals("running")||status.equals("waiting"))
                        next.put(id,new TaskLamp(id,status.equals("waiting")?"wait":"busy",Long.MAX_VALUE,0));
                }
            }else{
                for(int i=0;i<live.length();i++){
                    JSONArray task=live.optJSONArray(i);
                    if(task!=null){
                        String id="legacy:"+task.optString(0)+":"+i;
                        next.put(id,new TaskLamp(id,task.optInt(1)>0?"wait":"busy",Long.MAX_VALUE,0));
                    }
                }
            }
            for(int i=0;i<recent.length();i++){
                JSONArray task=recent.optJSONArray(i);
                if(task==null)continue;
                String id=task.optString(0),status=task.optString(1);
                if(next.containsKey(id)||!("failed".equals(status)||"completed".equals(status)))continue;
                try{
                    long end=java.time.Instant.parse(task.optString(2)).toEpochMilli()+60000;
                    if(end>now)next.put(id,new TaskLamp(id,status.equals("failed")?"error":"done",end,now));
                }catch(java.time.DateTimeException ignored){}
            }
            for(int i=0;i<lamps.size();i++){
                TaskLamp old=lamps.get(i);
                if(old==null)continue;
                TaskLamp fresh=next.remove(old.id);
                if(fresh==null && old.ends!=Long.MAX_VALUE && old.ends>now)continue;
                if(fresh==null||!old.state.equals(fresh.state)||old.ends!=fresh.ends)lamps.set(i,fresh);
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
                    events.finished(row.optString(0),row.optString(2),"failed".equals(status));
            }
            return events.finishSnapshot();
        }
        String indicator(){
            if(state.equals("offline")||state.equals("unknown"))return state;
            if(state.equals("wait"))return "wait";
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
