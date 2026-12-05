package home.desk.clock;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;

public class TaskLampTest {
    public static void main(String[] args)throws Exception{
        SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(
            SharedPreferences.class.getClassLoader(),new Class[]{SharedPreferences.class},
            (proxy,method,values)->values[1]);
        Desk.Node n=new Desk.Node(new JSONObject().put("id","desk").put("name","Desk")
            .put("host","localhost").put("key","sample"),prefs);
        n.tasks=new JSONArray();
        for(String id:new String[]{"a","b","c","d"}){
            n.tasks.put(new JSONObject().put("id",id).put("status","running"));
        }
        n.updateLamps();
        n.tasks.remove(1);
        n.recent.put(new JSONArray().put("b").put("completed").put(Instant.now().toString()));
        n.updateLamps();
        Desk.Node.TaskLamp done=n.lamps.get(1);
        if(n.lamps.size()!=4||!done.id.equals("b")||!done.state.equals("done"))throw new AssertionError();
        for(int i:new int[]{0,2,3})if(!n.lamps.get(i).state.equals("busy"))throw new AssertionError();
        n.updateLamps();
        if(n.lamps.get(1)!=done)throw new AssertionError("Repeated poll restarted the flash");
        n.recent.getJSONArray(0).put(2,Instant.now().minusSeconds(61).toString());
        n.lamps.clear();
        n.updateLamps();
        if(n.lamps.size()!=3)throw new AssertionError("Expired receipt displayed");
    }
}
