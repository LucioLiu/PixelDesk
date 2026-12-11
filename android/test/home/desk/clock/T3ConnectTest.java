package home.desk.clock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class T3ConnectTest {
    public static void main(String[] args) throws Exception {
        JSONArray active=new JSONArray().put(thread("work","running",false)).put(thread("blocked","waiting",false))
                .put(thread("needs-input","waiting",true));
        JSONArray done=new JSONArray().put(thread("done","completed",false)).put(thread("work","completed",false));
        JSONObject snapshot=T3Connect.snapshotFromThreads(active,done);
        if (!"wait".equals(snapshot.getString("state"))) throw new AssertionError("Missing approval state");
        if (snapshot.getJSONArray("live").getJSONArray(1).getInt(1)!=0) throw new AssertionError("Background work asks for user input");
        if (snapshot.getJSONArray("tasks").length()!=4 || snapshot.getJSONArray("recent").length()!=1)
            throw new AssertionError("Live and finished duplicates");
        if (snapshot.has("quotas") || !"run-done".equals(snapshot.getJSONArray("recent").getJSONArray(0).getString(4)))
            throw new AssertionError("Invented quota data or missing run ID");
        try {
            T3Connect.endpoint("http://example.test/mcp");
            throw new AssertionError("Cloud route allowed cleartext");
        } catch (IOException expected) {}
        try {
            T3Connect.endpoint("https://example.test/mcp?token=secret");
            throw new AssertionError("Cloud route accepted credentials in URL");
        } catch (IOException expected) {}
        String events=": ping\r\n\r\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\r\n\r\n"
                +"data: {\"jsonrpc\":\"2.0\",\r\ndata: \"id\":7,\"result\":{}}\r\n\r\n";
        JSONObject result=T3Connect.readObject(new ByteArrayInputStream(events.getBytes(StandardCharsets.UTF_8)),true,7);
        if(result.getInt("id")!=7)throw new AssertionError("MCP event was ignored");
    }

    private static JSONObject thread(String id,String status,boolean waiting) {
        return new JSONObject().put("threadId",id).put("title",id).put("status",status)
                .put("latestRunId","run-"+id).put("waitingForInput",waiting);
    }
}
