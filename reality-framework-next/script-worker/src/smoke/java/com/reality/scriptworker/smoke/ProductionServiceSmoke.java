package com.reality.scriptworker.smoke;

import com.google.gson.*;
import com.reality.common.script.javascript.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Explicit Windows host integration check. Does not start Minecraft or modify a world. */
public final class ProductionServiceSmoke {
    private static final List<String> checks = new ArrayList<>();
    private static void check(boolean accepted, String label) {
        if (!accepted) throw new AssertionError(label);
        checks.add(label); System.out.println("PASS " + label);
    }
    private static JavaScriptInvocation invocation(String source) {
        var access = new JavaScriptAccess(Set.of("san"),Set.of("san","secret","new"),Set.of("minecraft:strength"),Set.of("test:bonus"));
        return new JavaScriptInvocation(JavaScriptProgram.of(source),
            Map.of(JavaScriptRole.ACTOR,new JavaScriptSnapshot(Map.of("san",20d),Set.of("san","secret"))),
            Map.of(JavaScriptRole.ACTOR,access));
    }
    private static JavaScriptResult run(ProcessJavaScriptService service, String source) throws Exception {
        return service.submit(invocation(source),Duration.ofSeconds(5)).get(25,TimeUnit.SECONDS);
    }
    private static String sha(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
    private static WorkerDistribution distribution(Path root) throws Exception {
        var manifest = new JsonObject(); manifest.addProperty("format",1);manifest.addProperty("protocol",2);
        manifest.addProperty("apiVersion",JavaScriptProgram.API_VERSION);manifest.addProperty("sourceVersion",JavaScriptProgram.SOURCE_VERSION);
        manifest.addProperty("engineVersion","kubejs-rhino-2101");manifest.addProperty("mainClass",WorkerDistribution.MAIN_CLASS);
        var jars = new JsonArray();
        try(var paths = Files.list(root.resolve("lib"))) {
            for(Path jar:paths.sorted().toList()) {
                var entry=new JsonObject();entry.addProperty("path","lib/"+jar.getFileName());entry.addProperty("sha256",sha(jar));jars.add(entry);
            }
        }
        manifest.add("jars",jars);
        Path file=root.resolve("runtime-manifest.json");Files.writeString(file,manifest.toString(),StandardCharsets.UTF_8);
        return WorkerDistribution.load(root,sha(file));
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=2)throw new IllegalArgumentException("Pass the staged runtime directory");
        Path root=Path.of(args[0]).toAbsolutePath();WorkerDistribution distribution=distribution(root).withExternalEngine(Path.of(args[1]));
        ProcessJavaScriptService service=new ProcessJavaScriptService(distribution,ProcessJavaScriptService.Options.defaults(root.resolve("scratch")));
        long start=System.nanoTime();
        try {
            check(service.check(JavaScriptProgram.of("while(true){};actor.add('forbidden',1);"),Duration.ofSeconds(5)).get(25,TimeUnit.SECONDS).successful(),"syntax-only does not execute an infinite loop or API call");
            check(service.check(JavaScriptProgram.of("return )"),Duration.ofSeconds(5)).get(25,TimeUnit.SECONDS).outcome()==JavaScriptResult.Outcome.SCRIPT_ERROR,"syntax-only rejects malformed function body");
            var turn=run(service,"actor.setRotation(180,0);");
            check(turn.successful() && turn.actions().size()==1 && turn.actions().getFirst().operation()==JavaScriptAction.Operation.ROTATION
                    && turn.actions().getFirst().value()==180 && turn.actions().getFirst().pitch()==0,"actor turns north without ID: "+turn.error());
            for (var bad : List.of("target.setRotation(180,0)", "actor.setRotation(180,91)", "actor.setRotation(NaN,0)")) {
                var rejected = run(service, bad);
                check(!rejected.successful() && rejected.actions().isEmpty(),"invalid rotation rejected");
            }
            var result=run(service,"if (!actor.has('san') || actor.get('san') !== 20) throw Error('read'); actor.add('san',1);actor.set('secret',2);actor.grant('new',3);actor.status('minecraft:strength',2,20);actor.buff('test:bonus','san',4,40);");
            check(result.successful()&&result.actions().size()==5,"seven APIs; write-only binding does not require read value");
            check(service.diagnostics().memory().assignedBeforeResume(),"Job assignment and policy readback before ResumeThread");
            long pid=service.diagnostics().recentPids().getFirst();
            for(int i=0;i<20;i++)check(run(service,"if(globalThis.marker)throw Error('leaked');globalThis.marker=1;actor.add('san',1);").successful(),"fresh Context "+i);
            check(service.diagnostics().recentPids().size()==1,"twenty-one requests reuse one helper PID "+pid);
            for(String code:List.of("actor.get('secret');","actor.add('denied',1);","actor.status('minecraft:speed',1,20);","actor.buff('test:denied','san',1,20);","Java.type('java.lang.Runtime');","Set.prototype.has=()=>true;actor.get('secret');","return Promise.resolve(1);","Promise.resolve().then(()=>{try{actor.add('san',1);}catch(e){}});","actor.add('san',1);throw Error('abort');")) {
                var rejected=run(service,code);check(rejected.outcome()==JavaScriptResult.Outcome.SCRIPT_ERROR&&rejected.actions().isEmpty(),"rejected atomically: "+code);
            }
            var infinite=service.submit(invocation("for(;;){}"),Duration.ofMillis(200));
            var queued=service.submit(invocation("actor.add('san',2);"),Duration.ofSeconds(5));
            check(infinite.get(10,TimeUnit.SECONDS).outcome()==JavaScriptResult.Outcome.TIMEOUT,"infinite loop deadline kills generation");
            check(queued.get(10,TimeUnit.SECONDS).outcome()==JavaScriptResult.Outcome.WORKER_LOST,"pending request fails without replay");
            check(ProcessHandle.of(pid).isEmpty(),"timed-out helper PID reaped");
            check(service.submit(invocation(""),Duration.ofSeconds(1)).isCompletedExceptionally(),"broken service requires explicit restart");
            service.restart();check(run(service,"actor.add('san',1);").successful(),"explicit restart starts a new guarded generation");
            check(service.diagnostics().recentPids().size()==2,"new generation has distinct process");
            var active=service.submit(invocation("for(;;){}"),Duration.ofSeconds(5));
            service.close();check(active.get(5,TimeUnit.SECONDS).outcome()==JavaScriptResult.Outcome.SERVICE_CLOSED,"close resolves an active or queued request");
            check(!service.diagnostics().backgroundThreadsAlive(),"close joins dispatcher watchdog and both pipe readers");
            for(long known:service.diagnostics().recentPids())check(ProcessHandle.of(known).isEmpty(),"close reaps helper "+known);
        } finally {service.close();}
        var evidence=new JsonObject();evidence.addProperty("jnaVersion",com.sun.jna.Native.VERSION);evidence.addProperty("checks",checks.size());
        evidence.addProperty("elapsedMillis",(System.nanoTime()-start)/1_000_000);evidence.add("diagnostics",new Gson().toJsonTree(service.diagnostics()));evidence.add("passed",new Gson().toJsonTree(checks));
        Files.writeString(root.resolve("production-service-evidence.json"),new GsonBuilder().setPrettyPrinting().create().toJson(evidence));
        System.out.println("PRODUCTION_JAVASCRIPT_SERVICE_PASS "+checks.size());
    }
}
