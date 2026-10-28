import com.google.gson.*;
import java.nio.charset.StandardCharsets;

/** Test-only misbehaving peer; never runs guest source or accesses external data. */
public final class ProtocolFaultWorker {
    public static void main(String[] args)throws Exception{
        long generation=Long.parseLong(args[0]);var ready=new JsonObject();ready.addProperty("type","ready");ready.addProperty("generation",generation);ready.addProperty("heapMaxBytes",Runtime.getRuntime().maxMemory());PersistentProbeWorker.send(ready);
        byte[] line=PersistentProbeWorker.readFrame(System.in,131072);if(line==null)return;
        var request=JsonParser.parseString(new String(line,StandardCharsets.UTF_8)).getAsJsonObject();
        String mode=request.getAsJsonObject("payload").get("source").getAsString();
        if(mode.equals("oversized")){System.out.print(" ".repeat(131074)+"\n");System.out.flush();Thread.sleep(30000);return;}
        var response=new JsonObject();response.addProperty("type","result");response.addProperty("generation",generation);response.addProperty("id",request.get("id").getAsLong()+(mode.equals("late-old-response")?0:1));if(mode.equals("fractional-id"))response.addProperty("id",request.get("id").getAsLong()+0.5);response.add("payload",JsonParser.parseString("{\"ok\":true,\"actions\":[]}"));PersistentProbeWorker.send(response);
        if(mode.equals("late-old-response")){PersistentProbeWorker.readFrame(System.in,131072);PersistentProbeWorker.send(response);}
        Thread.sleep(30000);
    }
}
