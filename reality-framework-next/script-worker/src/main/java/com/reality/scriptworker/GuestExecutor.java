package com.reality.scriptworker;

import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ContextFactory;
import dev.latvian.mods.rhino.Function;
import dev.latvian.mods.rhino.ScriptableObject;
import dev.latvian.mods.rhino.util.ClassVisibilityContext;

/** Each invocation receives a fresh standard scope with only JS values. The parent
 * enforces the deadline and memory limit outside the guest process. */
final class GuestExecutor {
    private static final String BOOTSTRAP = """
      (function() {
        const create=Object.create, freeze=Object.freeze, own=Function.prototype.call.bind(Object.prototype.hasOwnProperty);
        const parse=JSON.parse, stringify=JSON.stringify, finite=Number.isFinite, integer=Number.isSafeInteger;

        const append=Function.prototype.call.bind(Array.prototype.push);
        const contains=Function.prototype.call.bind(Set.prototype.has);
        const roles=['actor','target','observer','world','self'];
        const globalThis = this;
        for(const key of ['Java','Packages','java','javax','com','org','Polyglot','load','loadWithNewGlobal',
          'read','readbuffer','readline','print','printErr','quit','exit','require','process','fetch','XMLHttpRequest',
          'WebSocket','Worker','SharedWorker','setTimeout','setInterval']) {
          Object.defineProperty(globalThis,key,{value:undefined,writable:false,configurable:false});
        }
        return function(json, body) {
          const input=parse(json), actions=[];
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
          roles.forEach(function(role) {
            const missing=new Set(input.unavailable).has(role);
            const bag=input.values[role],bound=new Set(input.bindings[role]),reads=new Set(input.read[role]);
            const writes=new Set(input.write[role]),natives=new Set(input.nativeStatuses[role]),buffs=new Set(input.buffs[role]);
            const check=(set,ref)=>{live();id(ref);if(!contains(set,ref))throw Error('NOT_AUTHORIZED');};
            const requireBound=ref=>{if(!contains(bound,ref))throw Error('VARIABLE_NOT_BOUND');};
            const api=create(null);
            api.has=ref=>{check(reads,ref);return own(bag,ref);};
            api.get=ref=>{check(reads,ref);if(!own(bag,ref))throw Error('VARIABLE_NOT_BOUND');return bag[ref];};
            ['add','set','grant'].forEach(function(effect){api[effect]=(ref,value)=>{
              check(writes,ref);if(!finite(value))throw Error('NONFINITE_OUTPUT');if(missing)return;if(effect!=='grant')requireBound(ref);emit(role,effect,ref,value);
            };});
            api.status=(name,level,ticks)=>{
              if(level===undefined)level=1;if(ticks===undefined)ticks=200;
              live();status(name);if(!contains(natives,name)||role==='world'||role==='self')throw Error('NATIVE_STATUS_NOT_AUTHORIZED');
              if(!integer(level)||level<1||level>256)throw Error('INVALID_NATIVE_LEVEL');duration(ticks);if(missing)return;emit(role,'status','',level,name,ticks);
            };
            api.buff=(name,ref,value,ticks)=>{
              if(ticks===undefined)ticks=200;
              check(writes,ref);status(name);if(!contains(buffs,name))throw Error('BUFF_NOT_AUTHORIZED');duration(ticks);if(!finite(value))throw Error('NONFINITE_OUTPUT');if(missing)return;requireBound(ref);
              emit(role,'buff',ref,value,name,duration(ticks));
            };
            if(role==='actor') api.setRotation=(yaw,pitch)=>{
              live();
              if(!finite(yaw)||Math.abs(yaw)>3.4028234663852886e38||!finite(pitch)||pitch < -90||pitch > 90)throw Error('INVALID_ROTATION');
              if(actions.length>=500)throw Error('OUTPUT_LIMIT');
              const a=create(null);a.target=role;a.effect='rotation';a.yaw=yaw;a.pitch=pitch;append(actions,a);
            };
            context[role]=freeze(api);
          });
          freeze(context);
          const session=create(null);
          session.run=()=>{let returned;open=true;try{returned=body(context.actor,context.target,context.observer,context.world,context.self,context);}finally{open=false;}
            if(returned!==null&&(typeof returned==='object'||typeof returned==='function')&&typeof returned.then==='function')throw Error('ASYNC_UNSUPPORTED');};
          session.finish=()=>{if(lateUse)throw Error('ASYNC_API_CLOSED');const result=create(null);result.ok=true;result.actions=actions;return stringify(result);};
          session.run(); return session.finish();
        };
      })()
      """;
    private final Context cx = new Context(new ContextFactory()) {
        @Override public boolean visibleToScripts(String name, ClassVisibilityContext access) { return false; }
    };
    private final ScriptableObject scope = cx.initSafeStandardObjects();

    GuestExecutor() {
        ScriptableObject.defineProperty(scope, "globalThis", scope, ScriptableObject.DONTENUM, cx);
    }

    private Function compile(String source) {
        var constructor = (Function) scope.get(cx, "Function", scope);
        return (Function) constructor.construct(cx, scope, new Object[]{
            "actor", "target", "observer", "world", "self", "context", "'use strict';\n" + source
        });
    }

    void checkSyntax(String source) { compile(source); }

    String execute(String source, String request) {
        Function body = compile(source);
        var run = (Function) cx.evaluateString(scope, BOOTSTRAP, "reality-card-api.js", 1, null);
        Object result = run.call(cx, scope, scope, new Object[]{request, body});
        return (String) result;
    }
}
