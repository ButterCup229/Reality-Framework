package com.reality.scriptworker;

import com.google.gson.*;
import org.graalvm.polyglot.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Private Java helper entrypoint. All output is data; no game classes or state are present. */
public final class WorkerMain {
    public static void main(String[] args)throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("Generation required");long generation=Long.parseLong(args[0]);
        var session = new WorkerSession(generation);
        try(Engine engine=Engine.newBuilder("js").sandbox(SandboxPolicy.CONSTRAINED).allowExperimentalOptions(false)
                .option("engine.WarnInterpreterOnly","false").useSystemProperties(false)
                .in(InputStream.nullInputStream()).out(OutputStream.nullOutputStream()).err(OutputStream.nullOutputStream()).build()){
            try(Context warm=GuestExecutor.context(engine)){warm.eval(GuestExecutor.BOOTSTRAP);}
            var ready=new JsonObject();ready.addProperty("type","ready");ready.addProperty("protocol",WorkerProtocol.VERSION);ready.addProperty("generation",generation);
            ready.addProperty("apiVersion",WorkerProtocol.API_VERSION);ready.addProperty("sourceVersion",1);ready.addProperty("engineVersion","24.1.2");ready.addProperty("heapMaxBytes",Runtime.getRuntime().maxMemory());WorkerProtocol.send(ready);
            for(byte[] frame;(frame=WorkerProtocol.read(System.in))!=null;){
                var envelope=JsonParser.parseString(new String(frame,StandardCharsets.UTF_8)).getAsJsonObject();
                var accepted=session.accept(envelope);
                var request=accepted.payload();
                JsonObject result;
                try(Context context=GuestExecutor.context(engine)){
                    if(request.get("mode").getAsString().equals("syntax-check")){
                        GuestExecutor.checkSyntax(context,request.get("source").getAsString());
                        result=new JsonObject();result.addProperty("ok",true);result.add("actions",new JsonArray());
                    }else result=JsonParser.parseString(GuestExecutor.execute(context,request.toString())).getAsJsonObject();
                }
                catch(Throwable failure){
                    if(failure instanceof OutOfMemoryError||(failure instanceof PolyglotException polyglot&&polyglot.isResourceExhausted()))Runtime.getRuntime().halt(73);
                    result=WorkerProtocol.error(failure.getClass().getSimpleName()+": "+failure.getMessage());
                }
                WorkerProtocol.send(session.result(accepted,result));
            }
        }
    }
}
