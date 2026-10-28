import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Bounded plain-JSON IPC, independent watchdog and forced process reclamation. Not a game integration. */
public final class ProbeController {
    private static final Semaphore CAPACITY=new Semaphore(1);
    public record Result(String outcome,JsonObject response,long elapsedMillis,long executionMillis,long heapMaxBytes,boolean childAlive,String stderr){}
    static boolean isBusy(){return CAPACITY.availablePermits()==0;}
    private static byte[] line(InputStream input,int limit)throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int b;(b=input.read())!=-1;){if(b=='\n')return out.toByteArray();if(out.size()>=limit)throw new IOException("OUTPUT_LIMIT");out.write(b);}
        if(out.size()==0)throw new EOFException("Helper closed output");return out.toByteArray();
    }
    public static Result run(JsonObject request,Duration limit)throws Exception{return run(request,limit,131072);}
    public static Result run(JsonObject request,Duration limit,int responseLimit)throws Exception {
        validateRequest(request);
        byte[] bytes=request.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>131072)throw new IllegalArgumentException("INPUT_LIMIT");
        if(!CAPACITY.tryAcquire())throw new RejectedExecutionException("QUEUE_FULL");
        Process process=null;long started=System.nanoTime(),executionStarted=0,executionMillis=0,heapMaxBytes=0;String outcome="FAILED";JsonObject response=null;String stderr="";
        ExecutorService readers=Executors.newVirtualThreadPerTaskExecutor();Future<String> errors=null;
        try {
            Path root=Path.of("").toAbsolutePath(),scratch=root.resolve("scratch");Files.createDirectories(scratch);
            String separator=File.pathSeparator;
            String classpath=root.resolve("classes")+separator+root.resolve("deps")+File.separator+"*";
            var command=List.of(Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-Xmx96m","-XX:MaxMetaspaceSize=96m","-XX:MaxDirectMemorySize=8m","-XX:ReservedCodeCacheSize=32m","-Xss512k",
                "-XX:+ExitOnOutOfMemoryError","-Dfile.encoding=UTF-8","-Djava.io.tmpdir="+scratch,
                "-cp",classpath,"ProbeWorker");
            ProcessBuilder builder=new ProcessBuilder(command).directory(scratch.toFile());
            var env=builder.environment();String systemRoot=env.get("SystemRoot");env.clear();if(systemRoot!=null)env.put("SystemRoot",systemRoot);
            process=builder.start();final Process child=process;
            errors=readers.submit(()->{
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                for(int b;(b=child.getErrorStream().read())!=-1;){if(out.size()>=8192){child.destroyForcibly();throw new IOException("STDERR_LIMIT");}out.write(b);}
                return out.toString(StandardCharsets.UTF_8);
            });
            var ready=readers.submit(()->line(child.getInputStream(),4096));
            JsonObject handshake=JsonParser.parseString(new String(ready.get(15,TimeUnit.SECONDS),StandardCharsets.UTF_8)).getAsJsonObject();
            if(!handshake.has("ready")||!handshake.get("ready").getAsBoolean())throw new IOException("STARTUP: "+handshake);
            heapMaxBytes=handshake.get("heapMaxBytes").getAsLong();if(heapMaxBytes>96L*1024*1024)throw new IOException("Heap budget was not applied");
            var output=readers.submit(()->line(child.getInputStream(),responseLimit));
            executionStarted=System.nanoTime();long deadline=executionStarted+limit.toNanos();
            var write=readers.submit(()->{try(OutputStream input=child.getOutputStream()){input.write(bytes);}return null;});
            write.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);
            byte[] raw=output.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);
            response=JsonParser.parseString(new String(raw,StandardCharsets.UTF_8)).getAsJsonObject();
            validate(response,request);
            outcome=response.get("ok").getAsBoolean()?"OK":"SCRIPT_ERROR";
        }catch(TimeoutException timeout){outcome="TIMEOUT";}
        catch(ExecutionException error){outcome=String.valueOf(error.getCause().getMessage()).contains("LIMIT")?"OUTPUT_LIMIT":"IPC_ERROR";}
        catch(Exception error){outcome="REJECTED";JsonObject info=new JsonObject();info.addProperty("ok",false);info.addProperty("error",error.getClass().getSimpleName()+": "+error.getMessage());response=info;}
        finally {
            if(executionStarted!=0)executionMillis=(System.nanoTime()-executionStarted)/1_000_000;
            try {
                if(process!=null){process.destroyForcibly();if(!process.waitFor(3,TimeUnit.SECONDS))throw new IllegalStateException("CHILD_NOT_REAPED");}
                if(errors!=null)try{stderr=errors.get(1,TimeUnit.SECONDS);}catch(Exception ignored){}
            } finally {readers.shutdownNow();CAPACITY.release();}
        }
        return new Result(outcome,response,(System.nanoTime()-started)/1_000_000,executionMillis,heapMaxBytes,process!=null&&process.isAlive(),stderr);
    }
    static void validateRequest(JsonObject request){
        if(!request.keySet().equals(Set.of("source","values","allowed"))||!request.get("source").isJsonPrimitive()||!request.getAsJsonPrimitive("source").isString())throw new IllegalArgumentException("Request schema");
        if(request.get("source").getAsString().length()>16384)throw new IllegalArgumentException("SOURCE_LIMIT");
        var roles=Set.of("target","actor","observer","world","self");
        JsonObject values=request.getAsJsonObject("values"),allowed=request.getAsJsonObject("allowed");
        if(!roles.containsAll(values.keySet())||!roles.containsAll(allowed.keySet()))throw new IllegalArgumentException("Unknown role");
        int count=0;for(String role:roles){
            JsonObject bag=values.has(role)?values.getAsJsonObject(role):new JsonObject();JsonArray whitelist=allowed.has(role)?allowed.getAsJsonArray(role):new JsonArray();
            if(whitelist.size()>512||bag.size()>512)throw new IllegalArgumentException("SNAPSHOT_LIMIT");
            for(var entry:bag.entrySet()){var value=entry.getValue();if(entry.getKey().isEmpty()||entry.getKey().length()>128||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber()||!Double.isFinite(value.getAsDouble()))throw new IllegalArgumentException("Invalid snapshot value");}
            var unique=new HashSet<String>();for(var id:whitelist){if(!id.isJsonPrimitive()||!id.getAsJsonPrimitive().isString()||id.getAsString().isBlank()||id.getAsString().length()>128||!unique.add(id.getAsString()))throw new IllegalArgumentException("Invalid whitelist");}
            if(!unique.containsAll(bag.keySet()))throw new IllegalArgumentException("Snapshot exceeds whitelist");count+=bag.size();
        }
        if(count>1024)throw new IllegalArgumentException("SNAPSHOT_LIMIT");
    }
    static void validate(JsonObject result,JsonObject request){
        if(!result.has("ok")||!result.get("ok").isJsonPrimitive()||!result.getAsJsonPrimitive("ok").isBoolean())throw new IllegalArgumentException("Malformed result");
        if(!result.get("ok").getAsBoolean()){if(!result.keySet().equals(Set.of("ok","error"))||!string(result.get("error"))||result.get("error").getAsString().length()>512)throw new IllegalArgumentException("Malformed error");return;}
        if(!result.keySet().equals(Set.of("ok","actions")))throw new IllegalArgumentException("Malformed result fields");
        JsonArray actions=result.getAsJsonArray("actions");if(actions==null||actions.size()>500)throw new IllegalArgumentException("OUTPUT_LIMIT");
        for(JsonElement raw:actions){
            JsonObject a=raw.getAsJsonObject();
            if(!string(a.get("target"))||!string(a.get("effect"))||!string(a.get("ref"))||!number(a.get("value")))throw new IllegalArgumentException("Malformed effect types");
            String role=a.get("target").getAsString(),operation=a.get("effect").getAsString(),ref=a.get("ref").getAsString();
            boolean status=operation.equals("status")||operation.equals("buff");
            if(!a.keySet().equals(status?Set.of("target","effect","ref","value","text","duration","enabled"):Set.of("target","effect","ref","value")))throw new IllegalArgumentException("Malformed effect fields");
            if(!Set.of("target","actor","observer","world","self").contains(role)||!Set.of("add","set","grant","status","buff").contains(operation)||!Double.isFinite(a.get("value").getAsDouble()))throw new IllegalArgumentException("Invalid effect");
            if(!operation.equals("status")){
                JsonArray allowed=request.getAsJsonObject("allowed").getAsJsonArray(role);boolean permitted=false;
                if(allowed!=null)for(JsonElement id:allowed)if(id.getAsString().equals(ref))permitted=true;
                if(!permitted)throw new IllegalArgumentException("Not whitelisted");
                JsonObject bag=request.getAsJsonObject("values").getAsJsonObject(role);
                if(!operation.equals("grant")&&(bag==null||!bag.has(ref)))throw new IllegalArgumentException("Not bound");
            }
            if(operation.equals("status")||operation.equals("buff")){
                if(!string(a.get("text"))||!number(a.get("duration"))||!a.get("enabled").isJsonPrimitive()||!a.getAsJsonPrimitive("enabled").isBoolean()||!a.get("enabled").getAsBoolean())throw new IllegalArgumentException("Malformed status types");
                String id=a.get("text").getAsString();double duration=a.get("duration").getAsDouble();
                if(id.length()>128||!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||!Double.isFinite(duration)||duration<1||duration>2147483647||duration!=Math.rint(duration))throw new IllegalArgumentException("Invalid status");
                if(operation.equals("status")){double level=a.get("value").getAsDouble();if(!ref.isEmpty()||!Set.of("actor","target","observer").contains(role)||level!=Math.rint(level)||level<1||level>256)throw new IllegalArgumentException("Invalid native status");}
            }
        }
    }
    private static boolean string(JsonElement value){return value!=null&&value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString();}
    private static boolean number(JsonElement value){return value!=null&&value.isJsonPrimitive()&&value.getAsJsonPrimitive().isNumber();}
}
