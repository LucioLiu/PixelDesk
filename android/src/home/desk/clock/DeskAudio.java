package home.desk.clock;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.util.Log;

/** Short, locally synthesized two-note cues. All calls run on the UI thread. */
final class DeskAudio {
    private final Handler main;
    private AudioTrack track;
    private int queued;
    int style;
    boolean muted;
    DeskAudio(Handler main){this.main=main;}

    void enqueue(int event){
        if(muted||event==TaskEvents.NONE)return;
        if(queued==TaskEvents.NONE)main.postDelayed(play,350);
        queued=Math.max(queued,event);
    }

    private final Runnable play=()->{
        int event=queued;
        queued=TaskEvents.NONE;
        try{
            release();
            short[] pcm=notes(event,style);
            track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(22050)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(pcm.length*2).setTransferMode(AudioTrack.MODE_STATIC).build();
            if(track.write(pcm,0,pcm.length)==pcm.length)track.play();
        }catch(RuntimeException err){Log.w("PixelDesk","Task audio unavailable",err);}
    };

    private static short[] notes(int event,int style){
        int count=event==TaskEvents.WAIT?3:2;
        int step=2205;
        short[] samples=new short[step*count];
        for(int note=0;note<count;note++){
            double hz=event==TaskEvents.DONE?(note==0?523:784):
                event==TaskEvents.FAILED?(note==0?392:247):(note==1?880:660);
            for(int i=0;i<step-240;i++){
                double phase=2*Math.PI*hz*i/22050;
                double wave=Math.sin(phase);
                if(style==1)wave=.75*wave+.25*Math.sin(3*phase);
                if(style==2)wave=.7*wave+.3*Math.sin(2.01*phase);
                double envelope=Math.min(1,i/88.0)*Math.min(1,(step-240-i)/220.0);
                if(style==2)envelope*=Math.exp(-3.0*i/step);
                samples[note*step+i]=(short)(8000*envelope*wave);
            }
        }
        return samples;
    }
    private void release(){if(track!=null){track.release();track=null;}}
    void stop(){main.removeCallbacks(play);queued=TaskEvents.NONE;release();}
}
