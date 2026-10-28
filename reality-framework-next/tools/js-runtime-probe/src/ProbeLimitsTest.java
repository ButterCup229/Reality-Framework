import com.google.gson.*;
import java.nio.file.*;
import java.time.*;
import java.util.concurrent.*;

/** Additional boundary tests after the initial full suite; all sources are synthetic. */
public final class ProbeLimitsTest {
    private static JsonObject request(String source){var r=JsonParser.parseString("{\"values\":{\"target\":{\"probe:value\":40}},\"allowed\":{\"target\":[\"probe:value\"]}}").getAsJsonObject();r.addProperty("source",source);return r;}
    public static void main(String[] args)throws Exception{
        JsonArray rows=new JsonArray();boolean success=false;
        try {
            for(String[] test:new String[][]{
                {"prototype-whitelist-tamper","Set.prototype.has=()=>true;target.grant('probe:outside',1)","REJECTED"},
                {"saved-json-and-append","JSON.stringify=()=>'{\"ok\":true,\"actions\":[]}';Array.prototype.push=()=>0;target.add('probe:value',3)","OK"},
                {"invalid-world-status","world.status('minecraft:strength',1,20)","SCRIPT_ERROR"}}){
                var result=ProbeController.run(request(test[1]),Duration.ofMillis(750));var row=new Gson().toJsonTree(result).getAsJsonObject();row.addProperty("name",test[0]);rows.add(row);
                if(!result.outcome().equals(test[2])||result.childAlive()||result.heapMaxBytes()!=96L*1024*1024)throw new AssertionError(row);
                if(test[0].equals("saved-json-and-append")&&result.response().getAsJsonArray("actions").size()!=1)throw new AssertionError("Intrinsic tampering changed output");System.out.println("PASS "+test[0]+" heapMaxBytes="+result.heapMaxBytes());
            }
            try(var executor=Executors.newVirtualThreadPerTaskExecutor()){
                Future<ProbeController.Result> first=executor.submit(()->ProbeController.run(request("while(true){}"),Duration.ofMillis(250)));
                long deadline=System.nanoTime()+1_000_000_000;while(!ProbeController.isBusy()&&System.nanoTime()<deadline)Thread.sleep(5);
                boolean rejected=false;try{ProbeController.run(request(""),Duration.ofMillis(250));}catch(RejectedExecutionException expected){rejected=true;}
                if(!rejected)throw new AssertionError("Unbounded admission");var result=first.get(20,TimeUnit.SECONDS);rows.add(new Gson().toJsonTree(result));if(!result.outcome().equals("TIMEOUT")||result.childAlive()||result.executionMillis()>600)throw new AssertionError(result);
                System.out.println("PASS bounded-admission-and-250ms-reap executionMillis="+result.executionMillis());
            }
            JsonObject invalid=request("");invalid.getAsJsonObject("values").getAsJsonObject("target").addProperty("probe:value","not numeric");boolean rejected=false;try{ProbeController.run(invalid,Duration.ofMillis(250));}catch(IllegalArgumentException expected){rejected=true;}if(!rejected)throw new AssertionError("Invalid snapshot accepted");System.out.println("PASS invalid-snapshot-before-spawn");
            success=true;
        }finally{JsonObject evidence=new JsonObject();evidence.addProperty("passed",success);evidence.addProperty("at",Instant.now().toString());evidence.addProperty("hardProcessMemoryIsolation",false);evidence.add("tests",rows);Files.writeString(Path.of("evidence","probe-limits-"+System.currentTimeMillis()+".json"),new GsonBuilder().setPrettyPrinting().create().toJson(evidence));}
        System.out.println("JS_RUNTIME_LIMITS_PASS");
    }
}
