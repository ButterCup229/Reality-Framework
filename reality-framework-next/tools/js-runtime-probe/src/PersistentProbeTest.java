import com.google.gson.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Synthetic, isolated process checks. Does not load any game or user data. */
public final class PersistentProbeTest {
    private static final JsonArray evidence=new JsonArray();
    private static final List<PersistentScriptService> services=new ArrayList<>();
    private static final Duration NORMAL=Duration.ofSeconds(2);
    private static final Path ROOT=Path.of("").toAbsolutePath();
    private static JsonObject request(String source){
        var input=new JsonObject();input.addProperty("source",source);var values=new JsonObject();var allowed=new JsonObject();
        for(String role:List.of("actor","target","observer","world","self")){
            var bag=new JsonObject();bag.addProperty("probe:value",40);values.add(role,bag);
            var ids=new JsonArray();ids.add("probe:value");ids.add("probe:new");allowed.add(role,ids);
        }
        input.add("values",values);input.add("allowed",allowed);return input;
    }
    private static PersistentScriptService service(int capacity){var s=new PersistentScriptService(ROOT,capacity);services.add(s);return s;}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void pass(String name){var row=new JsonObject();row.addProperty("name",name);row.addProperty("outcome","PASS");evidence.add(row);System.out.println("PASS "+name);}
    private static PersistentScriptService.Result record(String name,CompletableFuture<PersistentScriptService.Result> future,String expected)throws Exception{
        var result=future.get(20,TimeUnit.SECONDS);var row=new JsonObject();row.addProperty("name",name);row.addProperty("expected",expected);row.addProperty("outcome",result.outcome());row.addProperty("requestId",result.requestId());row.addProperty("generation",result.generation());row.addProperty("pid",result.workerPid());row.addProperty("totalMillis",result.totalMillis());row.addProperty("executionMillis",result.executionMillis());row.add("response",result.response());evidence.add(row);
        require(expected.equals(result.outcome()),name+": "+row);
        if(!expected.equals("OK"))require(!result.response().has("actions"),name+": failed request leaked actions");
        System.out.println("PASS "+name+" "+result.outcome()+" "+result.totalMillis()+"ms exec="+result.executionMillis()+"ms generation="+result.generation());return result;
    }
    private static PersistentScriptService.Result run(PersistentScriptService s,String name,String source,String expected)throws Exception{return record(name,s.submit(request(source),NORMAL),expected);}
    private static void rejected(String name,CompletableFuture<?> future,String code)throws Exception{
        try{future.get(1,TimeUnit.SECONDS);throw new AssertionError(name+": accepted");}catch(ExecutionException expected){require(expected.getCause().getMessage().contains(code),name+": "+expected.getCause());}pass(name);
    }
    private static void noResidue(PersistentScriptService service,String name){
        require(service.childPids().stream().noneMatch(pid->ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)),name+": child remains alive");
        require(!service.backgroundThreadsAlive(),name+": background thread remains alive");pass(name);
    }
    public static void main(String[] args)throws Exception{
        int failed=0;var metrics=new JsonObject();
        try {
            var reuse=service(3);
            var cold=run(reuse,"cold-ready","target.add('probe:value',1)","OK");metrics.addProperty("coldTotalMillis",cold.totalMillis());
            var times=new ArrayList<Long>();long previousId=cold.requestId();
            for(int i=0;i<25;i++){
                var input=request("if(typeof globalThis.probePrevious!=='undefined')throw Error('global leaked'); globalThis.probePrevious=1; if(actor.get('probe:value')!=="+(100+i)+"||target.get('probe:value')!=="+(200+i)+")throw Error('snapshot leaked'); target.set('probe:value',actor.get('probe:value')); ");
                input.getAsJsonObject("values").getAsJsonObject("actor").addProperty("probe:value",100+i);input.getAsJsonObject("values").getAsJsonObject("target").addProperty("probe:value",200+i);
                var row=record("fresh-context-"+i,reuse.submit(input,NORMAL),"OK");require(row.workerPid()==cold.workerPid()&&row.generation()==cold.generation(),"Helper was not reused");require(row.requestId()>previousId,"Request ID disorder");previousId=row.requestId();require(row.response().getAsJsonArray("actions").get(0).getAsJsonObject().get("value").getAsInt()==100+i,"Incorrect isolated snapshot");times.add(row.executionMillis());
            }
            Collections.sort(times);metrics.addProperty("warmRequests",times.size());metrics.addProperty("warmMinMillis",times.getFirst());metrics.addProperty("warmP50Millis",times.get(times.size()/2));metrics.addProperty("warmP95Millis",times.get((int)Math.ceil(times.size()*.95)-1));metrics.addProperty("warmMaxMillis",times.getLast());
            run(reuse,"returned-promise","target.add('probe:value',1);return Promise.resolve(1);","SCRIPT_ERROR");
            run(reuse,"returned-thenable","target.add('probe:value',1);return {then(){}};","SCRIPT_ERROR");
            run(reuse,"late-microtask-write","target.add('probe:value',1);Promise.resolve().then(()=>target.add('probe:value',2));","SCRIPT_ERROR");
            run(reuse,"swallowed-late-microtask-write","target.add('probe:value',1);Promise.resolve().then(()=>{try{target.add('probe:value',2)}catch(e){}});","SCRIPT_ERROR");
            run(reuse,"late-microtask-read","target.add('probe:value',1);Promise.resolve().then(()=>{try{target.get('probe:value')}catch(e){}});","SCRIPT_ERROR");
            run(reuse,"nested-microtask-write","target.add('probe:value',1);Promise.resolve().then(()=>Promise.resolve().then(()=>target.add('probe:value',2)));","SCRIPT_ERROR");
            run(reuse,"unhandled-rejection","target.add('probe:value',1);Promise.reject(Error('synthetic rejection'));","SCRIPT_ERROR");
            run(reuse,"throw-discards-all","target.add('probe:value',1);throw Error('synthetic error');","SCRIPT_ERROR");
            run(reuse,"healthy-after-script-errors","target.add('probe:value',1);","OK");
            run(reuse,"no-host-capabilities","for(const k of ['Java','Packages','Polyglot','fetch','process','load','Worker'])if(globalThis[k]!==undefined)throw Error('Host accessible');target.add('probe:value',1)","OK");
            var timeout=record("microtask-loop-timeout",reuse.submit(request("target.add('probe:value',1);Promise.resolve().then(function again(){return Promise.resolve().then(again)});"),Duration.ofMillis(250)),"TIMEOUT");require(timeout.executionMillis()<3000,"Timeout did not reclaim promptly");
            rejected("reject-until-explicit-restart",reuse.submit(request(""),NORMAL),"WORKER_BROKEN");reuse.restart();
            var rebuilt=run(reuse,"explicit-restart","if(typeof globalThis.probePrevious!=='undefined')throw Error('old generation leaked');target.add('probe:value',1);","OK");require(rebuilt.generation()>cold.generation()&&rebuilt.workerPid()!=cold.workerPid(),"No new generation");
            reuse.close();noResidue(reuse,"reuse-shutdown-no-residue");

            var queue=service(1);run(queue,"queue-ready","","OK");
            var busy=queue.submit(request("const until=Date.now()+200;while(Date.now()<until){};target.add('probe:value',1)"),NORMAL);
            var copy=request("target.set('probe:value',target.get('probe:value'));");var queued=queue.submit(copy,NORMAL);copy.getAsJsonObject("values").getAsJsonObject("target").addProperty("probe:value",999);
            rejected("bounded-admission",queue.submit(request(""),NORMAL),"QUEUE_FULL");
            var first=record("active-completes",busy,"OK");var second=record("queued-completes",queued,"OK");require(second.requestId()>first.requestId(),"Queue disorder");require(second.response().getAsJsonArray("actions").get(0).getAsJsonObject().get("value").getAsInt()==40,"Queued request was not snapshotted");pass("submission-defensive-copy");
            var hanging=queue.submit(request("while(true){}"),Duration.ofMillis(250));var cancelled=queue.submit(request("target.add('probe:value',1)"),NORMAL);
            record("sync-loop-timeout",hanging,"TIMEOUT");record("timeout-fails-queued",cancelled,"WORKER_LOST");queue.close();noResidue(queue,"timeout-shutdown-no-residue");

            var invalid=service(1);run(invalid,"validation-ready","","OK");
            var poisoned=invalid.submit(request("Set.prototype.has=()=>true;target.grant('probe:forbidden',3);"),NORMAL);var afterPoison=invalid.submit(request(""),NORMAL);
            record("parent-rechecks-whitelist",poisoned,"OUTPUT_REJECTED");record("validation-fails-queued",afterPoison,"WORKER_LOST");invalid.close();noResidue(invalid,"validation-shutdown-no-residue");

            var protocol=new PersistentScriptService(ROOT,1,"ProtocolFaultWorker");services.add(protocol);
            var wrong=protocol.submit(request(""),NORMAL);var protocolQueued=protocol.submit(request(""),NORMAL);
            record("wrong-id-kills-generation",wrong,"PROTOCOL_ID_OR_ORDER");record("protocol-fails-queued",protocolQueued,"WORKER_LOST");protocol.close();noResidue(protocol,"protocol-shutdown-no-residue");

            var oversized=new PersistentScriptService(ROOT,1,"ProtocolFaultWorker");services.add(oversized);
            record("output-frame-length-limit",oversized.submit(request("oversized"),NORMAL),"OUTPUT_LIMIT");oversized.close();noResidue(oversized,"oversized-shutdown-no-residue");
            var stale=new PersistentScriptService(ROOT,1,"ProtocolFaultWorker");services.add(stale);
            record("old-reply-first",stale.submit(request("late-old-response"),NORMAL),"OK");record("old-reply-cannot-satisfy-next",stale.submit(request(""),NORMAL),"PROTOCOL_ID_OR_ORDER");stale.close();noResidue(stale,"stale-reply-shutdown-no-residue");
            var fractional=new PersistentScriptService(ROOT,0,"ProtocolFaultWorker");services.add(fractional);record("fractional-id-rejected",fractional.submit(request("fractional-id"),NORMAL),"PROTOCOL_INVALID");fractional.close();noResidue(fractional,"fractional-id-shutdown-no-residue");

            for(String malformed:List.of("{\"ok\":false,\"error\":\"x\",\"actions\":[]}","{\"ok\":true,\"actions\":[{\"target\":\"target\",\"effect\":\"add\",\"ref\":\"probe:value\",\"value\":\"2\"}]}","{\"ok\":true,\"actions\":[],\"extra\":true}")){
                boolean rejected=false;try{ProbeController.validate(JsonParser.parseString(malformed).getAsJsonObject(),request(""));}catch(IllegalArgumentException expected){rejected=true;}require(rejected,"Malformed schema accepted");
            }
            pass("parent-strict-types-and-exact-fields");

            var stop=service(1);run(stop,"stop-ready","","OK");
            var active=stop.submit(request("while(true){}"),Duration.ofSeconds(5));var pending=stop.submit(request(""),NORMAL);
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(!stop.snapshot().active()&&System.nanoTime()<end)Thread.onSpinWait();require(stop.snapshot().active(),"Worker did not activate");
            stop.close();record("close-cancels-active",active,"SERVICE_CLOSED");record("close-cancels-pending",pending,"SERVICE_CLOSED");rejected("closed-rejects-new",stop.submit(request(""),NORMAL),"SERVICE_CLOSED");noResidue(stop,"close-no-residue");
            var callback=service(0);var closing=callback.submit(request("target.add('probe:value',1)"),NORMAL).thenApply(result->{callback.close();return result;});record("close-from-completion-callback",closing,"OK");
            long callbackEnd=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(callback.backgroundThreadsAlive()&&System.nanoTime()<callbackEnd)Thread.onSpinWait();noResidue(callback,"callback-close-no-deadlock");
            var preflight=service(0);rejected("source-limit-before-spawn",preflight.submit(request(" ".repeat(16385)),NORMAL),"SOURCE_LIMIT");require(preflight.childPids().isEmpty(),"Invalid input spawned child");preflight.close();noResidue(preflight,"never-started-shutdown");
        }catch(Throwable failure){failed++;System.out.println("PERSISTENT_PROBE_FAILURE "+failure);failure.printStackTrace(System.out);}
        finally {
            for(var service:services)try{service.close();}catch(Throwable failure){failed++;System.out.println("CLEANUP_FAILURE "+failure);}
            Files.createDirectories(ROOT.resolve("evidence"));var result=new JsonObject();result.addProperty("at",Instant.now().toString());result.addProperty("javaVersion",System.getProperty("java.version"));result.addProperty("graalVersion","24.1.2");result.addProperty("failed",failed);result.add("metrics",metrics);result.add("tests",evidence);result.addProperty("gameIntegration",false);result.addProperty("hardProcessMemoryIsolation",false);Files.writeString(ROOT.resolve("evidence/persistent-probe-"+System.currentTimeMillis()+".json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));
        }
        System.out.println("PERSISTENT_JS_PROBE "+(failed==0?"PASS":"FAIL")+" checks="+evidence.size()+" metrics="+metrics);if(failed>0)System.exit(1);
    }
}
