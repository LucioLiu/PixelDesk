package home.desk.clock;

import android.graphics.*;
import android.os.SystemClock;

/** A four-frame side-view sprite, anchored at its feet in scene coordinates. */
final class DeskCat {
    private final Bitmap sheet;
    private final Paint paint=new Paint();
    private final int width,height,frameWidth;
    private final float scale;
    private final int frames;
    private float travelled;
    private float x,y,targetX,targetY;
    private boolean facingRight=true;
    private long last,restUntil;
    private int waiting,patrol;
    private static final float[][] STOPS={{.22f,.81f},{.78f,.80f},{.71f,.82f},{.32f,.83f}};
    DeskCat(Bitmap sheet,int width,int height,float scale,int frames){
        this.frames=frames==16?16:4;this.scale=scale;this.sheet=sheet;this.width=width;this.height=height;frameWidth=sheet.getWidth()/this.frames;
        x=width*.5f;y=height*.81f;
    }
    boolean contains(float px,float py){
        return Math.abs(px-x)<=frameWidth*scale/2+2 && py>=y-sheet.getHeight()*scale-2 && py<=y+2;
    }
    void chase(float px,float py){waiting++;targetX=px;targetY=py;}
    void startFrame(){waiting=0;}
    void waiting(float edge,float feet){
        // Give each visible request a turn if several devices need attention.
        waiting++;
        if(waiting==1||SystemClock.uptimeMillis()/12000%waiting==waiting-1){
            targetX=Math.min(width-frameWidth*scale/2,edge+frameWidth*scale*.36f);
            targetY=Math.min(height,feet+sheet.getHeight()*scale*.50f);
        }
    }
    void draw(Canvas canvas){
        long now=SystemClock.uptimeMillis();
        float dt=Math.min(250,now-last)/1000f;last=now;
        if(waiting==0){
            targetX=Math.max(frameWidth*scale/2,Math.min(width-frameWidth*scale/2,width*STOPS[patrol][0]));targetY=height*STOPS[patrol][1];
        }
        float dx=targetX-x,dy=targetY-y,dist=(float)Math.hypot(dx,dy);
        boolean moving=dist>1;
        if(moving){
            float step=Math.min(dist,dt*width*(waiting>0?.19f:.085f));
            travelled+=step;
            x+=dx/dist*step;y+=dy/dist*step;
            if(Math.abs(dx)>1)facingRight=dx>0;
            restUntil=0;
        }else if(waiting>0)facingRight=false;
        else if(restUntil==0)restUntil=now+2300;
        else if(now>=restUntil){patrol=(patrol+1)%STOPS.length;restUntil=0;}
        boolean tap=!moving&&waiting>0&&now%1700<450;
        int frame=moving?(int)(now/170%3):tap?3:0;
        if(frames==16){
            if(moving)frame=(int)(travelled/3.5f)%8;
            else if(waiting>0)frame=12+(int)(now%1700<580?now%1700/145:0);
            else frame=8+(int)(now/210%12)%4;
        }
        int h=sheet.getHeight();
        canvas.save();canvas.translate(Math.round(x),Math.round(y));
        canvas.scale(scale/1.3f,scale/1.3f);
        paint.setColor(0x44342a2a);canvas.drawOval(-frameWidth*.4f,-3,frameWidth*.4f,1,paint);
        if(!facingRight)canvas.scale(-1,1);
        if(tap)canvas.translate(2,0);
        int bob=moving&&frame==1?-1:0;
        paint.setColor(-1);paint.setFilterBitmap(false);
        canvas.drawBitmap(sheet,new Rect(frame*frameWidth,0,(frame+1)*frameWidth,h),
            new RectF(-frameWidth*.65f,-h*1.3f+bob,frameWidth*.65f,bob),paint);
        if(tap&&frames==4){
            paint.setColor(0xffffdfa2);
            canvas.drawRect(15,-10,17,-9,paint);canvas.drawRect(14,-13,15,-11,paint);
        }
        canvas.restore();
    }
}
