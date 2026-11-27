package com.reality.neoforge.creator.content;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.media.MediaPublication;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentPreparation;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.script.PhysicalScriptPrograms;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Server thread only; compile all supported configuration before any inventory mutation. */
public final class ExternalContentDelivery {
    private record Prepared(AssetBundle assets,PublishedAssetStore.Published assetPlan,
            Map<AssetBundle.Reference,VisualAssetReference> references,
            ExternalContentCompiler.Product product,ResourceLocation appearance){}
    public static JsonObject give(ServerPlayer player,JsonObject state,String boardId){
        return apply(player,state,boardId,true);
    }
    public static JsonObject publish(ServerPlayer player,JsonObject state,String boardId){
        return apply(player,state,boardId,false);
    }
    /** Generation uses the applied snapshot, never silently applies a newer editor draft. */
    // 生成读取已应用快照，不能顺便提交网页未应用的改动；先确认能接收，再创建实际背包结果。
    public static JsonObject giveApplied(ServerPlayer player,String boardId){
        if(!player.hasPermissions(2)||!CreatorWorkbenchService.contentApplied(boardId))throw new IllegalStateException("请先应用到游戏，再生成实物");
        var item=CreatorWorkbenchService.storedItem(boardId).orElse(null);var entity=CreatorWorkbenchService.storedEntity(boardId).orElse(null);
        if(item==null&&entity==null)throw new IllegalStateException("已应用内容不存在");
        var product=item!=null?new ExternalContentCompiler.Product(item.id(),item.name(),"item",item.appearance(),item):new ExternalContentCompiler.Product(entity.id(),entity.name(),"entity",entity.baseType(),null,java.util.List.of(),entity);
        var stack=createPhysical(player,product,ResourceLocation.parse(product.appearance()));
        if(!canReceive(player,stack)||!BlueprintStacks.giveOne(player,stack))throw new IllegalStateException("背包已满，未生成或丢弃物品");
        selectGiven(player,stack);
        player.getInventory().setChanged();player.containerMenu.broadcastChanges();
        var result=new JsonObject();result.addProperty("id",product.id().toString());result.addProperty("kind",product.kind());result.addProperty("message","已按游戏中的应用版本生成 1 件「"+product.name()+"」；没有应用草稿改动");return result;
    }
    private static JsonObject apply(ServerPlayer player,JsonObject state,String boardId,boolean give){
        var prepared=prepare(player,state,boardId);
        if(!PhysicalScriptPrograms.scripts(prepared.product()).isEmpty())throw new IllegalStateException("含代码的内容必须经异步语法与会话检查，未保存或生成");
        return commit(player,state,boardId,give,prepared);
    }
    /** No assets, definitions, author sources or physical stacks are written until validation completes. */
    public static CompletableFuture<JsonObject> publishAsync(ServerPlayer player,JsonObject state,String boardId,boolean give,BooleanSupplier draftCurrent){
        try{
            if(!draftCurrent.getAsBoolean())throw new IllegalStateException("草稿已变化，未发布内容");
            var authored=state.deepCopy();var prepared=prepare(player,authored,boardId);
            var scripts=PhysicalScriptPrograms.scripts(prepared.product());
            if(scripts.isEmpty())return CompletableFuture.completedFuture(commit(player,authored,boardId,give,prepared));
            var server=player.getServer();var catalogCurrent=CreatorWorkbenchService.publicationCurrent(server);
            ExternalJavaScriptRuntime.validateNativeStatuses(PhysicalScriptPrograms.programs(prepared.product()));
            var completion=new CompletableFuture<JsonObject>();
            ExternalJavaScriptRuntime.validate(scripts).whenComplete((ignored,failure)->{
                if(failure!=null){completion.completeExceptionally(failure);return;}
                try{server.execute(()->{
                    try{
                        if(server.getPlayerList().getPlayer(player.getUUID())!=player||!player.hasPermissions(2)||!catalogCurrent.getAsBoolean()||!draftCurrent.getAsBoolean())throw new IllegalStateException("代码检查期间草稿、权限、登录会话或内容库已变化；旧内容保留，请重试");
                        completion.complete(commit(player,authored,boardId,give,prepared));
                    }catch(Exception error){completion.completeExceptionally(error);}
                });}catch(Exception error){completion.completeExceptionally(error);}
            });
            return completion;
        }catch(Exception error){return CompletableFuture.failedFuture(error);}
    }
    private static Prepared prepare(ServerPlayer player,JsonObject state,String boardId){
        if(!player.hasPermissions(2))throw new IllegalStateException("需要创作权限");
        var content=ExternalContentPreparation.prepare(state,boardId);
        var prepared=content.assets();
        var assetPlan=content.assetPlan();
        var assetReferences=content.references();
        var product=content.product();
        var key=ResourceLocation.tryParse(product.appearance());
        if(key==null)throw new IllegalArgumentException("资源 ID 无效："+product.appearance());
        if(product.kind().equals("item")){
            if(!BuiltInRegistries.ITEM.containsKey(key)||BuiltInRegistries.ITEM.get(key)==Items.AIR)throw new IllegalArgumentException("游戏不存在此物品外观："+key);
        }else if(product.kind().equals("entity")){
            if(!BuiltInRegistries.ENTITY_TYPE.containsKey(key))throw new IllegalArgumentException("游戏不存在此生物："+key);
        }else{
            // Do not hand out a vanilla block and silently discard the custom identity on placement.
            throw new IllegalArgumentException("方块的放置身份与后续阶段发布尚未接通，未用原版方块冒充此内容");
        }
        if(product.item()!=null)CreatorWorkbenchService.validateExternalItem(player,product.item(),product.definitions());
        if(product.entity()!=null)CreatorWorkbenchService.validateExternalEntity(player,product.entity(),product.definitions());
        return new Prepared(prepared,assetPlan,assetReferences,product,key);
    }
    // 异步准备并不延长权限有效期，提交仍在服务端线程复核；仅发布模板不需要也不应创建实物。
    private static JsonObject commit(ServerPlayer player,JsonObject state,String boardId,boolean give,Prepared plan){
        if(!player.hasPermissions(2))throw new IllegalStateException("创作权限已撤销，未保存或生成");
        var prepared=plan.assets();var assetPlan=plan.assetPlan();var assetReferences=plan.references();var product=plan.product();var key=plan.appearance();
        // Publishing a template never constructs a physical instance or needs inventory space.
        ItemStack stack=give?createPhysical(player,product,key):ItemStack.EMPTY;
        if(give&&!canReceive(player,stack))throw new IllegalStateException("背包已满；未覆盖物品，也未把物品丢到地上；可改用仅发布更新模板");
        if(product.item()!=null)CreatorWorkbenchService.validateExternalItem(player,product.item(),product.definitions());
        if(product.entity()!=null)CreatorWorkbenchService.validateExternalEntity(player,product.entity(),product.definitions());
        if(!prepared.assetsByHash().isEmpty()){
            var paths=com.reality.neoforge.RealityMod.getInstance().getPathProvider().resolveWorldPaths(player.getServer());
            try{
                var published=new com.reality.common.creator.assets.PublishedAssetStore(paths.assetsDir()).commit(prepared);
                if(!published.equals(assetPlan))throw new IllegalStateException("素材发布计划已变化，未发布内容或生成物品");
                // Immutable assets precede the definition: a failed definition save can leave an
                // unreferenced bundle, never a definition pointing at half-published files.
                com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance()
                        .ensurePublished(player.getServer(),assetReferences.values());
            }catch(java.io.IOException error){throw new IllegalStateException("素材保存或分发失败；未发布内容或生成物品："+error.getMessage(),error);}
        }
        try{MediaPublication.publish(player,PhysicalScriptPrograms.programs(product));}catch(java.io.IOException error){throw new IllegalStateException("媒体未发布："+error.getMessage(),error);}
        ExternalBlockInstanceEditor.retainPublishedSources(player,state,boardId,product,assetReferences);
        ExternalEntityInstanceEditor.retainPublishedSources(player,state,boardId,product,assetReferences);
        ExternalItemInstanceEditor.retainPublishedSources(player,state,boardId,product,assetReferences);
        if(product.item()!=null)CreatorWorkbenchService.publishExternalItem(player,product.item(),product.definitions());
        if(product.entity()!=null)CreatorWorkbenchService.publishExternalEntity(player,product.entity(),product.definitions());
        var result=new JsonObject();result.addProperty("id",product.id().toString());result.addProperty("kind",product.kind());
        if(!give){
            result.addProperty("message","已发布模板：「"+product.name()+"」；同一模板的现有对象使用更新后的定义，保留各自数值和库存；未生成物品");
            return result;
        }
        if(!BlueprintStacks.giveOne(player,stack))throw new IllegalStateException("背包空间发生变化，请重试");
        selectGiven(player,stack);
        player.getInventory().setChanged();player.containerMenu.broadcastChanges();
        result.addProperty("message","已生成到手上：1 个「"+product.name()+"」"+(product.kind().equals("entity")?"刷怪蛋":"")+"；原手持物品已保留");
        return result;
    }
    private static void selectGiven(ServerPlayer player,ItemStack stack){
        // Put it in hand without losing the previous held stack. A backpack stack is swapped,
        // not overwritten; a hotbar stack only changes the selected slot.
        for(int slot=0;slot<player.getInventory().items.size();slot++)if(ItemStack.isSameItemSameComponents(player.getInventory().getItem(slot),stack)){
            if(slot<9)player.getInventory().selected=slot;
            else{var inventory=player.getInventory();var previous=inventory.getItem(inventory.selected);inventory.setItem(inventory.selected,inventory.getItem(slot));inventory.setItem(slot,previous);}
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(player.getInventory().selected));break;
        }
    }
    private static ItemStack createPhysical(ServerPlayer player,ExternalContentCompiler.Product product,ResourceLocation key){
        if(product.kind().equals("item"))return BlueprintItem.create(product.item());
        EntityType<?> type=BuiltInRegistries.ENTITY_TYPE.get(key);
        SpawnEggItem egg=SpawnEggItem.byId(type);
        if(egg==null)throw new IllegalArgumentException("此生物没有可用刷怪蛋，未给予替代物品："+key);
        var stack=new ItemStack(egg);
        var blueprint=product.entity();var context=new BlueprintContext(ItemStack.EMPTY,player.level(),player);
        var selected=blueprint.canvas().resolve(blueprint.name(),"",new com.reality.core.creator.graph.StudioDataInput.Context(){
            public boolean available(com.reality.core.variable.VariableDomain d){return d==com.reality.core.variable.VariableDomain.ENTITY||context.available(d);}
            public java.util.OptionalDouble variable(com.reality.core.variable.VariableDomain d,com.reality.core.id.VariableId id){var v=blueprint.initialValues().get(id.toString());return d==com.reality.core.variable.VariableDomain.ENTITY?(v==null?java.util.OptionalDouble.empty():java.util.OptionalDouble.of(v)):context.variable(d,id);}
            public java.util.OptionalDouble builtin(com.reality.core.variable.VariableDomain d,String key){return context.builtin(d,key);}
            public boolean available(com.reality.core.creator.graph.StudioDataInput.Subject s){return s.domain()==com.reality.core.variable.VariableDomain.ENTITY||context.available(s);}
            public java.util.OptionalDouble variable(com.reality.core.creator.graph.StudioDataInput.Subject s,com.reality.core.id.VariableId id){return s.domain()==com.reality.core.variable.VariableDomain.ENTITY?variable(s.domain(),id):context.variable(s,id);}
        });
        var entity=new CompoundTag();entity.putString("id",key.toString());
        entity.putString("CustomName",Component.Serializer.toJson(Component.literal(selected.name()),player.registryAccess()));
        var tags=new ListTag();tags.add(StringTag.valueOf("reality:external/"+product.id()));entity.put("Tags",tags);
        var persistent=new CompoundTag();persistent.putUUID("reality:entity_blueprint",product.id());entity.put("NeoForgeData",persistent);
        stack.set(DataComponents.ENTITY_DATA,CustomData.of(entity));
        stack.set(DataComponents.ITEM_NAME,Component.literal(selected.name()+" · 刷怪蛋"));
        if(!selected.description().isBlank())stack.set(DataComponents.LORE,new net.minecraft.world.item.component.ItemLore(selected.description().lines().map(Component::literal).map(c->(Component)c).toList()));
        CustomData.update(DataComponents.CUSTOM_DATA,stack,t->t.putUUID("reality:external_content",product.id()));
        return stack;
    }
    private static boolean canReceive(ServerPlayer player,ItemStack stack){
        if(player.getInventory().getFreeSlot()>=0)return true;
        return player.getInventory().items.stream().anyMatch(s->ItemStack.isSameItemSameComponents(s,stack)&&s.getCount()<s.getMaxStackSize());
    }
}
