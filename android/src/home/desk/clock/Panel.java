package home.desk.clock;

import android.app.*;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

public class Panel extends Activity {
    static final int BG=0xff182328,PAPER=0xff253438,INK=0xfffaf1dd,MUTED=0xffafc0bc,MINT=0xff99dfc5,AMBER=0xfff2c58a;
    Desk desk; Scene scene; LinearLayout side,quotaRows; TextView clock,date,source,connections,battery;
    boolean observingBattery;
    BatteryIcon batteryIcon;
    final Handler main=new Handler(Looper.getMainLooper());
    final ExecutorService workers=Executors.newFixedThreadPool(8);
    final Set<Desk.Node> manualChecks=new HashSet<>();
    int manualTotal,manualSuccess;
    int quotaPage;boolean active;String lastLayout="";
    boolean english;
    Updates updates;
    TextView gear,speaker;
    Button refreshAll;
    ConnectionPoll pairingPoll;
    ConnectionEditor connectionEditor;
    final DeskAudio audio=new DeskAudio(main);
    private android.animation.ValueAnimator sweep;
    void lightSweep(){
        View decor=getWindow().getDecorView();
        android.graphics.drawable.ColorDrawable glow=new android.graphics.drawable.ColorDrawable(0xffa4ffda);
        glow.setAlpha(0);glow.setBounds(0,0,decor.getWidth(),decor.getHeight());
        if(sweep!=null)sweep.cancel();
        decor.getOverlay().add(glow);
        sweep=android.animation.ValueAnimator.ofFloat(0,1);
        sweep.setDuration(6000);sweep.setInterpolator(new android.view.animation.LinearInterpolator());
        sweep.addUpdateListener(a->{
            double phase=(float)a.getAnimatedValue()*6*Math.PI;
            glow.setAlpha((int)(26*(1-Math.cos(phase))));
        });
        sweep.addListener(new android.animation.AnimatorListenerAdapter(){
            public void onAnimationEnd(android.animation.Animator a){decor.getOverlay().remove(glow);}
        });
        sweep.start();
    }
    void updateBadge(){
        if(gear!=null){
            gear.setTextColor(updates.available()?AMBER:INK);
            gear.setText(updates.available()?"⚙•":"⚙");
            gear.setContentDescription(updates.available()?lang("设置，有新版本","Settings, update available"):lang("设置","Settings"));
        }
    }
    protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==701 && getPackageManager().canRequestPackageInstalls())updates.install();
    }
    String lang(String zh,String en){return english?en:zh;}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(false);return t;
    }
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    GradientDrawable surface(int color,int radius){GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;}
    LinearLayout col(){LinearLayout v=new LinearLayout(this);v.setOrientation(1);return v;}
    void button(LinearLayout row,String s,Runnable action){
        TextView t=text(s,15,INK);t.setGravity(17);t.setBackground(surface(PAPER,8));t.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(dp(2),0,dp(2),0);row.addView(t,lp);
    }
    public void onCreate(Bundle saved){
        super.onCreate(saved);updates=new Updates(this);english=getSharedPreferences("Panel",0).getBoolean("english",false);
        if(Build.VERSION.SDK_INT>=29)getWindow().getDecorView().setForceDarkAllowed(false);

        try{desk=new Desk(this);compose();}catch(Exception e){
            desk=null;pairingPage();
        }
        acceptLink(getIntent());
    }
    EditText pairing;
    Dialog pairingDialog;
    boolean standalone(){return desk!=null && desk.devices.isEmpty();}
    void showPairing(){
        if(pairingDialog!=null)return;
        pairingDialog=new Dialog(this);
        pairingPage();
        pairingDialog.setOnDismissListener(d->{
            if(pairingPoll!=null){pairingPoll.cancel();pairingPoll=null;}
            pairingDialog=null;
        });
        pairingDialog.show();
        pairingDialog.getWindow().setLayout((int)(getResources().getDisplayMetrics().widthPixels*.94),-2);
    }
    void pairingPage(){
        LinearLayout page=col();page.setBackgroundColor(BG);pad(page,20,24);page.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(text("PixelDesk",28,INK));
        page.addView(text("连接第一台主机 / Connect a host",18,MINT));
        pairing=new EditText(this);pairing.setSingleLine();pairing.setInputType(129);
        pairing.setHint("配对链接 / Pairing link");page.addView(pairing);
        settingRow(page,"连接 / Connect",()->connectLink(pairing.getText().toString().trim()));
        settingRow(page,"通过 T3 Connect 授权 / Connect via T3",()->editConnections(null));
        settingRow(page,updates.label(),()->updates.check(true));
        ScrollView scroll=new ScrollView(this);scroll.addView(page);
        if(pairingDialog==null)setContentView(scroll);
        else{
            settingRow(page,lang("取消","Cancel"),()->pairingDialog.dismiss());
            pairingDialog.setContentView(scroll);
        }
    }
    protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);acceptLink(intent);
    }
    void acceptLink(Intent intent){
        if(Intent.ACTION_VIEW.equals(intent.getAction())&&intent.getData()!=null&&
                "pixeldesk".equals(intent.getData().getScheme())&&"pair".equals(intent.getData().getHost())){
            if(standalone())showPairing();
            if(desk==null || standalone())pairing.setText(intent.getDataString());
            setIntent(new Intent());
        }
    }
    void connectLink(String raw){
        if(!pairing.isEnabled())return;
        try{
            ConnectionSettings.Direct config=ConnectionSettings.Direct.fromPairingLink(raw);
            JSONObject node=config.toJson().put("host",config.hosts.get(0)).put("id","first")
                    .put("name",config.hosts.get(0)).put("skin","laptop");
            pairing.setEnabled(false);
            pairingPoll=new ConnectionPoll(config.routes(""),workers,main::post,main::postDelayed,SystemClock::elapsedRealtime,new ConnectionPoll.Listener(){
                public void connected(StatusRoute route,JSONObject snapshot){
                    if(isFinishing()||isDestroyed()||(desk!=null&&!standalone()))return;
                    try{saveFirstNode(node);recreate();}
                    catch(IOException|JSONException error){
                        pairing.setEnabled(true);
                        pairing.setError(lang("无法保存配置","Cannot save configuration"));
                    }
                }
                public void offline(Map<StatusRoute,StatusRoute.Problem> problems){
                    pairing.setEnabled(true);
                    pairing.setError(problemSummary(problems));
                }
            });
            pairingPoll.check(true);
        }catch(Exception e){pairing.setError("配对链接无效 / Invalid pairing link");}
    }
    void saveFirstNode(JSONObject node)throws IOException,JSONException{
        File dir=getExternalFilesDir(null);
        if(dir==null)throw new IOException("Missing configuration directory");
        File target=new File(dir,"desk.json");
        java.nio.file.Path temp=java.nio.file.Files.createTempFile(dir.toPath(),"pair",".tmp");
        try{
            byte[] config=new JSONObject().put("devices",new JSONArray().put(node)).toString().getBytes(StandardCharsets.UTF_8);
            java.nio.file.Files.write(temp,config);
            java.nio.file.Files.move(temp,target.toPath());
        }finally{java.nio.file.Files.deleteIfExists(temp);}
        setIntent(new Intent());
    }
    void compose() throws Exception{
        boolean portrait=getResources().getConfiguration().orientation==1;
        LinearLayout root=col();root.setBackgroundColor(BG);setContentView(root);
        LinearLayout header=new LinearLayout(this);pad(header,16,0);header.setGravity(Gravity.CENTER_VERTICAL);
        clock=text("",36,INK);clock.setTypeface(Typeface.create("sans-serif-medium",0));
        if(desk.header.optBoolean("clock",true))header.addView(clock);
        date=text("",16,MUTED);pad(date,12,0);
        boolean showDate=desk.header.optBoolean("date",true);
        if(showDate){
            date.setSingleLine();date.setEllipsize(TextUtils.TruncateAt.END);
            header.addView(date,new LinearLayout.LayoutParams(0,-1,1));
        }
        connections=text("",14,MINT);connections.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        connections.setOnClickListener(v->inbox(null,true));
        LinearLayout status=col();
        status.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        if(desk.header.optBoolean("battery",true)){
            battery=text("—%",14,MUTED);
            battery.setSingleLine();
            batteryIcon=new BatteryIcon();
            batteryIcon.setBounds(0,0,dp(23),dp(13));
            battery.setCompoundDrawables(batteryIcon,null,null,null);
            battery.setCompoundDrawablePadding(dp(4));
            status.addView(battery);
        }
        boolean showConnections=desk.header.optBoolean("connections",true);
        if(showConnections)status.addView(connections);
        if(status.getChildCount()>0)header.addView(status,showDate?new LinearLayout.LayoutParams(-2,-1):new LinearLayout.LayoutParams(0,-1,1));
        if(showConnections&&!standalone()){
            refreshAll=refreshButton(()->retry(null));
            refreshAll.setContentDescription(lang("刷新所有设备","Refresh all devices"));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(english?76:56),dp(48));
            size.leftMargin=dp(8);
            header.addView(refreshAll,size);
        }
        if(header.getChildCount()>0)root.addView(header,-1,dp(portrait?54:showConnections?48:42));
        LinearLayout body=new LinearLayout(this);body.setOrientation(portrait?1:0);
        root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        scene=new Scene(this,desk);body.addView(scene,portrait?new LinearLayout.LayoutParams(-1,0,1):new LinearLayout.LayoutParams(0,-1,1));
        side=col();pad(side,14,6);body.addView(side,portrait?new LinearLayout.LayoutParams(-1,dp(standalone()?168:249)):new LinearLayout.LayoutParams(dp(286),-1));
        source=text("",14,MINT);side.addView(source,-1,dp(28));
        quotaRows=col();side.addView(quotaRows,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bar=new LinearLayout(this);
        if(standalone())button(bar,lang("连接电脑","Connect host"),this::showPairing);
        else for(int i=0;i<desk.actions.length();i++){
            JSONObject action=desk.actions.getJSONObject(i);
            switch(action.getString("type")){
                case "app":
                    String app=action.getString("package");
                    button(bar,actionLabel(action.getString("label")),()->launchApp(app));break;
                case "agents":button(bar,actionLabel(action.getString("label")),this::chooseDevice);break;
                case "inbox":button(bar,actionLabel(action.getString("label")),()->inbox(null));break;
                case "sleep":button(bar,actionLabel(action.getString("label")),()->{if(!ClockService.sleepNow())startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));});break;
            }
        }
        gear=text("⚙",23,INK);
        gear.setGravity(Gravity.CENTER);gear.setBackground(surface(PAPER,8));
        gear.setContentDescription(lang("设置","Settings"));gear.setOnClickListener(v->settings());
        updateBadge();
        bar.addView(gear,dp(46),-1);
        android.content.SharedPreferences prefs=getSharedPreferences("Panel",0);
        audio.muted=prefs.getBoolean("taskMuted",false);
        audio.style=prefs.getInt("taskSound",0);
        speaker=text("",19,MINT);speaker.setGravity(Gravity.CENTER);
        speaker.setBackground(surface(PAPER,8));
        speaker.setOnClickListener(v->{
            audio.muted=!audio.muted;
            if(audio.muted)audio.stop();
            prefs.edit().putBoolean("taskMuted",audio.muted).apply();
            updateSpeaker();
        });
        updateSpeaker();
        if(!standalone())bar.addView(speaker,dp(46),-1);
        if(bar.getChildCount()>0)side.addView(bar,-1,dp(43));
        for(Desk.Node node:desk.devices)watch(node);
        renderLimits();
    }
    Button refreshButton(Runnable action){
        Button button=new Button(this);
        button.setAllCaps(false);button.setTextSize(14);button.setTextColor(MINT);
        button.setMinWidth(0);button.setMinimumWidth(0);pad(button,4,0);
        button.setSingleLine();button.setEllipsize(TextUtils.TruncateAt.END);
        button.setBackground(surface(PAPER,8));
        button.setText(lang("刷新","Refresh"));
        button.setOnClickListener(v->action.run());
        return button;
    }
    String actionLabel(String label){
        switch(label){case "任务":return lang(label,"Tasks");case "未读":return lang(label,"Unread");case "息屏":return lang(label,"Sleep");default:return label;}
    }
    void updateSpeaker(){
        speaker.setText(audio.muted?"🔇":"🔊");
        speaker.setContentDescription(audio.muted?lang("恢复任务音效","Unmute task sounds"):lang("静音任务音效","Mute task sounds"));
    }
    void applyScreenPreference(){
        if(active && getSharedPreferences("Panel",0).getBoolean("keepAwake",true))
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    void settings(){
        Dialog dialog=new Dialog(this);
        LinearLayout page=col();pad(page,18,16);page.setBackground(surface(BG,14));
        page.addView(text(lang("设置","Settings"),22,INK),-1,dp(46));
        if(!standalone())settingRow(page,lang("显示风格与演示","Display styles & demo")+"   ›",()->{dialog.dismiss();previewStyles();});
        if(!standalone())settingRow(page,lang("用量管理","Manage usage")+"   ›",()->{dialog.dismiss();manageUsage();});
        Switch awake=new Switch(this);
        awake.setText(lang("使用时保持屏幕常亮","Keep screen on while open"));
        awake.setTextColor(INK);
        awake.setChecked(getSharedPreferences("Panel",0).getBoolean("keepAwake",true));
        awake.setOnCheckedChangeListener((v,on)->{
            getSharedPreferences("Panel",0).edit().putBoolean("keepAwake",on).apply();
            applyScreenPreference();
        });
        page.addView(awake,-1,dp(56));
        String[] sounds={lang("清音","Pure tone"),lang("街机","Arcade"),lang("铃音","Bell")};
        if(!standalone())settingRow(page,lang("任务音效 · ","Task sound · ")+sounds[audio.style]+"   ›",()->{
            dialog.dismiss();
            new AlertDialog.Builder(this).setTitle(lang("任务音效","Task sound"))
                .setSingleChoiceItems(sounds,audio.style,(choice,index)->{
                    audio.style=index;
                    getSharedPreferences("Panel",0).edit().putInt("taskSound",index).apply();
                    audio.enqueue(TaskEvents.DONE);
                    choice.dismiss();
                }).show();
        });
        settingRow(page,"Language   ·   "+lang("中文","English")+"   ›",()->{
            dialog.dismiss();
            new AlertDialog.Builder(this).setTitle("Language")
                .setSingleChoiceItems(new String[]{"中文","English"},english?1:0,(choice,index)->{
                    getSharedPreferences("Panel",0).edit().putBoolean("english",index==1).apply();
                    choice.dismiss();recreate();
                }).show();
        });
        settingRow(page,updates.label()+"   ›",()->{dialog.dismiss();updates.check(true);});
        settingRow(page,lang("回到手机桌面","Go to phone home screen"),()->{
            dialog.dismiss();
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        });
        settingRow(page,lang("关闭设置","Close settings"),dialog::dismiss);
        ScrollView scroll=new ScrollView(this);scroll.addView(page);dialog.setContentView(scroll);dialog.show();
        dialog.getWindow().setLayout((int)(getResources().getDisplayMetrics().widthPixels*.90),-2);
    }
    void settingRow(LinearLayout page,String label,Runnable action){
        Button row=new Button(this);row.setAllCaps(false);row.setText(label);row.setTextColor(INK);
        row.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);pad(row,16,0);
        row.setBackground(surface(PAPER,8));row.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(52));lp.bottomMargin=dp(8);page.addView(row,lp);
    }
    void previewStyles(){
        final Scene sample;
        try{sample=new Scene(this,desk);}catch(Exception e){Toast.makeText(this,lang("无法加载桌景","Cannot load desk"),0).show();return;}
        Dialog dialog=new Dialog(this);
        LinearLayout page=col();page.setBackground(surface(BG,12));pad(page,12,12);
        TextView heading=text("",18,INK);page.addView(heading,-1,dp(38));
        page.addView(sample,new LinearLayout.LayoutParams(-1,0,1));
        String[] states={"busy","wait","done","idle","error","offline","unknown"};
        String[] names={lang("工作中","Working"),lang("等你答复","Needs input"),lang("已完成 · 有未读","Done · unread"),lang("空闲","Idle"),lang("任务失败","Task failed"),lang("设备离线","Offline"),lang("正在连接","Connecting")};
        class Playback implements Runnable {
            int index;
            void display(){
                sample.previewState=states[index];sample.invalidate();
                heading.setText((sample.terminalMode?lang("终端","Terminal"):lang("表情","Faces"))+lang("演示  ·  "," preview · ")+names[index]+"   "+(index+1)+"/"+states.length);
                main.removeCallbacks(this);main.postDelayed(this,3500);
            }
            public void run(){index=(index+1)%states.length;display();}
        }
        Playback play=new Playback();
        LinearLayout controls=new LinearLayout(this);page.addView(controls,-1,dp(44));
        button(controls,lang("终端","Terminal"),()->{sample.terminalMode=true;play.display();});
        button(controls,lang("表情","Faces"),()->{sample.terminalMode=false;play.display();});
        button(controls,lang("下一状态","Next"),play::run);
        LinearLayout bar=new LinearLayout(this);page.addView(bar,-1,dp(46));
        button(bar,lang("返回工作台","Back to desk"),dialog::dismiss);
        button(bar,lang("使用此风格","Apply style"),()->{
            scene.terminalMode=sample.terminalMode;
            getSharedPreferences("Panel",0).edit().putBoolean("terminalMode",scene.terminalMode).apply();
            scene.invalidate();dialog.dismiss();
        });
        dialog.setContentView(page);dialog.setOnDismissListener(d->main.removeCallbacks(play));
        dialog.show();dialog.getWindow().setLayout(-1,(int)(getResources().getDisplayMetrics().heightPixels*.82));
        play.display();
    }
    String stamp(String iso){
        try{ZonedDateTime d=Instant.parse(iso).atZone(ZoneId.systemDefault());return d.format(DateTimeFormatter.ofPattern(d.toLocalDate().equals(LocalDate.now())?"HH:mm":"MM/dd HH:mm"));}catch(Exception e){return "";}
    }
    long instantOf(JSONArray item){
        try{return Instant.parse(item.optString(1)).toEpochMilli();}catch(Exception ignored){return 0;}
    }
    final Map<String,JSONArray> availablePlans=new LinkedHashMap<>();
    void manageUsage(){
        LinearLayout page=col();pad(page,16,12);
        page.addView(text(lang("勾选要在首页显示的服务。新增来源需先在电脑上配置。","Select services for the dashboard. Configure new sources on the host first."),15,MUTED));
        android.content.SharedPreferences prefs=getSharedPreferences("Panel",0);
        for(Map.Entry<String,JSONArray> entry:availablePlans.entrySet()){
            String name=entry.getKey(),key="hiddenPlan."+name;
            JSONArray item=entry.getValue();
            String status=Meter.status(this,item);
            CheckBox row=new CheckBox(this);
            row.setText(name+(status.isEmpty()?"":"  ·  "+status));
            row.setTextColor(status.isEmpty()?INK:AMBER);
            row.setMinHeight(dp(52));row.setChecked(!prefs.getBoolean(key,false));
            row.setOnCheckedChangeListener((v,on)->{
                prefs.edit().putBoolean(key,!on).apply();
                lastLayout="";quotaPage=0;renderLimits();
            });
            page.addView(row);
        }
        if(availablePlans.isEmpty())page.addView(text(lang("尚未收到额度。请检查电脑状态服务和用量来源。","No data. Check the host service and its usage sources."),15,AMBER));
        ScrollView scroll=new ScrollView(this);scroll.addView(page);
        new AlertDialog.Builder(this).setTitle(lang("用量管理","Manage usage")).setView(scroll)
            .setPositiveButton(lang("完成","Done"),null)
            .setNeutralButton(lang("刷新主机","Refresh hosts"),(d,i)->retry(null)).show();
    }
    void renderLimits(){
        if(standalone()){
            connections.setText(lang("独立模式","Standalone"));
            connections.setOnClickListener(null);
            source.setText(lang("像素时钟","Pixel clock"));
            quotaRows.removeAllViews();
            TextView hint=text(lang("无需电脑即可使用时钟和桌景。连接电脑后可查看任务、套餐与余额。",
                "The clock and scene work offline. Connect a host for tasks, plans and balances."),16,INK);
            hint.setGravity(Gravity.CENTER_VERTICAL);
            quotaRows.addView(hint,-1,-1);
            return;
        }
        if(refreshAll!=null){
            boolean manual=!manualChecks.isEmpty();
            refreshAll.setText(manual?lang("刷新中","Refreshing"):lang("刷新","Refresh"));
            refreshAll.setEnabled(!manual);refreshAll.setAlpha(manual?.6f:1f);
        }
        int online=0,unknown=0;
        for(Desk.Node node:desk.devices){
            if(node.state.equals("unknown"))unknown++;
            else if(!node.state.equals("offline"))online++;
        }
        boolean waiting=false;
        for(Desk.Node node:desk.devices)if("wait".equals(node.state)){waiting=true;break;}
        connections.setText(waiting?lang("?  等你答复","?  Needs input"):unknown==desk.devices.size()?lang("连接中","Connecting"):online+"/"+desk.devices.size()+lang(" 在线"," online"));
        connections.setTextColor(waiting?AMBER:online==desk.devices.size()?MINT:MUTED);
        connections.setClickable(waiting);
        connections.setFocusable(waiting);
        Map<String,JSONArray> plans=new LinkedHashMap<>();
        Map<String,Integer> ranks=new HashMap<>();
        long now=SystemClock.elapsedRealtime();
        for(Desk.Node node:desk.devices){
            boolean connected=node.quotasCurrent(now);
            for(int i=0;i<node.limits.length();i++){
                JSONArray item=node.limits.optJSONArray(i);
                if(item==null)continue;
                String key=item.optString(0);
                int rank=item.optString(1).isEmpty()?0:connected&&!item.optString(3).contains("过期")?3:connected?2:1;
                JSONArray old=plans.get(key);
                if(old!=null && (rank<ranks.get(key) || (rank==ranks.get(key) && instantOf(item)<=instantOf(old))))continue;
                if(!connected && !item.optString(1).isEmpty()){
                    try{
                        item=new JSONArray(item.toString());
                        item.put(3,(item.optString(3).isEmpty()?"":item.optString(3)+" · ")+"离线缓存");
                    }catch(JSONException ignored){}
                }
                plans.put(key,item);ranks.put(key,rank);
            }
        }
        availablePlans.clear();availablePlans.putAll(plans);
        android.content.SharedPreferences prefs=getSharedPreferences("Panel",0);
        plans.keySet().removeIf(name->prefs.getBoolean("hiddenPlan."+name,false));
        JSONArray limits=new JSONArray(plans.values());
        String title=lang("套餐与余额     管理 ›","Plans & balances    Manage ›");
        int pages=Math.max(1,(limits.length()+5)/6);quotaPage=Math.min(quotaPage,pages-1);
        String layout=title+quotaPage+limits;if(layout.equals(lastLayout))return;lastLayout=layout;
        source.setText(title);source.setOnClickListener(v->manageUsage());quotaRows.removeAllViews();
        int start=quotaPage*6,count=Math.min(6,limits.length()-start);
        if(count<1){quotaRows.addView(text(lang("点「管理」查看可显示的服务","Tap Manage to see available services"),14,MUTED));return;}
        int cols=getResources().getConfiguration().orientation==1?3:2;
        for(int offset=0;offset<count;offset+=cols){
            LinearLayout row=new LinearLayout(this);
            quotaRows.addView(row,new LinearLayout.LayoutParams(-1,0,1));
            int end=Math.min(count,offset+cols);
            for(int j=offset;j<end;j++){
                JSONArray item=limits.optJSONArray(start+j);if(item==null)continue;
                Meter meter=new Meter(this,item,desk.meters.optJSONObject(item.optString(0)));
                LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-1,1);cell.setMargins(dp(2),dp(2),dp(2),dp(3));row.addView(meter,cell);
            }
        }
        if(pages>1){TextView next=text((quotaPage+1)+" / "+pages+"   →",13,MINT);next.setGravity(17);quotaRows.addView(next,-1,dp(24));next.setOnClickListener(v->{quotaPage=(quotaPage+1)%pages;renderLimits();});}
    }
    AgentSheet agentSheet;
    void showAgents(Desk.Node node){agentSheet=new AgentSheet(this,node);agentSheet.show();}
    void editConnections(Desk.Node node){
        if(connectionEditor!=null)return;
        if(node==null&&pairingPoll!=null){
            pairingPoll.cancel();
            pairing.setEnabled(true);
        }
        connectionEditor=new ConnectionEditor(this,node);
        connectionEditor.show();
    }
    void chooseDevice(){
        String[] labels=new String[desk.devices.size()];
        for(int i=0;i<labels.length;i++)labels[i]=desk.devices.get(i).name;
        if(labels.length==1){showAgents(desk.devices.get(0));return;}
        new AlertDialog.Builder(this).setTitle(lang("选择工作设备","Choose a device")).setItems(labels,(d,i)->showAgents(desk.devices.get(i))).show();
    }
    void launchApp(String app){Intent i=getPackageManager().getLaunchIntentForPackage(app);if(i!=null)startActivity(i);else Toast.makeText(this,lang("应用不可用","App unavailable"),0).show();}
    Runnable refreshInbox;
    void inbox(Desk.Node selected){inbox(selected,false);}
    void inbox(Desk.Node selected,boolean waitingOnly){
        Dialog d=new Dialog(this);LinearLayout page=col();page.setBackground(surface(BG,16));pad(page,16,16);
        page.addView(text(waitingOnly?lang("等你答复","Needs input"):selected==null?lang("工作桌 · 未读","Desk · unread"):selected.name,22,INK),-1,dp(42));
        ScrollView sc=new ScrollView(this);LinearLayout rows=col();sc.addView(rows);page.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        Runnable refresh=new Runnable(){
            String previous;
            public void run(){
                StringBuilder signature=new StringBuilder();
                for(Desk.Node node:desk.devices){
                    if(selected==null||selected==node)signature.append(node.state).append(waitingOnly?node.live:node.sourceUnread);
                }
                String next=signature.toString();
                if(next.equals(previous))return;
                previous=next;rows.removeAllViews();
                for(Desk.Node n:desk.devices){
                    if(waitingOnly){
                        if(!"wait".equals(n.state))continue;
                        int before=rows.getChildCount();
                        for(int i=0;i<n.live.length();i++){
                            JSONArray task=n.live.optJSONArray(i);
                            if(task!=null && task.optInt(1)>0)card(rows,n.name,task.optString(0),null);
                        }
                        if(rows.getChildCount()==before)card(rows,n.name,lang("有请求等你处理","A request needs your input"),null);
                        continue;
                    }
                    if(selected!=null&&selected!=n)continue;
                    for(JSONArray r:n.unread()){
                        card(rows,n.name+"   ·   "+("failed".equals(r.optString(1))?lang("!  失败","!  Failed"):lang("未读","Unread"))+"   "+(r.optString(2).isEmpty()?"":stamp(r.optString(2))),r.optString(3),null);
                    }
                }
                if(rows.getChildCount()==0)rows.addView(text(waitingOnly?lang("当前没有待答复请求","No pending requests"):lang("当前没有未读回执","No unread updates"),16,MUTED));
            }
        };
        refreshInbox=refresh;refresh.run();
        d.setOnDismissListener(ignored->{if(refreshInbox==refresh)refreshInbox=null;});
        LinearLayout bar=new LinearLayout(this);page.addView(bar,-1,dp(42));button(bar,lang("关闭","Close"),d::dismiss);
        button(bar,lang("任务","Tasks"),()->{d.dismiss();if(selected==null)chooseDevice();else showAgents(selected);});
        d.setContentView(page);Window w=d.getWindow();w.setBackgroundDrawableResource(android.R.color.transparent);w.setGravity(Gravity.BOTTOM);d.show();
        w.setLayout(-1,Math.min(getResources().getDisplayMetrics().heightPixels*3/4,dp(500)));
    }
    void card(LinearLayout rows,String line,String title,Runnable read){
        LinearLayout tile=col();tile.setBackground(surface(PAPER,8));pad(tile,12,10);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);rows.addView(tile,lp);
        tile.addView(text(line,13,MINT));TextView name=text(title,16,INK);name.setPadding(0,dp(4),0,0);tile.addView(name);
    }
    private void watch(Desk.Node node){
        node.poller=new ConnectionPoll(node.connections.routes(),workers,main::post,main::postDelayed,SystemClock::elapsedRealtime,
                new ConnectionPoll.Listener(){
            @Override public void connected(StatusRoute route,JSONObject snapshot){
                try{
                    if(node.currentRoute!=null && node.currentRoute.cloud!=route.cloud)node.events.reconnect();
                    node.update(snapshot);
                    node.currentRoute=route;node.connectionDetail="";
                    audio.enqueue(node.taskCue());
                    if(node.events.completedThisSnapshot)scene.sweepLamp();
                    finishRetry(node,true);
                }catch(JSONException error){
                    node.markOffline(problemLabel(route,StatusRoute.Problem.INVALID));
                    finishRetry(node,false);
                }
                renderConnection(node);
            }
            @Override public void offline(Map<StatusRoute,StatusRoute.Problem> problems){
                node.markOffline(problemSummary(problems));
                finishRetry(node,false);
                renderConnection(node);
            }
            @Override public void directMetadata(JSONObject snapshot){
                node.updateDirectMetadata(snapshot);
                renderConnection(node);
            }
        });
    }

    private void renderConnection(Desk.Node node){
        renderLimits();scene.invalidate();
        if(refreshInbox!=null)refreshInbox.run();
        if(agentSheet!=null&&agentSheet.node==node)agentSheet.refresh();
    }

    void retry(Desk.Node selected){
        if(!active||!manualChecks.isEmpty())return;
        List<Desk.Node> targets=selected==null?desk.devices:Collections.singletonList(selected);
        manualTotal=targets.size();manualSuccess=0;
        manualChecks.addAll(targets);
        for(Desk.Node node:targets){
            node.retrying=true;
            renderConnection(node);
        }
        for(Desk.Node node:targets)node.poller.check(true);
    }

    private void finishRetry(Desk.Node node,boolean success){
        if(!manualChecks.remove(node))return;
        node.retrying=false;
        if(success)manualSuccess++;
        if(!manualChecks.isEmpty())return;
        String count=manualSuccess+"/"+manualTotal;
        String notice=manualSuccess==manualTotal?lang("已刷新","Refreshed"):
                manualSuccess==0?lang("重试未成功，点设备查看原因","Retry failed. Tap the device for details"):
                lang("已刷新 "+count+" 台，点离线设备查看原因","Refreshed "+count+" devices. Tap an offline device for details");
        Toast.makeText(this,notice,Toast.LENGTH_SHORT).show();
    }

    String problemLabel(StatusRoute route,StatusRoute.Problem problem){
        if(problem==null)return lang("未收到响应","No response");
        switch(problem){
            case ADDRESS:return lang("无法解析地址","Address could not be resolved");
            case TIMEOUT:return lang("连接或读取超时","Connection or read timed out");
            case NO_REPLY:return route.cloud?lang("T3 服务暂未返回状态","T3 did not return status"):
                    lang("服务未返回状态，检查设备令牌和主机服务","No status. Check the device token and host service");
            case TASK_SOURCE:return lang("服务在线，暂时读不到任务","Service reached, tasks unavailable");
            case AUTHORIZATION:return lang("请到连接设置重新授权","Reauthorize in Connection settings");
            case INVALID:return lang("状态数据格式有误","Invalid status data");
            case WRONG_HOST:return lang("地址和 T3 Connect 指向不同电脑","Address and T3 Connect are for different hosts");
            default:return route.cloud?lang("连不到 T3 Connect","Cannot reach T3 Connect"):
                    lang("连不到电脑上的状态服务","Cannot reach the host status service");
        }
    }

    String problemSummary(Map<StatusRoute,StatusRoute.Problem> problems){
        if(problems.isEmpty())return lang("请在连接设置添加地址或授权 T3 Connect","Add an address or authorize T3 Connect in Connection settings");
        StringJoiner lines=new StringJoiner("\n");
        problems.forEach((route,problem)->lines.add(route.label+" · "+problemLabel(route,problem)));
        return lines.toString();
    }

    private ConnectivityManager networkManager;
    private Network observedNetwork;
    private boolean observingNetwork;
    final Runnable recheckNetwork=()->{if(active)for(Desk.Node node:desk.devices)node.poller.check(true);};
    final ConnectivityManager.NetworkCallback networkChanges=new ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network network){main.post(()->networkChanged(network,false));}
        @Override public void onLost(Network network){main.post(()->networkChanged(network,true));}
    };
    private void networkChanged(Network network,boolean lost){
        if(!active||!observingNetwork)return;
        if(lost!=network.equals(observedNetwork))return;
        observedNetwork=lost?null:network;
        main.removeCallbacks(recheckNetwork);
        main.postDelayed(recheckNetwork,250);
    }
    final BroadcastReceiver batteryChanges=new BroadcastReceiver(){
        public void onReceive(Context context,Intent intent){
            int level=intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
            int scale=intent.getIntExtra(BatteryManager.EXTRA_SCALE,0);
            int state=intent.getIntExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_UNKNOWN);
            boolean charging=state==BatteryManager.BATTERY_STATUS_CHARGING;
            boolean plugged=intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)>0;
            boolean known=intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)&&level>=0&&level<=scale&&scale>0;
            int percent=known?Math.round(level*100f/scale):-1;
            String value=known?percent+"%":"—%";
            String condition=charging?lang("正在充电","Charging"):plugged?lang("已接电","Plugged in"):lang("使用电池","On battery");
            int color=plugged?MINT:known&&percent<=20?AMBER:INK;
            batteryIcon.update(percent,charging,plugged,color);
            battery.setText(value);
            battery.setTextColor(color);
            battery.setContentDescription(lang("手机电量 ","Phone battery ")+(known?value:lang("未知","unknown"))+" · "+condition);
        }
    };
    protected void onStart(){super.onStart();updates.start();
        if(battery!=null){
            registerReceiver(batteryChanges,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            observingBattery=true;
        }
        if(desk!=null){
            active=true;applyScreenPreference();tick.run();
            if(standalone())return;
            networkManager=getSystemService(ConnectivityManager.class);
            if(networkManager!=null){
                observedNetwork=networkManager.getActiveNetwork();
                networkManager.registerDefaultNetworkCallback(networkChanges);
                observingNetwork=true;
            }
            recheckNetwork.run();
            main.postDelayed(poll,desk.pollMs);
        }
    }
    protected void onStop(){
        updates.stop();
        if(observingBattery){unregisterReceiver(batteryChanges);observingBattery=false;}
        audio.stop();if(sweep!=null)sweep.cancel();
        active=false;applyScreenPreference();
        if(observingNetwork){networkManager.unregisterNetworkCallback(networkChanges);observingNetwork=false;}
        if(desk!=null)for(Desk.Node node:desk.devices){
            node.poller.cancel();node.retrying=false;node.events.reconnect();
        }
        manualChecks.clear();
        main.removeCallbacks(tick);main.removeCallbacks(poll);main.removeCallbacks(recheckNetwork);
        super.onStop();
    }
    protected void onDestroy(){
        if(pairingDialog!=null)pairingDialog.dismiss();
        if(pairingPoll!=null)pairingPoll.cancel();
        if(connectionEditor!=null)connectionEditor.close();
        workers.shutdownNow();
        super.onDestroy();
    }
    final Runnable tick=new Runnable(){public void run(){
        LocalDateTime now=LocalDateTime.now();clock.setText(now.format(DateTimeFormatter.ofPattern("HH:mm")));date.setText(now.format(DateTimeFormatter.ofPattern(lang("M月d日  E","MMM d, E"),english?Locale.ENGLISH:Locale.CHINA)));
        scene.invalidate();main.postDelayed(this,1000);
    }};
    final Runnable poll=new Runnable(){public void run(){
        for(Desk.Node node:desk.devices)node.poller.check(false);
        main.postDelayed(this,desk.pollMs);
    }};
}
