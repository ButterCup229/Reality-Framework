package com.reality.neoforge.creator.content;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityInstanceOverrideStore;
import com.reality.common.creator.script.PhysicalScriptPrograms;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentPreparation;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.BlueprintEntityOverrides;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Creator-only source exchange for a real living entity. It never spawns a replacement,
 * republishes a shared template, or sends private author graphs in player projections. */
public final class ExternalEntityInstanceEditor {
    private static MinecraftServer server;
    private static EntityAuthoringSourceStore sources;
    private ExternalEntityInstanceEditor(){}

    public static void start(MinecraftServer current,Path data){
        stop();server=current;
        try{sources=new EntityAuthoringSourceStore(data);}
        catch(Exception error){RealityMod.LOGGER.error("Entity author sources unavailable; gameplay definitions retained",error);}
    }
    public static void stop(){server=null;sources=null;}
    private static void authorize(ServerPlayer actor){
        if(!actor.hasPermissions(2))throw new IllegalStateException("需要创作权限");
        if(server!=actor.getServer())throw new IllegalStateException("世界创作会话已失效");
    }
    private static void ready(ServerPlayer actor){
        authorize(actor);
        if(sources==null)throw new IllegalStateException("生物作者源暂不可用，请检查日志；现有运行配置保留");
    }
    public static void retainPublishedSources(ServerPlayer actor,JsonObject document,String board,
            ExternalContentCompiler.Product product,Map<AssetBundle.Reference,VisualAssetReference> assets){
        if(product.entity()==null)return;ready(actor);
        var source=EntityAuthoringSourceStore.create(product.id(),document,board,product.entity(),assets);
        // An unreferenced immutable source after a failed publication cannot impersonate a
        // different runtime definition: lookup always includes its exact fingerprint.
        try{sources.save(source);}catch(IOException error){throw new IllegalStateException("生物作者源保存失败；未发布模板",error);}
    }

