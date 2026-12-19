package home.desk.clock;
import android.app.Dialog;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import android.graphics.*;
import android.view.View;
import org.json.*;
import java.util.Locale;

final class Meter extends View {
    final Panel panel;final JSONArray item,icon;final String name,value,period;
    final int color,percent;final boolean stale;
    final Paint p=new Paint();
    static final String[] DIGITS={"111101101101111","010110010010111","111001111100111","111001111001111","101101111001001","111100111001111","111100111101111","111001001001001","111101111101111","111101111001111"};
    static String reason(JSONArray item){
        JSONObject meta=item.optJSONObject(4);
        return meta==null?"":meta.optString("reason");
    }
    static String status(Panel panel,JSONArray item){
        switch(reason(item)){
            case "usage_access":return panel.lang("电脑未开启用量","Enable on PC");
            case "update_antigravity":return panel.lang("电脑版本过旧","Update on PC");
            case "google_login":return panel.lang("电脑需登录","Sign in on PC");
            case "retry_provider":return panel.lang("读取失败","Read failed");
        }
        if(item.optString(1).isEmpty())return panel.lang("暂无数据","No data");
        if(item.optString(3).contains("离线"))return panel.lang("离线缓存","Offline");
        if(item.optString(3).contains("过期"))return panel.lang("上次读数","Last reading");
        return "";
    }
    Meter(Panel panel,JSONArray item,JSONObject opts){
        super(panel);this.panel=panel;this.item=item;if(opts==null)opts=new JSONObject();
        name=opts.optString("short",item.optString(0));icon=opts.optJSONArray("icon");
        int tint;try{tint=Color.parseColor(opts.optString("color","#9ccec1"));}catch(Exception e){tint=Panel.MINT;}color=tint;
        String prefer=opts.optString("prefer","weekly").toLowerCase(Locale.ROOT);
        String note=item.optString(3,"");JSONArray wins=item.optJSONArray(2),selected=null;
        if(wins!=null)for(int i=0;i<wins.length();i++){
            JSONArray w=wins.optJSONArray(i);if(w==null)continue;
            if(selected==null||w.optString(0).toLowerCase(Locale.ROOT).contains(prefer))selected=w;

        }

        stale=note.contains("过期")||note.contains("离线");percent=selected==null?-1:selected.optInt(1,-1);
        if(selected!=null){
            value=Integer.toString(percent);
            period=selected.optString(0).replace("Go · ","").replace("Weekly",panel.lang("周","Week")).replace("Monthly",panel.lang("月","Month")).replace("Session",panel.lang("时段","Session"));
        }else{
            String money=note.split(" · ")[0].trim();
            value=money.matches(".*(USD|CNY) [0-9.]+")?money.substring(money.lastIndexOf(' ')+1):"—";
            period=money.contains("USD")?"USD":money.contains("CNY")?"CNY":"";
        }
        setContentDescription(name+" "+period+" "+value+(percent>=0?"%":"")+" "+status(panel,item));setFocusable(true);
        setOnClickListener(v->showDetails());
    }
    String localTime(String iso){
        try{return OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(panel.lang("M月d日  HH:mm","MMM d  HH:mm")));}
        catch(Exception ignored){return "";}
    }
    String windowName(String raw){
        return raw.replace("Go · ","").replace("Weekly",panel.lang("每周","Weekly")).replace("Monthly",panel.lang("每月","Monthly")).replace("Session",panel.lang("滚动时段","Session"));
    }
    void showDetails(){
        Dialog dialog=new Dialog(panel);
        LinearLayout sheet=panel.col();panel.pad(sheet,20,16);sheet.setBackground(panel.surface(Panel.BG,16));
        TextView heading=panel.text(item.optString(0),23,color);
        heading.setTypeface(Typeface.create("sans-serif-medium",0));
        sheet.addView(heading,-1,panel.dp(42));
        LinearLayout rows=panel.col();ScrollView scroll=new ScrollView(panel);scroll.addView(rows);
        JSONArray windows=item.optJSONArray(2);
        int count=windows==null?0:windows.length();
        if(item.optString(1).isEmpty()){
            String guide;
            String service=item.optString(0).equals("OpenCode Go")?"OpenCode":item.optString(0);
            switch(reason(item)){
                case "usage_access":
                    guide=panel.lang("电脑还没允许 T3 Code 查询剩余额度。\n在电脑打开 T3 Code 设置，找到 "+service+"，开启「用量访问」。看到额度后，回这里点「刷新主机」。",
                        "On your computer, open T3 Code settings, find "+service+" and enable Usage access. Once limits appear, tap Refresh hosts here.");break;
                case "update_antigravity":
                    guide=panel.lang("电脑上的 Antigravity 版本太旧，无法查询额度。\n在电脑打开 T3 Code 设置，找到 Antigravity 并更新。完成后回这里点「刷新主机」。",
                        "On your computer, update Antigravity in T3 Code settings, then tap Refresh hosts here.");break;
                case "google_login":
                    guide=panel.lang("在电脑打开 T3 Code 设置，找到 Antigravity，用 Google 账号登录。看到额度后，回这里点「刷新主机」。",
                        "Sign in with Google for Antigravity in T3 Code settings on your computer, then tap Refresh hosts.");break;
                case "retry_provider":
                    guide=panel.lang("电脑上的 T3 Code 查询失败。请先在电脑刷新 "+service+" 的状态，再回这里点「刷新主机」。",
                        "In T3 Code on your computer, refresh "+service+" status, then tap Refresh hosts here.");break;
                default:
                    guide=panel.lang("电脑没有返回额度。先点「刷新主机」。仍无数据时，请在电脑检查 "+service+" 的登录状态和 PixelDesk 用量配置。",
                        "Tap Refresh hosts. If no data appears, check "+service+" sign-in and PixelDesk usage settings on the host.");
            }
            rows.addView(panel.text(guide,16,Panel.AMBER));
        }else if(count>0){
            for(int i=0;i<count;i++){
                JSONArray w=windows.optJSONArray(i);if(w==null)continue;
                String reset=localTime(w.optString(2));
                detailRow(rows,windowName(w.optString(0)),w.optInt(1)+"%",reset.isEmpty()?panel.lang("重置时间待来源更新","Reset time unavailable"):panel.lang("重置  ","Resets  ")+reset);
            }
        }else{
            JSONObject meta=item.optJSONObject(4);
            String expiry=meta==null?"":localTime(meta.optString("expiresAt"));
            String timing=expiry.isEmpty()?(item.optString(3).contains("估算")?panel.lang("本期到期时间待更新","Expiry unavailable"):""):panel.lang("本期到期  ","Expires  ")+expiry;
            detailRow(rows,item.optString(3).contains("估算")?panel.lang("估算余额","Estimated balance"):panel.lang("账户余额","Balance"),period+" "+value,timing);
        }
        sheet.addView(scroll,-1,Math.min(panel.dp(count==0&&item.optString(1).isEmpty()?150:78*Math.max(1,count)),panel.getResources().getDisplayMetrics().heightPixels/2));
        String time=localTime(item.optString(1));
        sheet.addView(panel.text((stale?(item.optString(3).contains("离线")?panel.lang("设备离线 · ","Device offline · "):panel.lang("数据待刷新 · ","Stale · ")):"")+(time.isEmpty()?panel.lang("暂未取得数据","No data yet"):panel.lang("更新于 ","Updated ")+time),13,Panel.MUTED),-1,panel.dp(36));
        LinearLayout controls=new LinearLayout(panel);sheet.addView(controls,-1,panel.dp(40));panel.button(controls,panel.lang("刷新主机","Refresh hosts"),()->{dialog.dismiss();panel.retry(null);});
        panel.button(controls,panel.lang("关闭","Close"),dialog::dismiss);
        dialog.setContentView(sheet);Window win=dialog.getWindow();win.setBackgroundDrawableResource(android.R.color.transparent);win.setGravity(Gravity.BOTTOM);
        dialog.show();win.setLayout(-1,-2);
    }
    void detailRow(LinearLayout rows,String label,String amount,String timing){
        LinearLayout tile=panel.col();panel.pad(tile,12,5);tile.setBackground(panel.surface(Panel.PAPER,8));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,panel.dp(72));lp.bottomMargin=panel.dp(6);rows.addView(tile,lp);
        LinearLayout line=new LinearLayout(panel);line.setGravity(Gravity.CENTER_VERTICAL);tile.addView(line,-1,panel.dp(35));
        line.addView(panel.text(label,15,Panel.INK),new LinearLayout.LayoutParams(0,-1,1));
        TextView metric=panel.text(amount,21,color);metric.setTypeface(Typeface.create("sans-serif-medium",0));line.addView(metric);
        if(!timing.isEmpty())tile.addView(panel.text(timing,15,Panel.MUTED));
    }
    void box(Canvas c,float x,float y,float w,float h,int col){p.setColor(col);p.setAntiAlias(false);c.drawRect(x,y,x+w,y+h,p);}
    void label(Canvas c,String text,float x,float y,float size,int col){p.setTypeface(Typeface.create("sans-serif-medium",0));p.setColor(col);p.setTextSize(size);p.setAntiAlias(true);c.drawText(text,x,y,p);}
    protected void onDraw(Canvas c){
        float d=getResources().getDisplayMetrics().density,w=getWidth()/d,h=getHeight()/d;
        c.save();c.scale(d,d);
        box(c,3,0,w-6,h,0xff26383c);box(c,0,3,w,h-6,0xff26383c);box(c,4,h-3,w-8,2,0xff31484a);
        float unit=Math.min(2,Math.min(w/58,h/31));float pad=7;
        if(icon!=null){for(int y=0;y<icon.length();y++){String row=icon.optString(y);for(int x=0;x<row.length();x++)if(row.charAt(x)=='1')box(c,pad+x*unit,6+y*unit,unit,unit,color);}}
        label(c,name,icon==null?pad:pad+unit*8+4,6+unit*7,Math.min(13,w/9),Panel.INK);
        if(item.optString(1).isEmpty()){
            label(c,status(panel,item),pad,h*.58f,Math.min(13,(w-14)/7),Panel.AMBER);
            label(c,panel.lang("点此查看步骤 ›","Tap for steps ›"),pad,h-8,11,Panel.INK);
            c.restore();return;
        }
        float base=h*.62f+1, px=Math.min(4,Math.min(h/19,(w-26)/Math.max(14,4*value.length()+5)));
        float x=pad;
        for(char ch:value.toCharArray()){
            if(ch>='0'&&ch<='9'){String bits=DIGITS[ch-'0'];for(int i=0;i<15;i++)if(bits.charAt(i)=='1')box(c,x+i%3*px,base-5*px+i/3*px,px,px,color);x+=4*px;}
            else if(ch=='.'){box(c,x,base-px,px,px,color);x+=2*px;}else{label(c,"—",x,base,18,color);x+=16;}
        }
        if(percent>=0)label(c,"%",x+1,base,12,color);
        String context=status(panel,item);if(context.isEmpty())context=period;label(c,context,pad,h-9,11,Panel.MUTED);
        if(percent>=0){
            float start=Math.max(38,p.measureText(context)+pad+6),bw=(w-start-8)/10;
            for(int k=0;k<10;k++){box(c,start+k*bw,h-16,Math.max(1,bw-1),6,0xff405257);float fill=Math.max(0,Math.min(1,(percent-10*k)/10f));if(fill>0)box(c,start+k*bw,h-16,Math.max(1,bw-1)*fill,6,color);}
        }else if(!period.isEmpty()){box(c,w-19,h-17,9,3,color);box(c,w-17,h-12,9,3,color);}
        c.restore();
    }
}
