package com.reality.neoforge.creator.content;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.content.BlockAuthoringSourceStore;
import com.reality.common.creator.content.BlockInstanceOverrideStore;
import com.reality.common.creator.script.PhysicalScriptPrograms;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentPreparation;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** Creator-only source exchange; source graphs never go to player block updates. */
public final class ExternalBlockInstanceEditor {
    private static MinecraftServer server;private static BlockAuthoringSourceStore sources;
    private ExternalBlockInstanceEditor(){}
    public static void start(MinecraftServer current,Path data){stop();server=current;try{sources=new BlockAuthoringSourceStore(data);}catch(Exception error){RealityMod.LOGGER.error("Block author sources unavailable; gameplay definitions retained",error);}}
    public static void stop(){server=null;sources=null;}
    private static void ready(ServerPlayer actor){if(!actor.hasPermissions(2))throw new IllegalStateException("需要创作权限");if(server!=actor.getServer()||sources==null)throw new IllegalStateException("方块作者源暂不可用，请检查日志；现有运行配置保留");}
    public static void retainPublishedSources(ServerPlayer actor,JsonObject document,String board,ExternalContentCompiler.Product product){
        retainPublishedSources(actor,document,board,product,Map.of());
    }
    public static void retainPublishedSources(ServerPlayer actor,JsonObject document,String board,ExternalContentCompiler.Product product,Map<AssetBundle.Reference,com.reality.core.creator.appearance.VisualAssetReference> assets){
        if(product.item()==null||product.item().placements().isEmpty())return;ready(actor);
        var rows=new ArrayList<BlockAuthoringSourceStore.Source>();for(var flow:new HashSet<>(product.item().placements().values()))rows.add(BlockAuthoringSourceStore.create(product.id(),document,board,flow,assets));
        // Private content-addressed sources may precede a failed publication as harmless orphans;
        // their fingerprints can never claim a different effective runtime definition.
        try{for(var row:rows)sources.save(row);}catch(IOException error){throw new IllegalStateException("作者源保存失败；未发布模板",error);}
    }
    public static JsonObject execute(ServerPlayer actor,JsonObject body,JsonObject draft)throws IOException{
        return execute(actor,body,draft,null);
    }
    public static java.util.concurrent.CompletableFuture<JsonObject> executeAsync(ServerPlayer actor,JsonObject request,JsonObject draft,java.util.function.BooleanSupplier draftCurrent){
        try{
            ready(actor);var body=request.deepCopy();if(!"apply".equals(body.get("operation").getAsString()))return java.util.concurrent.CompletableFuture.completedFuture(execute(actor,body,draft));
            var locator=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(body.get("locator"),BlockInstanceOverrideStore.Locator.class);var current=BlueprintBlockOverrides.readLoaded(actor,locator.dimension(),BlockPos.of(locator.position()));
            if(!current.locator().equals(locator)||current.revision()!=body.get("expectedRevision").getAsLong()||!current.effectiveHash().equals(body.get("expectedHash").getAsString())||!draftCurrent.getAsBoolean())throw new IllegalStateException("方块或草稿已变化，请重新读取");
            var document=body.getAsJsonObject("document");if(document==null||document.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>BlockAuthoringSourceStore.MAX_RECORD_BYTES)throw new IllegalArgumentException("方块作者源缺失或超过容量");
            var boards=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");if(boards.size()!=1)throw new IllegalArgumentException("实例编辑只能包含一套放置流程");String board=boards.get(0).getAsJsonObject().get("id").getAsString();
            var product=ExternalContentPreparation.prepare(document,board).product();
            if(product.item()==null||!product.id().equals(locator.item())||product.item().placements().size()!=1)throw new IllegalArgumentException("实例编辑不能更换所属模板或添加流程");var flow=product.item().placements().values().iterator().next();if(!flow.id().equals(locator.flow()))throw new IllegalArgumentException("不能更换原放置入口");
            BlueprintBlockOverrides.validateApply(actor,locator,current.revision(),current.effectiveHash(),flow,product.definitions());
            var acceptedServer=server;var acceptedSources=sources;
            return PhysicalInstanceChecks.check(actor,product,()->server==acceptedServer&&sources==acceptedSources&&draftCurrent.getAsBoolean(),()->execute(actor,body,draft,product));
        }catch(Exception error){return java.util.concurrent.CompletableFuture.failedFuture(error);}
    }
    private static JsonObject execute(ServerPlayer actor,JsonObject body,JsonObject draft,ExternalContentCompiler.Product validated)throws IOException{
        if(!actor.hasPermissions(2))throw new IllegalStateException("需要创作权限");if(server!=actor.getServer())throw new IllegalStateException("世界创作会话已失效");
        String operation=body.get("operation").getAsString();
        if(!operation.equals("apply"))PhysicalInstanceChecks.invalidate(actor);
        if(operation.equals("read")){
            BlueprintBlockOverrides.Snapshot current;
            if(body.has("locator")){var locator=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(body.get("locator"),BlockInstanceOverrideStore.Locator.class));current=BlueprintBlockOverrides.readLoaded(actor,locator.dimension(),BlockPos.of(locator.position()));if(!current.locator().equals(locator))throw new IllegalStateException("原方块已更换；不会切换到新实例");}
            else current=target(actor);
            return response(actor,current,draft,"已读取真实方块配置；编辑副本不会修改模板草稿");
        }
        if(!Set.of("apply","restore").contains(operation))throw new IllegalArgumentException("未知实例操作");
        var locator=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(body.get("locator"),BlockInstanceOverrideStore.Locator.class));long revision=body.get("expectedRevision").getAsLong();String hash=body.get("expectedHash").getAsString();
        BlueprintBlockOverrides.Snapshot result;
        if(operation.equals("restore"))result=BlueprintBlockOverrides.restore(actor,locator,revision,hash);
        else{
            ready(actor);var current=BlueprintBlockOverrides.readLoaded(actor,locator.dimension(),BlockPos.of(locator.position()));
            if(!current.locator().equals(locator)||current.revision()!=revision||!current.effectiveHash().equals(hash))throw new IllegalStateException("实例或模板已变化，请重新读取；未应用旧编辑内容");
            var document=body.getAsJsonObject("document");if(document==null||document.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>BlockAuthoringSourceStore.MAX_RECORD_BYTES)throw new IllegalArgumentException("实例作者源缺失或超过容量");
            var boards=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");if(boards.size()!=1)throw new IllegalArgumentException("实例编辑只能包含一套放置流程");String board=boards.get(0).getAsJsonObject().get("id").getAsString();
            var content=ExternalContentPreparation.prepare(document,board);
            var prepared=content.assets();var plan=content.assetPlan();var assets=content.references();
            var product=content.product();if(product.item()==null||!product.id().equals(locator.item())||product.item().placements().size()!=1)throw new IllegalArgumentException("实例编辑不能更换所属模板或添加另一套放置流程");
            var flow=product.item().placements().values().iterator().next();if(!flow.id().equals(locator.flow()))throw new IllegalArgumentException("实例编辑不能删除或更换原放置入口卡");
            if(validated==null&&!PhysicalScriptPrograms.scripts(product).isEmpty()||validated!=null&&!validated.equals(product))throw new IllegalStateException("方块代码需要对这份准确配置完成异步检查，不能绕过验证");
            BlueprintBlockOverrides.validateApply(actor,locator,revision,hash,flow,product.definitions());
            var source=BlockAuthoringSourceStore.create(locator.item(),document,board,flow,assets);
            if(!prepared.assetsByHash().isEmpty()){
                var paths=RealityMod.getInstance().getPathProvider().resolveWorldPaths(actor.getServer());
                var committed=new PublishedAssetStore(paths.assetsDir()).commit(prepared);
                if(!committed.equals(plan))throw new IllegalStateException("实例素材计划发生变化，原配置保留");
                com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance().ensurePublished(actor.getServer(),assets.values());
            }
            sources.save(source);
            var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();var missing=product.definitions().stream().map(com.reality.core.variable.VariableDefinition::id).filter(id->!registry.contains(id)).toList();
            result=commitWithDefinitionReceipt(()->missing.stream().filter(registry::contains).map(Object::toString).toList(),()->{
                var latest=BlueprintBlockOverrides.readLoaded(actor,locator.dimension(),BlockPos.of(locator.position()));return latest.locator().equals(locator)&&latest.revision()==revision&&latest.effectiveHash().equals(hash);
            },()->{CreatorWorkbenchService.ensureExternalBlockDefinitions(actor,product.definitions());return BlueprintBlockOverrides.apply(actor,locator,revision,hash,flow);});
        }
        return response(actor,result,draft,operation.equals("restore")?"已恢复继承当前模板；数值、库存和进度均保留":"已仅应用到此实例；它不再随模板更新，数值、库存和进度均保留");
    }
    @FunctionalInterface interface InstanceCommit<T>{T run()throws IOException;}
    /** Definition and instance stores have separate commit points. Never remove a definition
     * after a later failure: another accepted object may already reference it. */
    static <T> T commitWithDefinitionReceipt(java.util.function.Supplier<List<String>> registered,java.util.function.BooleanSupplier unchanged,InstanceCommit<T> commit)throws IOException{
        try{return commit.run();}catch(IOException|RuntimeException error){
            var added=registered.get();if(added.isEmpty())throw error;
            boolean original=false;try{original=unchanged.getAsBoolean();}catch(RuntimeException unavailable){/* A missing/unloaded target cannot establish a rejected write. */}
            String outcome=original?"实例未应用，原配置仍保留":"实例结果待确认，请先重新读取";
            throw new IllegalStateException("数值定义已注册："+String.join("、",added)+"；"+outcome+"。已注册定义予以保留，未自动给予任何数值；工作副本可以保留后修正。原因："+Objects.toString(error.getMessage(),error.getClass().getSimpleName()),error);
        }
    }
    private static BlueprintBlockOverrides.Snapshot target(ServerPlayer actor){
        double reach=actor.blockInteractionRange();if(!Double.isFinite(reach)||reach<=0)throw new IllegalStateException("当前没有有效方块交互距离");reach=Math.min(16,reach);
        var eye=actor.getEyePosition();var look=actor.getViewVector(1);var level=actor.serverLevel();for(double step=0;step<=reach+.25;step+=.25)if(!level.hasChunkAt(BlockPos.containing(eye.add(look.scale(Math.min(step,reach))))))throw new IllegalStateException("准星方向有未加载区块；不会强制加载");
        var hit=level.clip(new ClipContext(eye,eye.add(look.scale(reach)),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,actor));
        if(hit.getType()!=HitResult.Type.BLOCK)throw new IllegalStateException("请在游戏中用准星对准一个 Reality 已放置方块，再回编辑器点击读取");
        return BlueprintBlockOverrides.readLoaded(actor,level.dimension().location().toString(),hit.getBlockPos());
    }
    private static JsonObject response(ServerPlayer actor,BlueprintBlockOverrides.Snapshot snapshot,JsonObject draft,String message){
        var key=net.minecraft.resources.ResourceLocation.tryParse(snapshot.locator().dimension());
        var level=key==null?null:actor.getServer().getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,key));
        var pos=BlockPos.of(snapshot.locator().position());
        boolean privateItem=level!=null&&level.hasChunkAt(pos)&&level.getBlockEntity(pos) instanceof BlueprintBlockEntity block&&!BlueprintItemOverrides.reference(block.source()).isEmpty();
        String inheritance=privateItem?"放置时的物品配置":"当前模板";
        if(privateItem&&message.startsWith("已恢复继承"))message="已恢复继承放置时的物品配置；不改公共模板，数值、库存和进度均保留";
        var result=new JsonObject();var wireLocator=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(snapshot.locator()).getAsJsonObject();wireLocator.addProperty("position",Long.toString(snapshot.locator().position()));result.add("locator",wireLocator);var position=BlockPos.of(snapshot.locator().position());result.addProperty("x",position.getX());result.addProperty("y",position.getY());result.addProperty("z",position.getZ());result.addProperty("revision",snapshot.revision());result.addProperty("effectiveHash",snapshot.effectiveHash());result.addProperty("mode",snapshot.mode());result.addProperty("message",message);
        result.addProperty("inheritanceLabel",inheritance);
        var source=sources==null?null:sources.find(snapshot.locator().item(),snapshot.effectiveHash()).orElse(null);
        if(source==null&&draft!=null){try{for(var raw:draft.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards")){String id=raw.getAsJsonObject().get("id").getAsString();if(!UUID.nameUUIDFromBytes(("reality:external-content:"+id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).equals(snapshot.locator().item()))continue;var prepared=ExternalAssetCompiler.prepare(draft,id);var assets=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));source=BlockAuthoringSourceStore.create(snapshot.locator().item(),draft,id,snapshot.effective(),assets);break;}}catch(RuntimeException unavailable){/* Exact source cannot be inferred safely from an unrelated/newer draft. */}}
        result.addProperty("editable",source!=null);if(source!=null)result.add("document",source.document());else result.addProperty("sourceNotice","缺少对应作者源，暂不可编辑；恢复继承仍可用。请勿用新草稿冒充旧实例配置。");if(!snapshot.warning().isEmpty()){result.addProperty("warning",snapshot.warning());result.addProperty("message",message+"。"+snapshot.warning());}return result;
    }
}
