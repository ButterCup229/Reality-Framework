package com.reality.neoforge.creator.content;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.script.PhysicalScriptPrograms;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;

import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Only immutable proposals cross the worker boundary. No instance or source store is
 * written until the creator, draft, catalog and exact object are revalidated. */
final class PhysicalInstanceChecks {
    private static final Map<ServerPlayer,UUID> PENDING=new WeakHashMap<>();
    @FunctionalInterface interface Commit {JsonObject run()throws Exception;}
    static void invalidate(ServerPlayer player){PENDING.remove(player);}
    static CompletableFuture<JsonObject> check(ServerPlayer actor,ExternalContentCompiler.Product product,BooleanSupplier current,Commit commit){
        try{
            if(PENDING.containsKey(actor))throw new IllegalStateException("实例代码正在检查，请等待回执；重新读取目标可取消旧检查");
            var scripts=PhysicalScriptPrograms.scripts(product);
            if(scripts.isEmpty())return CompletableFuture.completedFuture(commit.run());
            if(PENDING.size()>=16)throw new IllegalStateException("实例代码检查容量已满，请稍后重试");
            ExternalJavaScriptRuntime.validateNativeStatuses(PhysicalScriptPrograms.programs(product));
            var server=actor.getServer();var catalogs=CreatorWorkbenchService.publicationCurrent(server);var token=UUID.randomUUID();PENDING.put(actor,token);
            var result=new CompletableFuture<JsonObject>();
            ExternalJavaScriptRuntime.validate(scripts).whenComplete((unused,error)->{
                Runnable finish=()->{try{
                    if(error!=null)throw new java.util.concurrent.CompletionException(error);
                    if(!token.equals(PENDING.get(actor))||server.getPlayerList().getPlayer(actor.getUUID())!=actor||!actor.hasPermissions(2)||!catalogs.getAsBoolean()||!current.getAsBoolean())throw new IllegalStateException("检查期间目标选择、权限、世界草稿或模板已变化；未应用实例配置");
                    result.complete(commit.run());
                }catch(Exception failure){result.completeExceptionally(failure);}finally{PENDING.remove(actor,token);}};
                try{if(server.isSameThread())finish.run();else server.execute(finish);}catch(Exception failure){result.completeExceptionally(failure);}
            });return result;
        }catch(Exception error){return CompletableFuture.failedFuture(error);}
    }
    private PhysicalInstanceChecks(){}
}
