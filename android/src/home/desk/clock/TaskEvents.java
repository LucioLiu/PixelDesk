package home.desk.clock;

import java.util.LinkedHashSet;

/** Tracks snapshot edges for one host, including while the desktop is muted. */
final class TaskEvents {
    static final int NONE=0, DONE=1, FAILED=2, WAIT=3;
    private final LinkedHashSet<String> receipts=new LinkedHashSet<>();
    private final LinkedHashSet<String> waiting=new LinkedHashSet<>();
    private boolean baseline=true;
    private int cue;
    boolean completedThisSnapshot;

    void reconnect(){baseline=true;completedThisSnapshot=false;}

    private boolean remember(LinkedHashSet<String> seen,String key){
        boolean fresh=!seen.remove(key);
        seen.add(key);
        if(seen.size()>1024)seen.remove(seen.iterator().next());
        return fresh;
    }

    void waitFor(String id){
        if(remember(waiting,id))cue=Math.max(cue,WAIT);
    }

    void clearWait(String id){waiting.remove(id);}

    void finished(String id,String stamp,boolean failed){
        // A thread can finish several turns and can reappear in a truncated list.
        String key=id.length()+":"+id+":"+stamp+":"+failed;
        if(remember(receipts,key)){
            if(!failed&&!baseline)completedThisSnapshot=true;
            cue=Math.max(cue,failed?FAILED:DONE);
        }
    }

    int finishSnapshot(){
        int result=baseline?NONE:cue;
        baseline=false;
        cue=NONE;
        return result;
    }
}