    public static JsonObject execute(ServerPlayer actor,JsonObject body,JsonObject draft)throws IOException{
        return execute(actor,body,draft,null);
    }
    public static java.util.concurrent.CompletableFuture<JsonObject> executeAsync(ServerPlayer actor,JsonObject request,JsonObject draft,java.util.function.BooleanSupplier draftCurrent){
        try{
            ready(actor);var body=request.deepCopy();if(!"apply".equals(body.get("operation").getAsString()))return java.util.concurrent.CompletableFuture.completedFuture(execute(actor,body,draft));
            var target=locator(body);String dimension=dimension(body);var current=BlueprintEntityOverrides.readLoaded(actor,dimension,target.instance());
            if(!current.locator().equals(target)||current.revision()!=body.get("expectedRevision").getAsLong()||!current.effectiveHash().equals(body.get("expectedHash").getAsString())||!draftCurrent.getAsBoolean())throw new IllegalStateException("生物或草稿已变化，请重新读取");
            var document=body.getAsJsonObject("document");if(document==null||document.toString().getBytes(StandardCharsets.UTF_8).length>EntityAuthoringSourceStore.MAX_RECORD_BYTES)throw new IllegalArgumentException("生物作者源缺失或超过容量");
            var boards=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");if(boards.size()!=1)throw new IllegalArgumentException("实例编辑只能包含一个生物画板");String board=boards.get(0).getAsJsonObject().get("id").getAsString();
            var product=ExternalContentPreparation.prepare(document,board).product();
            if(product.entity()==null||!product.id().equals(target.template()))throw new IllegalArgumentException("实例编辑不能更换原生物模板");BlueprintEntityOverrides.validateApply(actor,target,dimension,current.revision(),current.effectiveHash(),product.entity(),product.definitions());
            var acceptedServer=server;var acceptedSources=sources;
            return PhysicalInstanceChecks.check(actor,product,()->server==acceptedServer&&sources==acceptedSources&&draftCurrent.getAsBoolean(),()->execute(actor,body,draft,product));
        }catch(Exception error){return java.util.concurrent.CompletableFuture.failedFuture(error);}
    }
    private static JsonObject execute(ServerPlayer actor,JsonObject body,JsonObject draft,ExternalContentCompiler.Product validated)throws IOException{
        authorize(actor);String operation=body.get("operation").getAsString();
        if(!operation.equals("apply"))PhysicalInstanceChecks.invalidate(actor);
        if(operation.equals("read")){
            BlueprintEntityOverrides.Snapshot current;
            if(body.has("locator")){
                var target=locator(body);
                current=BlueprintEntityOverrides.readLoaded(actor,dimension(body),target.instance());
                if(!current.locator().equals(target))throw new IllegalStateException("原生物的模板已更换；不会切换到新对象");
            }else current=target(actor);
            return response(actor,current,draft,"已读取这只生物的真实配置；编辑副本不会修改模板草稿");
        }
        if(!Set.of("apply","restore").contains(operation))throw new IllegalArgumentException("未知生物实例操作");
        var target=locator(body);String dimension=dimension(body);
        long revision=body.get("expectedRevision").getAsLong();String hash=body.get("expectedHash").getAsString();
        BlueprintEntityOverrides.Snapshot result;
        if(operation.equals("restore"))result=BlueprintEntityOverrides.restore(actor,target,dimension,revision,hash);
        else{
            ready(actor);var current=BlueprintEntityOverrides.readLoaded(actor,dimension,target.instance());
            if(!current.locator().equals(target)||current.revision()!=revision||!current.effectiveHash().equals(hash))
                throw new IllegalStateException("实例或继承模板已变化，请重新读取；未应用旧编辑内容");
            var document=body.getAsJsonObject("document");
            if(document==null||document.toString().getBytes(StandardCharsets.UTF_8).length>EntityAuthoringSourceStore.MAX_RECORD_BYTES)
                throw new IllegalArgumentException("生物实例作者源缺失或超过容量");
            var boards=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");
            if(boards.size()!=1)throw new IllegalArgumentException("生物实例编辑只能包含一个生物画板");
            String board=boards.get(0).getAsJsonObject().get("id").getAsString();
            var content=ExternalContentPreparation.prepare(document,board);
            var prepared=content.assets();var plan=content.assetPlan();var assets=content.references();
            var product=content.product();
            if(product.entity()==null||!product.id().equals(target.template()))
                throw new IllegalArgumentException("实例编辑不能更换所属生物模板或变成物品／方块");
            if(validated==null&&!PhysicalScriptPrograms.scripts(product).isEmpty()||validated!=null&&!validated.equals(product))throw new IllegalStateException("生物代码需要对这份准确配置完成异步检查，不能绕过验证");
            BlueprintEntityOverrides.validateApply(actor,target,dimension,revision,hash,product.entity(),product.definitions());
            var source=EntityAuthoringSourceStore.create(target.template(),document,board,product.entity(),assets);
            if(!prepared.assetsByHash().isEmpty()){
                var paths=RealityMod.getInstance().getPathProvider().resolveWorldPaths(actor.getServer());
                var committed=new PublishedAssetStore(paths.assetsDir()).commit(prepared);
                if(!committed.equals(plan))throw new IllegalStateException("生物实例素材计划发生变化，原配置保留");
                com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance().ensurePublished(actor.getServer(),assets.values());
            }
            sources.save(source);
            var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();
            var missing=product.definitions().stream().map(com.reality.core.variable.VariableDefinition::id).filter(id->!registry.contains(id)).toList();
            result=ExternalBlockInstanceEditor.commitWithDefinitionReceipt(
                ()->missing.stream().filter(registry::contains).map(Object::toString).toList(),
                ()->{var latest=BlueprintEntityOverrides.readLoaded(actor,dimension,target.instance());return latest.locator().equals(target)&&latest.revision()==revision&&latest.effectiveHash().equals(hash);},
                ()->{CreatorWorkbenchService.ensureExternalEntityDefinitions(actor,product.definitions());return BlueprintEntityOverrides.apply(actor,target,dimension,revision,hash,product.entity());});
        }
        return response(actor,result,draft,operation.equals("restore")
                ?"已恢复继承当前生物模板；生命、自身数值、实际装备和已有进度保留"
                :"已仅应用到这只生物；同模板其他生物不变，生命、自身数值、实际装备和已有进度保留");
    }
    private static EntityInstanceOverrideStore.Locator locator(JsonObject body){
        return Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(body.get("locator"),EntityInstanceOverrideStore.Locator.class),"缺少原生物身份");
    }
    private static String dimension(JsonObject body){
        if(!body.has("dimension")||body.get("dimension").isJsonNull())throw new IllegalArgumentException("缺少读取生物时的维度，请重新选择目标");
        return body.get("dimension").getAsString();
    }

    private static BlueprintEntityOverrides.Snapshot target(ServerPlayer actor){
        double reach=actor.entityInteractionRange();
        if(!Double.isFinite(reach)||reach<=0)throw new IllegalStateException("当前没有有效生物交互距离");
        reach=Math.min(16,reach);var eye=actor.getEyePosition();var look=actor.getViewVector(1);var level=actor.serverLevel();var end=eye.add(look.scale(reach));
        for(double step=0;step<=reach+.25;step+=.25)
            if(!level.hasChunkAt(BlockPos.containing(eye.add(look.scale(Math.min(step,reach))))))throw new IllegalStateException("准星方向有未加载区块；不会强制加载");
        var block=level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,actor));
        double nearest=block.getType()==HitResult.Type.BLOCK?eye.distanceToSqr(block.getLocation()):reach*reach;
        LivingEntity selected=null;
        for(var candidate:level.getEntities(actor,actor.getBoundingBox().expandTowards(look.scale(reach)).inflate(1),
                e->e instanceof LivingEntity&&!(e instanceof Player)&&e.isAlive()&&!e.isRemoved()&&!e.isSpectator()&&e.isPickable())){
            var bounds=candidate.getBoundingBox().inflate(candidate.getPickRadius());
            var intersection=bounds.contains(eye)?Optional.of(eye):bounds.clip(eye,end);if(intersection.isEmpty())continue;
            double distance=eye.distanceToSqr(intersection.get());
            if(distance<nearest||(selected==null&&block.getType()!=HitResult.Type.BLOCK&&distance==nearest)){
                selected=(LivingEntity)candidate;nearest=distance;
            }
        }
        if(selected==null)throw new IllegalStateException("请在游戏中近距离用准星对准一只 Reality 生物，再回编辑器读取；墙后目标不会被选中");
        return BlueprintEntityOverrides.readLoaded(actor,level.dimension().location().toString(),selected.getUUID());
    }
    private static JsonObject response(ServerPlayer actor,BlueprintEntityOverrides.Snapshot snapshot,JsonObject draft,String message){
        var result=new JsonObject();result.addProperty("kind","entity");result.add("locator",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(snapshot.locator()));
        result.addProperty("dimension",snapshot.dimension());result.addProperty("name",snapshot.effective().name());
        result.addProperty("revision",snapshot.revision());result.addProperty("effectiveHash",snapshot.effectiveHash());result.addProperty("mode",snapshot.mode());result.addProperty("message",message);
        var level=actor.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(snapshot.dimension())));
        var entity=level==null?null:level.getEntity(snapshot.locator().instance());
        if(entity!=null){result.addProperty("x",entity.getX());result.addProperty("y",entity.getY());result.addProperty("z",entity.getZ());}
        var source=sources==null?null:sources.find(snapshot.locator().template(),snapshot.effectiveHash()).orElse(null);
        if(source==null&&draft!=null){
            try{
                for(var raw:draft.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards")){
                    String id=raw.getAsJsonObject().get("id").getAsString();
                    if(!UUID.nameUUIDFromBytes(("reality:external-content:"+id).getBytes(StandardCharsets.UTF_8)).equals(snapshot.locator().template()))continue;
                    var prepared=ExternalAssetCompiler.prepare(draft,id);var assets=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));
                    source=EntityAuthoringSourceStore.create(snapshot.locator().template(),draft,id,snapshot.effective(),assets);break;
                }
            }catch(RuntimeException unavailable){/* A newer/unrelated draft is not the accepted entity source. */}
        }
        result.addProperty("editable",source!=null);
        if(source!=null)result.add("document",source.document());
        else result.addProperty("sourceNotice","缺少对应生物作者源，暂不可编辑；恢复继承仍可用。请勿用新模板草稿冒充这只生物的旧配置。");
        if(!snapshot.warning().isEmpty()){result.addProperty("warning",snapshot.warning());result.addProperty("message",message+"。"+snapshot.warning());}
        return result;
    }
}
