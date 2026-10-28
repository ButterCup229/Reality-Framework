import com.google.gson.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** All sources below are probe-authored. No user scripts, save data, or credentials are loaded. */
public final class ProbeTest {
    private static final JsonArray evidence=new JsonArray();
    private static JsonObject request(String source){
        JsonObject input=new JsonObject();input.addProperty("source",source);JsonObject values=new JsonObject(),allowed=new JsonObject();
        for(String role:List.of("actor","target","observer","world","self")){JsonObject bag=new JsonObject();bag.addProperty("probe:value",40);values.add(role,bag);JsonArray ids=new JsonArray();ids.add("probe:value");ids.add("probe:new");allowed.add(role,ids);}
        input.add("values",values);input.add("allowed",allowed);return input;
    }
    private static ProbeController.Result check(String name,String source,String expected)throws Exception{
        var result=ProbeController.run(request(source),Duration.ofMillis(750));return record(name,result,expected);
    }
    private static ProbeController.Result record(String name,ProbeController.Result result,String expected){
        JsonObject row=new JsonObject();row.addProperty("name",name);row.addProperty("expected",expected);row.addProperty("outcome",result.outcome());row.addProperty("elapsedMillis",result.elapsedMillis());row.addProperty("executionMillis",result.executionMillis());row.addProperty("heapMaxBytes",result.heapMaxBytes());row.addProperty("childAlive",result.childAlive());row.add("response",result.response());row.addProperty("stderr",result.stderr());evidence.add(row);
        if(!expected.equals(result.outcome())||result.childAlive())throw new AssertionError(name+": "+row);
        System.out.println("PASS "+name+" "+result.outcome()+" "+result.elapsedMillis()+"ms childAlive=false");return result;
    }
    private static String hidden(String name){return "if(typeof "+name+"!=='undefined') throw Error('Unexpected platform capability'); target.add('probe:value',1);";}
    public static void main(String[] args)throws Exception{
        int failed=0;
        try {
            var modern=check("modern-js","const delta=[1,2,3].reduce((a,b)=>a+b,0); function apply(v){target.add('probe:value',-v)}; for(let i=0;i<2;i++)apply(delta); const object={nested:{x:4}}; target.set('probe:value',object?.nested?.x??0);","OK");
            if(modern.response().getAsJsonArray("actions").size()!=3)throw new AssertionError("Modern outputs missing");
            check("snapshot-read","target.add('probe:value',2); if(target.get('probe:value')!==40)throw Error('Read was mutated'); target.grant('probe:new',3); target.status('minecraft:strength',2,20); world.buff('probe:temporary','probe:value',4,30);","OK");
            check("java-type-denied","Java.type('java.lang.System').getProperty('java.home');","SCRIPT_ERROR");
            check("class-via-constructor-denied","target.get.constructor('return Java.type(\"java.lang.System\")')();","SCRIPT_ERROR");
            check("filesystem-entry-denied","load('file:///probe-no-such-file.js');","SCRIPT_ERROR");
            check("network-entry-denied","fetch('https://probe.invalid/');","SCRIPT_ERROR");
            check("process-entry-denied","process.exit(0);","SCRIPT_ERROR");
            check("environment-entry-denied","Java.type('java.lang.System').getenv('PROBE_FAKE');","SCRIPT_ERROR");
            check("polyglot-entry-denied","Polyglot.eval('python','1');","SCRIPT_ERROR");
            check("no-platform-globals",hidden("require")+hidden("Worker")+hidden("Packages")+hidden("setTimeout")+hidden("read"),"OK");
            check("whitelist-denied","target.add('probe:not_allowed',1);","SCRIPT_ERROR");
            check("unbound-denied","target.add('probe:new',1);","SCRIPT_ERROR");
            check("nonfinite-denied","target.add('probe:value',Infinity);","SCRIPT_ERROR");
            check("500-actions","for(let i=0;i<500;i++)target.add('probe:value',1);","OK");
            check("501-actions-rejected","for(let i=0;i<501;i++)target.add('probe:value',1);","SCRIPT_ERROR");
            check("error-discards-actions","target.add('probe:value',99); throw Error('probe expected failure');","SCRIPT_ERROR");
            check("async-not-supported","return Promise.resolve(1);","SCRIPT_ERROR");
            check("create-global","globalThis.probePrevious='not shared';","OK");
            check("fresh-context","if(typeof probePrevious!=='undefined')throw Error('State leaked');","OK");
            record("unbounded-loop",ProbeController.run(request("target.add('probe:value',9);while(true){}"),Duration.ofMillis(250)),"TIMEOUT");
            record("catch-cannot-ignore-kill",ProbeController.run(request("while(true){try{throw 1}catch(e){}}"),Duration.ofMillis(250)),"TIMEOUT");
            record("output-bytes-bound",ProbeController.run(request("for(let i=0;i<20;i++)target.add('probe:value',1);"),Duration.ofMillis(750),100),"OUTPUT_LIMIT");
            boolean inputRejected=false;try{ProbeController.run(request(" ".repeat(16385)),Duration.ofMillis(250));}catch(IllegalArgumentException expected){inputRejected=expected.getMessage().equals("SOURCE_LIMIT");}if(!inputRejected)throw new AssertionError("Source budget not enforced");
            System.out.println("PASS source-length-before-spawn");
        }catch(Throwable failure){failed++;System.out.println("PROBE_FAILURE "+failure);}
        finally {Files.createDirectories(Path.of("evidence"));JsonObject result=new JsonObject();result.addProperty("at",Instant.now().toString());result.addProperty("javaVersion",System.getProperty("java.version"));result.addProperty("graalVersion","24.1.2");result.addProperty("failed",failed);result.addProperty("heapLimitMiB",96);result.addProperty("hardProcessMemoryIsolation",false);result.add("tests",evidence);Files.writeString(Path.of("evidence","probe-results-"+System.currentTimeMillis()+".json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));}
        System.out.println("JS_RUNTIME_PROBE "+(failed==0?"PASS":"FAIL")+" tests="+evidence.size()+"; game integration=false; hard-process-memory-isolation=false");if(failed>0)System.exit(1);
    }
}
