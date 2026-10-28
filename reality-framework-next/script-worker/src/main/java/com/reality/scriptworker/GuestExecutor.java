package com.reality.scriptworker;

import org.graalvm.polyglot.*;
import org.graalvm.polyglot.io.IOAccess;
import java.io.*;

/** Fresh Context, primitive-string input only, synchronous effect proposals only. */
final class GuestExecutor {
    static final Source BOOTSTRAP = Source.newBuilder("js", """
      (() => {
        'use strict';
        const create=Object.create, freeze=Object.freeze, own=Object.hasOwn;
        const parse=JSON.parse, stringify=JSON.stringify, finite=Number.isFinite, integer=Number.isSafeInteger;
        const makeFunction=Function, setPrototype=Object.setPrototypeOf;
        const append=Function.prototype.call.bind(Array.prototype.push);
        const contains=Function.prototype.call.bind(Set.prototype.has);
        const roles=['actor','target','observer','world','self'];
        for(const key of ['Java','Packages','java','javax','com','org','Polyglot','load','loadWithNewGlobal',
          'read','readbuffer','readline','print','printErr','quit','exit','require','process','fetch','XMLHttpRequest',
          'WebSocket','Worker','SharedWorker','setTimeout','setInterval']) {
          Object.defineProperty(globalThis,key,{value:undefined,writable:false,configurable:false});
        }
        return function(json) {
          const input=parse(json), actions=[]; setPrototype(actions,null);
          let open=false,lateUse=false;
          const live=()=>{if(!open){lateUse=true;throw Error('ASYNC_API_CLOSED');}};
          const id=s=>{if(typeof s!=='string'||!s.length||s.length>128)throw Error('INVALID_ID');return s;};
          const status=s=>{id(s);if(!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(s))throw Error('INVALID_STATUS');return s;};
          const duration=d=>{if(!integer(d)||d<1||d>2147483647)throw Error('INVALID_DURATION');return d;};
          const emit=(role,effect,ref,value,text,ticks)=>{
            live();if(actions.length>=500)throw Error('OUTPUT_LIMIT');if(!finite(value))throw Error('NONFINITE_OUTPUT');
            const a=create(null);a.target=role;a.effect=effect;a.ref=ref;a.value=value;
            if(text!==undefined){a.text=text;a.duration=ticks;a.enabled=true;}append(actions,a);
          };
          const context=create(null);
          for(const role of roles) {
            const missing=new Set(input.unavailable).has(role);
            const bag=input.values[role],bound=new Set(input.bindings[role]),reads=new Set(input.read[role]);
            const writes=new Set(input.write[role]),natives=new Set(input.nativeStatuses[role]),buffs=new Set(input.buffs[role]);
            const check=(set,ref)=>{live();id(ref);if(!contains(set,ref))throw Error('NOT_AUTHORIZED');};
            const requireBound=ref=>{if(!contains(bound,ref))throw Error('VARIABLE_NOT_BOUND');};
            const api=create(null);
            api.has=ref=>{check(reads,ref);return own(bag,ref);};
            api.get=ref=>{check(reads,ref);if(!own(bag,ref))throw Error('VARIABLE_NOT_BOUND');return bag[ref];};
            for(const effect of ['add','set','grant'])api[effect]=(ref,value)=>{
              check(writes,ref);if(!finite(value))throw Error('NONFINITE_OUTPUT');if(missing)return;if(effect!=='grant')requireBound(ref);emit(role,effect,ref,value);
            };
            api.status=(name,level=1,ticks=200)=>{
              live();status(name);if(!contains(natives,name)||role==='world'||role==='self')throw Error('NATIVE_STATUS_NOT_AUTHORIZED');
              if(!integer(level)||level<1||level>256)throw Error('INVALID_NATIVE_LEVEL');duration(ticks);if(missing)return;emit(role,'status','',level,name,ticks);
            };
            api.buff=(name,ref,value,ticks=200)=>{
              check(writes,ref);status(name);if(!contains(buffs,name))throw Error('BUFF_NOT_AUTHORIZED');duration(ticks);if(!finite(value))throw Error('NONFINITE_OUTPUT');if(missing)return;requireBound(ref);
              emit(role,'buff',ref,value,name,duration(ticks));
            };
            context[role]=freeze(api);
          }
          freeze(context);
          const body=makeFunction('context','"use strict";const {actor,target,observer,world,self}=context;\\n'+input.source);
          const session=create(null);
          session.run=()=>{let returned;open=true;try{returned=body(context);}finally{open=false;}
            if(returned!==null&&(typeof returned==='object'||typeof returned==='function')&&typeof returned.then==='function')throw Error('ASYNC_UNSUPPORTED');};
          session.finish=()=>{if(lateUse)throw Error('ASYNC_API_CLOSED');const result=create(null);result.ok=true;result.actions=actions;return stringify(result);};
          return freeze(session);
        };
      })()
      """, "reality-javascript-api-v1.js").cached(true).buildLiteral();

    static Context context(Engine engine) {
        return Context.newBuilder("js").engine(engine).sandbox(SandboxPolicy.CONSTRAINED)
            .allowAllAccess(false).allowHostAccess(HostAccess.newBuilder(HostAccess.NONE).allowMutableTargetMappings().build())
            .allowHostClassLookup(null).allowHostClassLoading(false).allowIO(IOAccess.NONE)
            .allowEnvironmentAccess(EnvironmentAccess.NONE).allowCreateThread(false).allowCreateProcess(false)
            .allowNativeAccess(false).allowPolyglotAccess(PolyglotAccess.NONE).allowValueSharing(false)
            .allowExperimentalOptions(false).option("js.ecmascript-version","2023").option("js.unhandled-rejections","throw")
            .in(InputStream.nullInputStream()).out(OutputStream.nullOutputStream()).err(OutputStream.nullOutputStream()).build();
    }
    static String execute(Context context, String request) {
        Value session=context.eval(BOOTSTRAP).execute(request);
        session.getMember("run").execute(); // The host boundary drains this Context's microtasks.
        return session.getMember("finish").execute().asString();
    }
    static void checkSyntax(Context context,String source) {
        context.parse(Source.newBuilder("js","(function(context){'use strict';const {actor,target,observer,world,self}=context;\n"+source+"\n})","reality-script-syntax.js").cached(false).buildLiteral());
    }
}
