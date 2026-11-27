package com.reality.neoforge.creator.content;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.common.creator.script.PhysicalScriptPrograms;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentPreparation;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Creator-only, explicit copy-on-write of the selected physical item. Read sessions use
 * a server lease, not new NBT IDs, so merely opening the editor never breaks stacking. */
public final class ExternalItemInstanceEditor {
    private static MinecraftServer server;
    private static ItemAuthoringSourceStore sources;
    public record Locator(UUID token,UUID template,UUID player,int slot){}
    private static final class Lease {
        final Locator locator;final boolean wholeStack;ItemStack stack;int count;long revision;UUID pending;
        Lease(Locator locator,ItemStack stack,boolean wholeStack){this.locator=locator;this.stack=stack;this.wholeStack=wholeStack;count=stack.getCount();}
        boolean nativeItem(){return !(stack.getItem() instanceof BlueprintItem);}
    }
    private static final Map<ServerPlayer,Lease> leases=new WeakHashMap<>();
    private ExternalItemInstanceEditor(){}
    public static void start(MinecraftServer current,Path data){
        stop();server=current;
        try{sources=new ItemAuthoringSourceStore(data);}catch(Exception failure){RealityMod.LOGGER.error("Item author sources unavailable; physical items and definitions retained",failure);}
    }
    public static void stop(){server=null;sources=null;leases.clear();}
    private static void authorize(ServerPlayer actor){if(!actor.hasPermissions(2)||actor.getServer()!=server)throw new IllegalStateException("需要当前世界的创作权限");}
    private static void ready(ServerPlayer actor){authorize(actor);if(sources==null)throw new IllegalStateException("物品作者源未就绪，请检查日志；原配置保留");}
    public static void retainPublishedSources(ServerPlayer actor,JsonObject document,String board,
            ExternalContentCompiler.Product product,Map<AssetBundle.Reference,VisualAssetReference> assets){
        if(product.item()==null)return;ready(actor);
        var source=ItemAuthoringSourceStore.create(product.id(),document,board,product.item(),assets);
        try{sources.save(source);}catch(IOException failure){throw new IllegalStateException("物品作者源保存失败；未发布模板",failure);}
    }
    private static Lease select(ServerPlayer actor,boolean wholeStack){
        var stack=actor.getMainHandItem();
        if(stack.isEmpty())throw new IllegalArgumentException("请把要编辑的物品拿在主手");
        var template=stack.getItem() instanceof BlueprintItem?BlueprintItem.id(stack).orElseThrow(()->new IllegalArgumentException("Reality 物品缺少模板身份")):NativeItemBoard.template(stack);
        var lease=new Lease(new Locator(UUID.randomUUID(),template,actor.getUUID(),actor.getInventory().selected),stack,wholeStack);leases.put(actor,lease);return lease;
    }
    /** Capture the hand once on the server. Opening a browser later must never
     * silently retarget a different slot or a newly selected item. */
    public static JsonObject openHeld(ServerPlayer actor){
        ready(actor);
        if(!actor.isAlive()||actor.isSpectator())throw new IllegalStateException("当前不能选取物品");
        var stack=actor.getMainHandItem();
        var selection=new JsonObject();
        if(!(stack.getItem() instanceof BlueprintItem)){
            var request=new JsonObject();request.addProperty("operation","select");request.addProperty("target","held");
            selection=NativeObjectBindings.execute(actor,request);
        }
        var lease=select(actor,true);
        selection.addProperty("selected",true);
        selection.add("itemLocator",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(lease.locator));
        return selection;
    }
    private static Lease current(ServerPlayer actor,JsonObject body){
        var locator=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(body.get("locator"),Locator.class);var lease=leases.get(actor);
        if(lease==null||!lease.locator.equals(locator))throw new IllegalStateException("这份物品选择已过期；请结束实例编辑后重新选择，未修改当前手上物品");
        checkTarget(actor,lease);return lease;
    }
    private static void checkTarget(ServerPlayer actor,Lease lease){
        if(actor.getInventory().selected!=lease.locator.slot()||actor.getMainHandItem()!=lease.stack||lease.stack.isEmpty()||lease.stack.getCount()!=lease.count
                ||!(lease.nativeItem()?NativeItemBoard.template(lease.stack).equals(lease.locator.template()):BlueprintItem.id(lease.stack).filter(lease.locator.template()::equals).isPresent()))
            throw new IllegalStateException("原主手物品或数量已变化；请结束实例编辑后重新选中，不会把修改应用到另一件");
    }
    private static ItemBlueprint definition(ServerPlayer actor,Lease lease){return BlueprintItem.definition(lease.stack,actor.level()).orElse(null);}
    private static String hash(ServerPlayer actor,Lease lease){
        var definition=definition(actor,lease);return definition==null?"missing:"+BlueprintItemOverrides.reference(lease.stack):ItemDefinitionSnapshotStore.fingerprint(definition);
    }
    private static void checkExpected(ServerPlayer actor,Lease lease,JsonObject body){
        checkTarget(actor,lease);
        if(!body.has("expectedRevision")||body.get("expectedRevision").getAsLong()!=lease.revision||!body.has("expectedHash")||!body.get("expectedHash").getAsString().equals(hash(actor,lease)))throw new IllegalStateException("单件配置或继承模板已变化；请重新读取，旧副本未应用");
    }
    private record Prepared(String board,AssetBundle assets,PublishedAssetStore.Published plan,
            Map<AssetBundle.Reference,VisualAssetReference> references,ExternalContentCompiler.Product product){}
    private static Prepared prepare(ServerPlayer actor,Lease lease,JsonObject body)throws IOException{
        ready(actor);var document=body.getAsJsonObject("document");
        if(document==null||document.toString().getBytes(StandardCharsets.UTF_8).length>ItemAuthoringSourceStore.MAX_RECORD_BYTES)throw new IllegalArgumentException("单件物品作者源缺失或超出容量");
        var boards=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");
        if(boards.isEmpty()||boards.size()>2)throw new IllegalArgumentException("单件物品编辑只能包含原手持画板和关联丢出画板");
        String board=body.has("boardId")?body.get("boardId").getAsString():boards.get(0).getAsJsonObject().get("id").getAsString();
        var content=ExternalContentPreparation.prepare(document,board);
        var prepared=content.assets();var plan=content.assetPlan();var assets=content.references();
        var product=content.product();
        if(product.item()==null||!product.id().equals(lease.locator.template()))throw new IllegalArgumentException("实例编辑不能更换原模板 ID 或变成另一类实物");
        CreatorWorkbenchService.validateExternalItemInstance(actor,product.item(),product.definitions());preflightSplit(actor,lease);
        return new Prepared(board,prepared,plan,assets,product);
    }
    /** Parse independently first; commit only to the same lease and untouched original.
     * Read-only requests may invalidate selection, but never change item NBT or stacking. */
    public static CompletableFuture<JsonObject> executeAsync(ServerPlayer actor,JsonObject request,JsonObject draft,BooleanSupplier draftCurrent){
        Lease lease=null;UUID token=null;
        try{
            authorize(actor);var body=request.deepCopy();
            if(!"apply".equals(body.get("operation").getAsString()))return CompletableFuture.completedFuture(execute(actor,body,draft));
            lease=current(actor,body);checkExpected(actor,lease,body);
            if(lease.pending!=null)throw new IllegalStateException("这一原件的代码正在检查，请等待回执或重新读取；未重复提交");
            if(!draftCurrent.getAsBoolean())throw new IllegalStateException("世界草稿会话已变化，原件配置保留");
            var prepared=prepare(actor,lease,body);var scripts=PhysicalScriptPrograms.scripts(prepared.product());
            if(scripts.isEmpty())return CompletableFuture.completedFuture(execute(actor,body,draft,prepared));
            if(leases.values().stream().filter(l->l.pending!=null).count()>=16)throw new IllegalStateException("实例代码检查容量已满，请稍后重试");
            ExternalJavaScriptRuntime.validateNativeStatuses(PhysicalScriptPrograms.programs(prepared.product()));
            var acceptedServer=server;var acceptedSources=sources;var catalogCurrent=CreatorWorkbenchService.publicationCurrent(server);
            var acceptedLease=lease;var acceptedStack=lease.stack;var stackSnapshot=acceptedStack.copy();var pendingToken=UUID.randomUUID();lease.pending=pendingToken;token=pendingToken;
            var completion=new CompletableFuture<JsonObject>();
            ExternalJavaScriptRuntime.validate(scripts).whenComplete((ignored,failure)->{
                Runnable finish=()->{
                    try{
                        if(failure!=null)throw new java.util.concurrent.CompletionException(failure);
                        if(server!=acceptedServer||sources!=acceptedSources||acceptedServer.getPlayerList().getPlayer(actor.getUUID())!=actor||!actor.hasPermissions(2)
                                ||leases.get(actor)!=acceptedLease||!Objects.equals(acceptedLease.pending,pendingToken)||!catalogCurrent.getAsBoolean()||!draftCurrent.getAsBoolean())
                            throw new IllegalStateException("检查期间原件选择、权限、登录会话、草稿或模板已变化，未应用单件配置");
                        checkExpected(actor,acceptedLease,body);
                        if(!ItemStack.matches(acceptedStack,stackSnapshot))throw new IllegalStateException("检查期间原件的实际数值、耐久或进度已变化，未覆盖原数据");
                        completion.complete(execute(actor,body,draft,prepared));
                    }catch(Exception error){completion.completeExceptionally(error);}
                    finally{if(Objects.equals(acceptedLease.pending,pendingToken))acceptedLease.pending=null;}
                };
                try{if(acceptedServer.isSameThread())finish.run();else acceptedServer.execute(finish);}
                catch(Exception error){completion.completeExceptionally(error);}
            });return completion;
        }catch(Exception error){if(lease!=null&&token!=null&&Objects.equals(lease.pending,token))lease.pending=null;return CompletableFuture.failedFuture(error);}
    }
    public static JsonObject execute(ServerPlayer actor,JsonObject body,JsonObject draft)throws IOException{
        return execute(actor,body,draft,null);
    }
    private static JsonObject execute(ServerPlayer actor,JsonObject body,JsonObject draft,Prepared validated)throws IOException{
        authorize(actor);String operation=body.get("operation").getAsString();
        if(operation.equals("read"))return response(actor,body.has("locator")?current(actor,body):select(actor,!(actor.getMainHandItem().getItem() instanceof BlueprintItem)),draft,"已读取选中的主手物品","");
        if(!Set.of("apply","restore").contains(operation))throw new IllegalArgumentException("未知物品实例操作");
        var lease=current(actor,body);checkExpected(actor,lease,body);
        if(lease.pending!=null&&validated==null)throw new IllegalStateException("原件代码正在检查，未并发修改；请等待回执");
        if(operation.equals("restore")&&BlueprintItemOverrides.reference(lease.stack).isEmpty())return response(actor,lease,draft,"这件物品已经继承模板；未拆叠、未修改原件","");
        if(lease.revision==Long.MAX_VALUE)throw new IllegalStateException("修订号已用尽，请重新选择目标");
        if(operation.equals("restore")&&lease.nativeItem()){
            BlueprintItemOverrides.applyStackReference(lease.stack,"");lease.revision++;
            actor.getInventory().setChanged();actor.containerMenu.broadcastChanges();
            return response(actor,lease,draft,"已移除此叠的画板配置，保留原物品及其内容","");
        }
        ItemBlueprint accepted;String reference;List<com.reality.core.variable.VariableDefinition> definitions=List.of();
        if(operation.equals("restore")){
            accepted=CreatorWorkbenchService.findItem(actor.getServer(),lease.locator.template()).orElseThrow(()->new IllegalStateException("当前模板不存在，原单件配置保留"));
            CreatorWorkbenchService.validateExternalItemDefinition(actor,accepted,List.of());reference="";
        }else{
            ready(actor);var document=body.getAsJsonObject("document");var checked=validated==null?prepare(actor,lease,body):validated;
            String board=checked.board();var prepared=checked.assets();var plan=checked.plan();var assets=checked.references();var product=checked.product();
            if(validated==null&&!PhysicalScriptPrograms.scripts(product).isEmpty())throw new IllegalArgumentException("单件代码需要异步检查，不能通过同步路径绕过验证");
            accepted=product.item();definitions=product.definitions();
            CreatorWorkbenchService.validateExternalItemInstance(actor,accepted,definitions);
            preflightSplit(actor,lease);
            var source=ItemAuthoringSourceStore.create(lease.locator.template(),document,board,accepted,assets);
            if(!prepared.assetsByHash().isEmpty()){
                var paths=RealityMod.getInstance().getPathProvider().resolveWorldPaths(actor.getServer());var committed=new PublishedAssetStore(paths.assetsDir()).commit(prepared);
                if(!committed.equals(plan))throw new IllegalStateException("单件素材计划发生变化；原物品保留");
                com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance().ensurePublished(actor.getServer(),assets.values());
            }
            sources.save(source);
            // A block placed from this private item must also have its exact editable source.
            ExternalBlockInstanceEditor.retainPublishedSources(actor,document,board,product,assets);
            // Immutable files may remain unreferenced after a failed commit; no existing stack
            // can be redirected by such a file and no unsafe reference GC is attempted.
            reference=BlueprintItemOverrides.save(actor.getServer(),accepted);
        }
        var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();
        var missing=definitions.stream().map(com.reality.core.variable.VariableDefinition::id).filter(id->!registry.contains(id)).toList();
        final var imported=definitions;final var target=accepted;final String ref=reference;
        ExternalBlockInstanceEditor.commitWithDefinitionReceipt(()->missing.stream().filter(registry::contains).map(Object::toString).toList(),
            ()->{checkExpected(actor,lease,body);return true;},()->{
                checkExpected(actor,lease,body);preflightSplit(actor,lease);
                CreatorWorkbenchService.ensureExternalBlockDefinitions(actor,imported);
                apply(actor,lease,ref,target);return true;
            });
        String warning="";
        try{BlueprintItemOverrides.syncAll();CreatorWorkbenchService.tickWorldViews();actor.getInventory().setChanged();actor.containerMenu.broadcastChanges();}
        catch(RuntimeException failure){warning="原件配置已应用，但客户端刷新失败；请重新读取或重连，勿重复提交。";RealityMod.LOGGER.error("Item instance committed; refresh failed, do not replay {}",lease.locator,failure);}
        return response(actor,lease,draft,operation.equals("restore")?"已恢复继承当前模板；保留实际数值、耐久和进度":lease.wholeStack?"已应用到选中的主手物品（"+lease.count+" 件）":"已仅应用到这一件；保留实际数值、耐久和进度",warning);
    }
    private static void preflightSplit(ServerPlayer actor,Lease lease){
        if(lease.wholeStack||lease.count<=1)return;
        if(BlueprintStacks.individual(lease.stack))throw new IllegalStateException("此叠物品含独立运行状态，请先人工分出单件，避免复制实际数值或进度");
        if(actor.getInventory().getFreeSlot()<0)throw new IllegalStateException("请留一个背包空位，应用时主手保留单件、其余放入空位；整叠尚未改动");
    }
    private static void apply(ServerPlayer actor,Lease lease,String ref,ItemBlueprint definition){
        if(lease.wholeStack){
            BlueprintItemOverrides.applyStackReference(lease.stack,ref);
            if(!lease.nativeItem())BlueprintItem.metadata(lease.stack,definition);
            lease.revision++;return;
        }
        if(lease.count>1){
            int slot=actor.getInventory().getFreeSlot();if(slot<0)throw new IllegalStateException("空位已变化，原物品保留");
            var one=lease.stack.copyWithCount(1);CustomData.update(DataComponents.CUSTOM_DATA,one,data->data.remove("reality:holder_id"));
            BlueprintItemOverrides.applyReference(one,ref,definition);
            var rest=lease.stack;rest.shrink(1);actor.getInventory().setItem(slot,rest);actor.setItemInHand(InteractionHand.MAIN_HAND,one);lease.stack=one;lease.count=1;
        }else BlueprintItemOverrides.applyReference(lease.stack,ref,definition);
        lease.revision++;
    }
    private static JsonObject response(ServerPlayer actor,Lease lease,JsonObject draft,String message,String warning){
        var result=new JsonObject();var accepted=definition(actor,lease);String hash=hash(actor,lease);
        result.addProperty("kind","item");result.add("locator",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(lease.locator));result.addProperty("revision",lease.revision);
        result.addProperty("effectiveHash",hash);result.addProperty("mode",BlueprintItemOverrides.reference(lease.stack).isEmpty()?"inherited":"override");result.addProperty("count",lease.count);
        result.addProperty("wholeStack",lease.wholeStack);
        result.addProperty("name",accepted==null&&lease.nativeItem()?lease.stack.getHoverName().getString():accepted==null?"缺失配置的物品":accepted.name());result.addProperty("message",message);
        if(lease.nativeItem()){
            result.addProperty("inheritanceLabel","原物品");
            result.addProperty("itemId",net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(lease.stack.getItem()).toString());
            if(BlueprintItemOverrides.reference(lease.stack).isEmpty()){
                result.addProperty("editable",true);result.addProperty("boardId",NativeItemBoard.board(lease.stack));
                result.add("document",nativeDocument(lease,draft));return result;
            }
        }
        var source=sources==null||accepted==null?null:sources.find(lease.locator.template(),hash).orElse(null);
        if(source==null&&accepted!=null&&draft!=null){
            try{for(var raw:draft.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards")){
                String id=raw.getAsJsonObject().get("id").getAsString();if(!UUID.nameUUIDFromBytes(("reality:external-content:"+id).getBytes(StandardCharsets.UTF_8)).equals(lease.locator.template()))continue;
                var prepared=ExternalAssetCompiler.prepare(draft,id);var assets=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));source=ItemAuthoringSourceStore.create(lease.locator.template(),draft,id,accepted,assets);break;
            }}catch(RuntimeException unrelated){/* Never reconstruct an old accepted item using a newer draft. */}
        }
        result.addProperty("editable",source!=null);
        if(source!=null){result.add("document",source.document());result.addProperty("boardId",source.board());}
        else result.addProperty("sourceNotice","缺少此原件的精确作者源，暂不可编辑；仍可恢复继承当前模板，不使用其他模板草稿猜测。");
        if(!warning.isEmpty()){result.addProperty("warning",warning);result.addProperty("message",message+"。"+warning);}
        return result;
    }
    private static JsonObject nativeDocument(Lease lease,JsonObject draft){
        var stack=lease.stack;String name=stack.getHoverName().getString();
        var props=new JsonObject();props.addProperty("appearance",net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        var root=new JsonObject();root.addProperty("id","root");root.addProperty("type","object");root.addProperty("kind","item");root.addProperty("name",name);root.add("props",props);
        var nodes=new JsonArray();nodes.add(root);
        var board=new JsonObject();board.addProperty("id",NativeItemBoard.board(stack));board.addProperty("name",name);board.addProperty("kind","item");board.add("nodes",nodes);board.add("edges",new JsonArray());board.add("values",new JsonObject());
        var boards=new JsonArray();boards.add(board);var canvas=new JsonObject();canvas.add("boards",boards);
        var studio=new JsonObject();studio.add("canvas",canvas);
        if(draft!=null&&draft.has("privateContent")&&draft.getAsJsonObject("privateContent").has("studio")){
            var world=draft.getAsJsonObject("privateContent").getAsJsonObject("studio");
            if(world.has("variables"))studio.add("variables",world.get("variables").deepCopy());
        }
        if(!studio.has("variables"))studio.add("variables",new JsonArray());
        var content=new JsonObject();content.add("studio",studio);var document=new JsonObject();document.add("privateContent",content);return document;
    }
}
