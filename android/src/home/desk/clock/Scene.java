package home.desk.clock;

import android.graphics.*;
import android.view.*;
import org.json.*;
import java.util.*;

final class Scene extends View {
    private final Desk desk;private final Panel panel;
    private final Bitmap background;
    private final RectF lamp,window;
    private final Bitmap windowSheet;
    private int windowMinute,previewHour=-1;
    private long clockSecond=-1,windowUntil;
    private final Random random=new Random();
    private int catches;
    private float spotX,spotY;
    private long gameUntil;
    private final DeskCat cat;
    private final Map<String,Sprite> sprites=new HashMap<>();
    private final Paint paint=new Paint();
    private final int width,height;
    private final JSONArray slots;
    private float zoom=1,left,top,downX;
    private int page;
    private static final class Sprite{
        final Bitmap bmp,idleFace;final RectF screen,hit;
        final int hinge, lift;
        float projectedY(float y){return y<hinge ? y-lift*(1-y/hinge) : y;}
        void project(RectF box){box.top=projectedY(box.top);box.bottom=projectedY(box.bottom);}
        Sprite(Desk desk,JSONObject cfg)throws Exception{bmp=desk.bitmap(cfg.getString("image"));idleFace=desk.bitmap(cfg.optString("idleFace","skins/sleepy-screen.png"));screen=rect(cfg.getJSONArray("screen"));hit=rect(cfg.getJSONArray("hit"));
            hinge=Math.min(bmp.getHeight(),Math.max(0,cfg.optInt("hingeY",0)));
            lift=hinge==0?0:Math.max(0,cfg.optInt("lidLift",0));project(screen);project(hit);}
    }
    private static RectF rect(JSONArray a)throws JSONException{
        float x=(float)a.getDouble(0),y=(float)a.getDouble(1),w=(float)a.getDouble(2),h=(float)a.getDouble(3);
        if(w<=0||h<=0)throw new JSONException("尺寸必须大于零");return new RectF(x,y,x+w,y+h);
    }
    Scene(Panel panel,Desk desk)throws Exception{
        super(panel);terminalMode=panel.getSharedPreferences("Panel",0).getBoolean("terminalMode",true);this.panel=panel;this.desk=desk;
        lamp=desk.skin.has("rotatingLamp")?rect(desk.skin.getJSONArray("rotatingLamp")):null;
        window=desk.skin.has("windowSheet")?rect(desk.skin.getJSONArray("window")):null;
        windowSheet=window==null?null:desk.bitmap(desk.skin.getString("windowSheet"));
        background=desk.bitmap(desk.skin.getString("background"));
        width=desk.skin.getJSONArray("size").getInt(0);height=desk.skin.getJSONArray("size").getInt(1);
        slots=desk.skin.getJSONArray("slots");if(slots.length()==0)throw new JSONException("没有设备位置");
        for(Desk.Node n:desk.devices)if(!sprites.containsKey(n.type))sprites.put(n.type,new Sprite(desk,desk.sprite(n.type)));
        cat=desk.skin.has("catSheet")?new DeskCat(desk.bitmap(desk.skin.getString("catSheet")),width,height,(float)desk.skin.optDouble("catScale",1.3),desk.skin.optInt("catFrames",4)):null;
        setContentDescription(panel.lang("像素工作桌。点设备打开它的任务；设备较多时左右滑动换页。","Pixel desk. Tap a device for tasks. Swipe for more devices."));setClickable(true);
    }
    private void image(Canvas c,Bitmap b,RectF r){paint.setColor(-1);paint.setFilterBitmap(false);c.drawBitmap(b,null,r,paint);}
    private void drawSprite(Canvas c,Sprite s){
        int w=s.bmp.getWidth(),h=s.bmp.getHeight();
        if(s.lift==0){image(c,s.bmp,new RectF(0,0,w,h));return;}
        paint.setColor(-1);paint.setFilterBitmap(false);
        c.drawBitmap(s.bmp,new Rect(0,0,w,s.hinge),new RectF(0,-s.lift,w,s.hinge),paint);
        c.drawBitmap(s.bmp,new Rect(0,s.hinge,w,h),new RectF(0,s.hinge,w,h),paint);
    }
    private void type(Canvas c,String s,float x,float y,int size,int color,float max){
        paint.setColor(color);paint.setTypeface(Typeface.create("sans-serif-medium",0));paint.setTextSize(size);paint.setAntiAlias(true);
        int end=paint.breakText(s,true,max,null);if(end<s.length())s=s.substring(0,Math.max(0,end-1))+"…";
        c.drawText(s,x,y,paint);
    }
    private String glyph(String state){
        switch(state){case "busy":return "▶";case "done":return "✓";case "wait":return "?";case "error":return "!";case "offline":return "×";case "unknown":return "…";default:return "·";}
    }
    private int tint(String state){
        switch(state){case "busy":return 0xff88d7eb;case "done":return 0xff9fe1ac;case "wait":return 0xffffcd78;case "error":return 0xffff8e80;default:return 0xff93a9b0;}
    }
    boolean terminalMode;
    String previewState;
    private void terminal(Canvas c,String state,float w,float h){
        String label;
        switch(state){
            case "busy":
                String code="print(\"hello\")";
                int count=(int)(android.os.SystemClock.uptimeMillis()/220%(code.length()+6));
                label="> "+code.substring(0,Math.min(count,code.length()))+"_";
                if(panel.active)postInvalidateDelayed(220);
                break;
            case "wait":label="[Y/n] _";break;
            case "done":label="done";break;
            case "idle":label="sleep()";break;
            case "error":label="[ ERR ]";break;
            case "offline":label="offline";break;
            default:label="...";break;
        }
        boolean typing="busy".equals(state);
        paint.setTypeface(Typeface.MONOSPACE);paint.setAntiAlias(true);
        paint.setTextSize(Math.min(h*.40f,w/(typing?11f:5.6f)));
        paint.setColor(typing?0xffafe6d5:tint(state));
        float left=typing?w*.07f:(w-paint.measureText(label))/2;
        c.drawText(label,left,(h-paint.ascent()-paint.descent())/2,paint);
    }
    private void pixels(Canvas c,int x,int y,String... pattern){
        for(int row=0;row<pattern.length;row++)
            for(int col=0;col<pattern[row].length();col++)
                if(pattern[row].charAt(col)=='#')c.drawRect(x+col,y+row,x+col+1,y+row+1,paint);
    }
    private void face(Canvas c,String state,float w,float h){
        // Match the 48 x 24 sleep artwork, including its eye centres at x=11 and 35.
        c.save();c.scale(w/48f,h/24f);
        paint.setAntiAlias(false);paint.setColor(0xffafe6d5);
        if("busy".equals(state)){
            double phase=(android.os.SystemClock.uptimeMillis()/250%16)*Math.PI/8;
            for(int x=11;x<=35;x+=24){
                for(int i=0;i<=64;i++){
                    double u=i/64.0,angle=phase+u*Math.PI*3,r=.45+u*3.7;
                    int px=x+(int)Math.round(r*Math.cos(angle)),py=9+(int)Math.round(r*Math.sin(angle));
                    c.drawRect(px,py,px+1,py+1,paint);
                }
            }
            pixels(c,19,15,".........","....#....","#..#.#..#",".##...##.");
            int pressed=(int)(android.os.SystemClock.uptimeMillis()/280%8);
            paint.setColor(0xff41585c);c.drawRect(9,22.5f,39,24,paint);
            for(int key=0;key<7;key++){
                int x=11+4*key;
                float y=key==pressed?23.1f:22.5f;
                paint.setColor(key==pressed?0xffffd397:0xff9cc4bd);
                c.drawRect(x,y,x+2,y+.65f,paint);
            }
            if(panel.active)postInvalidateDelayed(125);
        }else if("wait".equals(state)){
            pixels(c,6,5,"..######..","##........");
            pixels(c,7,9,"#########","#########","....##...","....##...");
            pixels(c,31,8,"######..","......##");
            pixels(c,30,11,"##.......##","..#######..");
            pixels(c,22,15,".###.","#...#",".###.");
            paint.setColor(tint(state));pixels(c,41,2,".###.","#...#","...#.","..#..",".....","..#..");
        }else{
            for(int x:new int[]{6,30})pixels(c,x,9,"..######..",".##....##.","##......##");
            pixels(c,21,15,"......##","....###.",".####...");
            paint.setColor(tint(state));pixels(c,41,3,"....#","...#.","#.#..",".#...");
        }
        c.restore();
    }
    private void screen(Canvas c,Desk.Node n,Sprite sprite){
        RectF box=sprite.screen;
        c.save();c.clipRect(box);c.translate(box.left,box.top);
        String st=previewState==null?n.indicator():previewState;
        float w=box.width(),h=box.height();int symbol=h<45?19:26;
        if("unknown".equals(st)){
            float radius=Math.min(w,h)*.22f;
            int phase=(int)(android.os.SystemClock.uptimeMillis()/120%8);
            for(int i=0;i<8;i++){
                double angle=i*Math.PI/4;
                float x=w/2+(float)Math.cos(angle)*radius,y=h/2+(float)Math.sin(angle)*radius;
                paint.setColor(0x00afe6d5|((55+25*((i-phase+15)%8))<<24));
                c.drawCircle(x,y,radius*.19f,paint);
            }
            if(panel.active)postInvalidateDelayed(120);
        }else if("offline".equals(st)||"error".equals(st)){
            boolean failed="error".equals(st);
            paint.setTextAlign(Paint.Align.CENTER);
            type(c,failed?panel.lang("任务失败","Task failed"):panel.lang("设备离线","Offline"),w/2,h*.48f,(int)Math.min(h*.32f,w/5),tint(st),w-4);
            type(c,panel.lang("点设备查看","Tap for details"),w/2,h*.79f,(int)Math.min(h*.19f,w/6),0xffb2c4bf,w-4);
            paint.setTextAlign(Paint.Align.LEFT);
        }else if(terminalMode)terminal(c,st,w,h);
        else if("idle".equals(st)){
            image(c,sprite.idleFace,new RectF(0,0,w,h));
        }else if("busy".equals(st)||"wait".equals(st)||"done".equals(st))face(c,st,w,h);
        else type(c,glyph(st),3,symbol,symbol,tint(st),40);
        if("wait".equals(st)||"error".equals(st)){
            paint.setColor(tint(st));paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);
            c.drawRect(1,1,w-1,h-1,paint);paint.setStyle(Paint.Style.FILL);
        }
        if(previewState==null&&!"offline".equals(st)&&!"unknown".equals(st))taskLights(c,n,w,h);
        c.restore();
        if(!terminalMode&&"idle".equals(st)){
            c.save();c.translate(box.right-8,box.top-3);paint.setAntiAlias(false);
            for(int i=0;i<3;i++){
                float unit=1+i*.45f;
                c.save();c.translate(i*9,-i*6);c.scale(unit,unit);
                paint.setColor(0xff302e37);c.drawRect(-1,-1,6,6,paint);
                paint.setColor(0xffffdfa2);c.drawRect(0,0,5,1,paint);c.drawRect(0,4,5,5,paint);
                for(int j=1;j<=3;j++)c.drawRect(4-j,j,5-j,j+1,paint);
                c.restore();
            }
            c.restore();
        }
    }
    private void taskLights(Canvas c,Desk.Node node,float w,float h){
        float unit=Math.min(16,(w-4)/10);
        int phase=(int)(android.os.SystemClock.uptimeMillis()/600%4);
        paint.setAntiAlias(false);
        for(int i=0;i<node.lamps.size();i++){
            Desk.Node.TaskLamp light=node.lamps.get(i);
            if(light==null)continue;
            float x=2+i*unit;
            c.save();c.translate(x,1);c.scale(unit/16,unit/16);
            paint.setColor(0xff132328);c.drawRect(0,0,15,15,paint);
            c.translate(2,2);c.scale(2,2);paint.setColor(tint(light.state));
            switch(light.state){
                case "busy":
                    paint.setColor(0xff467684);
                    pixels(c,0,0,".####.","##..##","#....#","#....#","##..##",".####.");
                    c.rotate(90*phase,3,3);
                    paint.setColor(tint("busy"));
                    pixels(c,0,0,"..###.","....##");
                    if(panel.active)postInvalidateDelayed(600);
                    break;
                case "wait":pixels(c,0,0,".###.","...#.","..##.",".....","..#..");break;
                case "error":pixels(c,0,0,"#...#",".#.#.","..#..",".#.#.","#...#");break;
                default:
                    paint.setColor(0xff65ee78);
                    pixels(c,0,0,"......",".....#","....##","#..##.","####..",".##...");
            }
            c.restore();

        }
    }
    private static final int SWEEP_MS=6000;
    private long sweepStart=-SWEEP_MS;
    void sweepLamp(){
        long now=android.os.SystemClock.uptimeMillis();
        if(now-sweepStart<SWEEP_MS)return;
        sweepStart=now;panel.lightSweep();invalidate();
    }
    private void drawWindow(Canvas c){
        if(windowSheet==null)return;
        long second=System.currentTimeMillis()/1000;
        if(clockSecond!=second){
            java.time.LocalTime time=java.time.LocalTime.now();
            windowMinute=time.getHour()*60+time.getMinute();clockSecond=second;
        }
        int minute=windowMinute;
        if(android.os.SystemClock.uptimeMillis()<windowUntil)minute=previewHour*60;
        else previewHour=-1;
        int from,to,begin,end;
        if(minute<300||minute>=1200){from=to=0;begin=0;end=1440;}
        else if(minute<390){from=0;to=1;begin=300;end=390;}
        else if(minute<510){from=1;to=2;begin=390;end=510;}
        else if(minute<960){from=to=2;begin=510;end=960;}
        else if(minute<1080){from=2;to=3;begin=960;end=1080;}
        else{from=3;to=0;begin=1080;end=1200;}
        int w=windowSheet.getWidth()/4,h=windowSheet.getHeight();
        paint.setColor(-1);paint.setFilterBitmap(false);
        c.drawBitmap(windowSheet,new Rect(from*w,0,(from+1)*w,h),window,paint);
        if(from!=to){
            paint.setAlpha(255*(minute-begin)/(end-begin));
            c.drawBitmap(windowSheet,new Rect(to*w,0,(to+1)*w,h),window,paint);paint.setAlpha(255);
        }
    }
    private void newSpot(){
        float oldX=spotX;
        spotX=width*((oldX<width/2?.57f:.15f)+random.nextFloat()*.24f);
        spotY=height*(.82f+random.nextFloat()*.12f);
    }
    private void drawGame(Canvas c){
        cat.chase(spotX,spotY);
        c.save();c.translate(spotX-4,spotY-4);paint.setColor(0xff75e3bf);
        pixels(c,0,0,"...##...","...##...",".######.","########",".######.","...##...","...##...");
        c.restore();
        type(c,(catches+1)+" / 3",spotX+7,spotY+4,9,0xffffedca,40);
    }
    private void toast(String zh,String en){
        android.widget.Toast.makeText(panel,panel.lang(zh,en),android.widget.Toast.LENGTH_SHORT).show();
    }
    private void drawLamp(Canvas c){
        if(lamp==null)return;
        long age=android.os.SystemClock.uptimeMillis()-sweepStart;
        boolean moving=age>=0&&age<SWEEP_MS;
        double angle=moving?age*Math.PI/1000:0;
        float side=(float)Math.sin(angle),front=(float)Math.cos(angle);
        c.save();c.translate(lamp.centerX(),lamp.centerY());
        c.scale(lamp.width()/12,lamp.height()/14);
        if(moving){
            Path beam=new Path();
            beam.moveTo(0,-5);beam.lineTo(160*side-26*front,54*front+15*side);
            beam.lineTo(160*side+26*front,54*front-15*side);beam.lineTo(0,5);beam.close();
            paint.setColor(0xffa6ffdb);paint.setAlpha((int)(82*Math.abs(Math.sin(angle/2))));
            c.drawPath(beam,paint);
            if(panel.active)postInvalidateDelayed(50);
        }
        int x=Math.round(7*side);
        paint.setColor(moving?(front>=0?0xffcaffea:0xff588878):0xffffe9b4);c.drawRect(x-2,-6,x+3,6,paint);
        c.restore();
    }
    protected void onDraw(Canvas c){
        zoom=Math.min(getWidth()/(float)width,getHeight()/(float)height);
        left=(getWidth()-width*zoom)/2;top=(getHeight()-height*zoom)/2;
        c.drawColor(0xff282629);c.save();c.translate(left,top);c.scale(zoom,zoom);
        image(c,background,new RectF(0,0,width,height));
        drawWindow(c);drawLamp(c);
        if(cat!=null)cat.startFrame();
        for(int j=0;j<slots.length();j++){
            int i=page*slots.length()+j;if(i>=desk.devices.size())break;
            Desk.Node n=desk.devices.get(i);Sprite sprite=sprites.get(n.type);
            try{RectF target=rect(slots.getJSONArray(j));c.save();c.translate(target.left,target.top);c.scale(target.width()/sprite.bmp.getWidth(),target.height()/sprite.bmp.getHeight());
                drawSprite(c,sprite);screen(c,n,sprite);c.restore();
                if(cat!=null&&"wait".equals(previewState==null?n.state:previewState)){
                    float sx=target.width()/sprite.bmp.getWidth(),sy=target.height()/sprite.bmp.getHeight();
                    cat.waiting(target.left+sprite.hit.right*sx,target.top+(sprite.hit.bottom-4)*sy);
                }
            }catch(JSONException ignored){}
        }
        if(cat!=null){if(android.os.SystemClock.uptimeMillis()<gameUntil)drawGame(c);cat.draw(c);if(panel.active&&isShown())postInvalidateDelayed(85);}
        int pages=(desk.devices.size()+slots.length()-1)/slots.length();if(pages>1)type(c,(page+1)+" / "+pages,10,20,12,0xfffaf1dd,90);
        c.restore();
    }
    public boolean onTouchEvent(MotionEvent e){
        if(previewState!=null)return false;
        if(e.getAction()==MotionEvent.ACTION_DOWN){downX=e.getX();return true;}
        if(e.getAction()!=MotionEvent.ACTION_UP)return true;
        float dx=e.getX()-downX;int pages=(desk.devices.size()+slots.length()-1)/slots.length();
        if(Math.abs(dx)>panel.dp(44)&&pages>1){page=(page+(dx<0?1:pages-1))%pages;invalidate();return true;}
        float x=(e.getX()-left)/zoom,y=(e.getY()-top)/zoom;
        long now=android.os.SystemClock.uptimeMillis();
        if(cat!=null && now<gameUntil && Math.hypot(x-spotX,y-spotY)<15){
            performClick();
            if(++catches==3){gameUntil=0;toast("抓到三颗光点！","Caught all three lights!");}
            else newSpot();
            invalidate();return true;
        }
        if(cat!=null && cat.contains(x,y) && now>=gameUntil){
            performClick();catches=0;gameUntil=now+20000;newSpot();
            toast("帮小猫点亮三颗光点","Tap three lights for the cat");invalidate();return true;
        }
        if(window!=null&&window.contains(x,y)){
            int minute=previewHour<0?windowMinute:previewHour*60;
            if(minute<300||minute>=1200)previewHour=7;
            else if(minute<510)previewHour=12;
            else if(minute<1020)previewHour=18;
            else previewHour=22;
            windowUntil=now+3500;performClick();invalidate();return true;
        }
        for(int j=slots.length()-1;j>=0;j--){int i=page*slots.length()+j;if(i>=desk.devices.size())continue;
            Desk.Node n=desk.devices.get(i);Sprite s=sprites.get(n.type);try{RectF t=rect(slots.getJSONArray(j));
                if(s.hit.contains((x-t.left)*s.bmp.getWidth()/t.width(),(y-t.top)*s.bmp.getHeight()/t.height())){performClick();panel.showAgents(n);break;}
            }catch(JSONException ignored){}
        }
        return true;
    }
    public boolean performClick(){super.performClick();return true;}
}
