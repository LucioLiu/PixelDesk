package home.desk.clock;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.net.URI;
import java.util.*;

final class AgentSheet {
    final Panel panel;
    final Desk.Node node;
    final Dialog dialog;
    final LinearLayout rows;
    TextView status;
    Button retry;
    String last="";
    AgentSheet(Panel panel,Desk.Node node){
        this.panel=panel; this.node=node; dialog=new Dialog(panel); rows=panel.col();
    }
    void show(){
        LinearLayout page=panel.col();page.setBackground(panel.surface(Panel.BG,16));panel.pad(page,16,16);
        LinearLayout header=new LinearLayout(panel);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=panel.text(node.name+panel.lang("  /  任务","  /  Tasks"),21,Panel.INK);
        title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        retry=panel.refreshButton(()->panel.retry(node));
        header.addView(retry,panel.dp(panel.english?84:62),-1);
        page.addView(header,-1,panel.dp(48));
        status=panel.text("",14,Panel.MUTED);panel.pad(status,0,8);
        page.addView(status,-1,-2);
        ScrollView scroll=new ScrollView(panel);scroll.addView(rows);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bar=new LinearLayout(panel);page.addView(bar,-1,panel.dp(42));
        panel.button(bar,panel.lang("返回","Back"),dialog::dismiss);
        panel.button(bar,panel.lang("未读回执","Unread"),()->{dialog.dismiss();panel.inbox(node,false);});
        panel.button(bar,panel.lang("连接设置","Connection"),()->panel.editConnections(node));
        dialog.setOnDismissListener(d->{if(panel.agentSheet==this)panel.agentSheet=null;});
        dialog.setContentView(page);Window w=dialog.getWindow();w.setBackgroundDrawableResource(android.R.color.transparent);w.setGravity(Gravity.BOTTOM);dialog.show();
        w.setLayout(-1,Math.min(panel.getResources().getDisplayMetrics().heightPixels*4/5,panel.dp(600)));refresh();
    }
    void refresh(){
        boolean offline=!node.online();
        retry.setEnabled(panel.manualChecks.isEmpty());
        retry.setAlpha(retry.isEnabled()?1f:.6f);
        retry.setText(node.retrying?panel.lang("重试中","Retrying"):offline?panel.lang("重试","Retry"):panel.lang("刷新","Refresh"));
        String updated=node.lastSuccess>0?panel.stamp(java.time.Instant.ofEpochMilli(node.lastSuccess).toString()):"";
        if(node.retrying)status.setText(panel.lang("正在重新获取任务状态…","Checking task status…"));
        else if(!offline)status.setText(node.currentRoute.label+panel.lang(" · 更新于 "," · Updated at ")+updated);
        else if("unknown".equals(node.state))status.setText(panel.lang("正在连接设备…","Connecting to device…"));
        else status.setText(panel.lang("连接失败，正在自动重试","Connection failed. Retrying automatically"));
        if(offline&&!updated.isEmpty())status.append(panel.lang("\n上次更新 ","\nLast updated ")+updated);
        String key=node.state+"|"+node.connectionDetail+"|"+node.sourceUnread+"|"+node.tasks+"|"+(node.tasks==null?node.live.toString()+node.recent:"");
        if(last.equals(key))return;last=key;rows.removeAllViews();
        if(offline){
            if(!node.connectionDetail.isEmpty())panel.card(rows,panel.lang("连接详情","Connection details"),node.connectionDetail,null);
            if(node.lastSuccess==0&&node.recent.length()==0)return;
            rows.addView(panel.text(panel.lang("上次取得的任务状态","Last known tasks"),15,Panel.MUTED),-1,panel.dp(40));
        }
        for(JSONArray r:node.unread()){
            if("failed".equals(r.optString(1)))panel.card(rows,panel.lang("来源报告任务失败 · 在原工具查看错误详情","Task failed · open the source for details"),r.optString(3),null);
        }
        Map<String,List<JSONObject>> groups=new LinkedHashMap<>();
        if(node.tasks!=null)for(int i=0;i<node.tasks.length();i++){
            JSONObject t=node.tasks.optJSONObject(i);if(t!=null)groups.computeIfAbsent(t.optString("agent","Agent"),k->new ArrayList<>()).add(t);
        }
        if(node.entries!=null)node.entries.keys().forEachRemaining(k->groups.computeIfAbsent(k,x->new ArrayList<>()));
        if(node.tasks==null){
            List<JSONObject> old=groups.computeIfAbsent("T3",k->new ArrayList<>());
            for(int i=0;i<node.live.length();i++){
                JSONArray r=node.live.optJSONArray(i);if(r!=null)addLegacy(old,r.optString(0),r.optInt(1)>0?"waiting":"running");
            }
            for(int i=0;i<node.recent.length();i++){
                JSONArray r=node.recent.optJSONArray(i);if(r!=null)addLegacy(old,r.optString(3),"failed".equals(r.optString(1))?"failed":"completed");
            }
        }
        if(groups.isEmpty())rows.addView(panel.text(offline?panel.lang("上次暂无任务","No tasks at last update"):
                panel.lang("设备在线，暂无任务","Device online · no tasks"),16,Panel.MUTED));
        for(String agent:groups.keySet()){
            JSONObject entry=node.entries==null?null:node.entries.optJSONObject(agent);
            URI home=url(entry==null?"":entry.optString("url"));
            String pkg=entry==null?("T3".equals(agent)?"com.t3tools.t3code":""):entry.optString("package");
            LinearLayout heading=new LinearLayout(panel);rows.addView(heading,-1,panel.dp(46));
            heading.addView(panel.text(agent,18,Panel.MINT),new LinearLayout.LayoutParams(0,-1,2));
            if(home!=null||!pkg.isEmpty())panel.button(heading,panel.lang("打开 ↗","Open ↗"),()->{if(home!=null)open(home);else panel.launchApp(pkg);});
            if(groups.get(agent).isEmpty())rows.addView(panel.text(panel.lang("暂无任务","No tasks"),14,Panel.MUTED));
            for(JSONObject task:groups.get(agent)){
                URI link=url(task.optString("web_url"));
                boolean direct=home!=null&&link!=null&&home.resolve("/").equals(link.resolve("/"));
                String status=task.optString("status");
                String label;
                switch(status){case "waiting":label=panel.lang("?  等你答复","?  Needs input");break;case "running":label=panel.lang("▶  进行中","▶  Running");break;case "completed":label=panel.lang("✓  已完成","✓  Completed");break;case "failed":label=panel.lang("!  失败","!  Failed");break;default:label=panel.lang("状态未知","Unknown");}
                panel.card(rows,label+(direct?"    ↗":""),task.optString("title"),null);
                if(direct)rows.getChildAt(rows.getChildCount()-1).setOnClickListener(v->open(link));
            }
        }
    }
    static void addLegacy(List<JSONObject> list,String title,String status){
        try{list.add(new JSONObject().put("title",title).put("status",status));}catch(JSONException e){throw new IllegalStateException(e);}
    }
    static URI url(String text){
        try{URI u=new URI(text);return ("https".equalsIgnoreCase(u.getScheme())||"http".equalsIgnoreCase(u.getScheme()))&&u.getHost()!=null&&u.getUserInfo()==null?u:null;}catch(Exception e){return null;}
    }
    void open(URI u){
        try{panel.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(u.toASCIIString())));}
        catch(android.content.ActivityNotFoundException e){Toast.makeText(panel,panel.lang("没有可打开此链接的应用","No app for this link"),Toast.LENGTH_SHORT).show();}
    }
}
