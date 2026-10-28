import com.google.gson.*;
import org.graalvm.polyglot.*;
import org.graalvm.polyglot.io.IOAccess;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** One request, one process, no Minecraft classes or guest-visible host objects. */
public final class ProbeWorker {
    static final int MAX_INPUT=131072;
    static final String BOOTSTRAP="""
      (() => {
        'use strict';
        const create=Object.create, freeze=Object.freeze, has=Object.hasOwn;
        const parse=JSON.parse, stringify=JSON.stringify, finite=Number.isFinite;
        const integer=Number.isSafeInteger, makeFunction=Function, setPrototype=Object.setPrototypeOf;
        const append=Function.prototype.call.bind(Array.prototype.push);
        const keys=Object.keys;
        const roles=['actor','target','observer','world','self'];
        for (const key of ['Java','Packages','java','javax','com','org','Polyglot','load','loadWithNewGlobal',
                          'read','readbuffer','readline','print','printErr','quit','exit','require','process',
                          'fetch','XMLHttpRequest','WebSocket','Worker','SharedWorker','setTimeout','setInterval']) {
          Object.defineProperty(globalThis,key,{value:undefined,writable:false,configurable:false});
        }
        return function(json) {
          const input=parse(json), actions=[];setPrototype(actions,null);let open=false,lateUse=false;
          const requireOpen=()=>{if(!open){lateUse=true;throw Error('ASYNC_API_CLOSED: synchronous facade is closed');}};
          const context=create(null);
          const checkString=(s,name)=>{if(typeof s!=='string'||s.length<1||s.length>128)throw Error(name+' must be a string of 1-128 characters');return s;};
          const statusId=s=>{checkString(s,'status id');if(!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(s))throw Error('Invalid status id');return s;};
          const durationCheck=d=>{if(!integer(d)||d<1||d>2147483647)throw Error('Invalid duration');return d;};
          const emit=(role,effect,ref,value,text,duration)=>{
            requireOpen();
            if(actions.length>=500)throw Error('OUTPUT_LIMIT: at most 500 actions');
            if(!finite(value))throw Error('Nonfinite action');
            const a=create(null);a.target=role;a.effect=effect;a.ref=ref;a.value=value;
            if(text!==undefined){a.text=text;a.duration=duration;a.enabled=true;}
            append(actions,a);
          };
          for(const role of roles){
            const bag=input.values?.[role]||create(null), allowed=input.allowed?.[role]||[];
            const permitted=new Set(allowed), api=create(null);
            const check=id=>{requireOpen();checkString(id,'variable id');if(!permitted.has(id))throw Error('Variable outside whitelist');};
            api.has=id=>{check(id);return has(bag,id);};
            api.get=id=>{check(id);if(!has(bag,id))throw Error('Variable not bound');return bag[id];};
            for(const operation of ['add','set','grant'])api[operation]=(id,value)=>{check(id);if(operation!=='grant'&&!has(bag,id))throw Error('Variable not bound');emit(role,operation,id,value);};
            api.status=(id,level=1,duration=200)=>{if(role==='world'||role==='self')throw Error('This probe only exposes native player status targets');if(!integer(level)||level<1||level>256)throw Error('Invalid native level');emit(role,'status','',level,statusId(id),durationCheck(duration));};
            api.buff=(id,ref,value,duration=200)=>{check(ref);if(!has(bag,ref))throw Error('Variable not bound');emit(role,'buff',ref,value,statusId(id),durationCheck(duration));};
            context[role]=freeze(api);
          }
          freeze(context);
          const fn=makeFunction('context','"use strict"; const { actor, target, observer, world, self } = context;\\n'+input.source);
          const session=create(null);
          session.run=()=>{
            let result;open=true;try{result=fn(context);}finally{open=false;}
            if(result!==null&&(typeof result==='object'||typeof result==='function')&&typeof result.then==='function')throw Error('ASYNC_UNSUPPORTED');
          };
          session.finish=()=>{
            if(lateUse)throw Error('ASYNC_API_CLOSED: discarded entire output after a late API call');
            const output=create(null);output.ok=true;output.actions=actions;return stringify(output);
          };
          return freeze(session);
        };
      })()
      """;

    static Context context(Engine engine) {
        var builder=Context.newBuilder("js").sandbox(SandboxPolicy.CONSTRAINED)
            .allowAllAccess(false).allowHostAccess(HostAccess.newBuilder(HostAccess.NONE).allowMutableTargetMappings().build())
            .allowHostClassLookup(null).allowHostClassLoading(false)
            .allowIO(IOAccess.NONE).allowEnvironmentAccess(EnvironmentAccess.NONE)
            .allowCreateThread(false).allowCreateProcess(false).allowNativeAccess(false)
            .allowPolyglotAccess(PolyglotAccess.NONE).allowValueSharing(false)
            .allowExperimentalOptions(false).option("js.ecmascript-version","2023")
            .option("js.unhandled-rejections","throw")
            .in(InputStream.nullInputStream()).out(OutputStream.nullOutputStream()).err(OutputStream.nullOutputStream());
        if(engine!=null)builder.engine(engine);else builder.option("engine.WarnInterpreterOnly","false");
        return builder.build();
    }
    static String execute(Value factory,String json) {
        Value session=factory.execute(json);
        session.getMember("run").execute(); // Graal drains guest microtasks before this host call completes.
        return session.getMember("finish").execute().asString(); // Only now may synchronous output be serialized.
    }
    public static void main(String[] args) throws Exception {
        try(Context context=context(null)) {
            Value run=context.eval("js",BOOTSTRAP);
            System.out.println("{\"ready\":true,\"heapMaxBytes\":"+Runtime.getRuntime().maxMemory()+"}");System.out.flush();
            byte[] input=System.in.readNBytes(MAX_INPUT+1);
            if(input.length>MAX_INPUT)throw new IllegalArgumentException("INPUT_LIMIT");
            String json=new String(input,StandardCharsets.UTF_8);
            JsonObject request=JsonParser.parseString(json).getAsJsonObject();
            if(!request.has("source")||request.get("source").getAsString().length()>16384)throw new IllegalArgumentException("SOURCE_LIMIT");
            // The only crossing guest input is a JSON string primitive, never a Java map/holder/callback.
            String result=execute(run,json);
            System.out.println(result);System.out.flush();
        } catch(Throwable error) {
            JsonObject result=new JsonObject();result.addProperty("ok",false);
            String message=error.getClass().getSimpleName()+": "+String.valueOf(error.getMessage());
            result.addProperty("error",message.substring(0,Math.min(512,message.length())));
            System.out.println(result);System.out.flush();
        }
    }
}
