package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.client.state.ClientItemBlueprintCache;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** A stack owns only an immutable content reference. Copying a stack cannot create a
 * mutable alias to somebody else's configuration. No read here assigns a holder identity. */
public final class BlueprintItemOverrides {
    public static final String REFERENCE="reality:item_configuration";
    private static final String EDITOR_IDENTITY="reality:item_configuration_identity";
    private static MinecraftServer server;
    private static ItemDefinitionSnapshotStore store;
    private static Set<VisualAssetReference> assets=Set.of();
    private static Set<String> worldKeys=Set.of();
    private static boolean budgetViews;
    public static boolean hasBudgetViews(MinecraftServer current){return server==current&&budgetViews;}
    private static final Map<ServerPlayer,Set<String>> sent=new WeakHashMap<>();
    private BlueprintItemOverrides(){}
    public static void start(MinecraftServer current,Path data)throws IOException{
        stop();var loaded=new ItemDefinitionSnapshotStore(data);server=current;store=loaded;refreshIndexes();
    }
    public static void stop(){server=null;store=null;assets=Set.of();worldKeys=Set.of();budgetViews=false;sent.clear();}
    /** Wrong-typed or invalid references remain nonempty and fail closed, never inherit. */
    public static String reference(ItemStack stack){
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        return !tag.contains(REFERENCE)?"":tag.contains(REFERENCE,net.minecraft.nbt.Tag.TAG_STRING)?tag.getString(REFERENCE).isEmpty()?"invalid":tag.getString(REFERENCE):"invalid";
    }
    public static Optional<ItemBlueprint> resolve(ItemStack stack,Level level){
        return BlueprintItem.id(stack).flatMap(id->{
            String ref=reference(stack);
            if(level==null||level.isClientSide())return ref.isEmpty()?ClientItemBlueprintCache.find(id):ClientItemBlueprintCache.snapshot(ref).filter(d->d.id().equals(id));
            return find(level.getServer(),id,ref);
        });
    }
    public static Optional<ItemBlueprint> find(MinecraftServer current,UUID template,String ref){
        if(!CreatorWorkbenchService.contentActive(current,template))return Optional.empty();
        if(ref==null||ref.isEmpty())return CreatorWorkbenchService.findItem(current,template);
        if(!ItemDefinitionSnapshotStore.validHash(ref))return Optional.empty();
        return server==current&&store!=null?store.find(ref).filter(d->d.id().equals(template)):Optional.empty();
    }
    public static Map<String,ItemBlueprint> snapshots(){return store==null?Map.of():store.entries();}
    public static Set<VisualAssetReference> visualAssets(){return assets;}
    public static Set<String> worldReferences(){return worldKeys;}
    public static Set<VisualAssetReference> references(ItemBlueprint item){
        var result=new HashSet<VisualAssetReference>(item.eventVisualAssets());var flows=new ArrayList<CanvasItemProgram>();
        if(item.canvas()!=null)flows.add(item.canvas());if(item.ground()!=null)flows.add(item.ground());
        item.placements().values().forEach(b->flows.add(b.canvas()));
        flows.forEach(flow->flow.nodes().forEach(node->{if(node.visualAsset()!=null)result.add(node.visualAsset());}));
        return Set.copyOf(result);
    }
    public static Set<String> worldReferences(ItemBlueprint item){
        var result=new HashSet<String>();for(var ref:item.visualReferences())if(ref.kind()==StudioDataInput.Kind.VARIABLE&&ref.source()==VariableDomain.WORLD)result.add(ref.key());return Set.copyOf(result);
    }
    private static void refreshIndexes(){
        var nextAssets=new HashSet<VisualAssetReference>();var nextKeys=new HashSet<String>();
        budgetViews=store.all().stream().anyMatch(i->CanvasBudgetView.needed(i.canvas())||CanvasBudgetView.needed(i.ground()));
        for(var item:store.all()){nextAssets.addAll(references(item));nextKeys.addAll(worldReferences(item));}
        assets=Set.copyOf(nextAssets);worldKeys=Set.copyOf(nextKeys);
    }
    public static void validateSave(MinecraftServer current,ItemBlueprint definition)throws IOException{
        if(current!=server||store==null)throw new IllegalStateException("单件物品配置库未就绪，原物品保留");store.validateSave(definition);
    }
    public static String save(MinecraftServer current,ItemBlueprint definition)throws IOException{
        validateSave(current,definition);String ref=store.save(definition);refreshIndexes();return ref;
    }
    /** At most 4 MiB / 512 immutable records per connection; afterwards only unknown deltas.
     * No inventory NBT carries graphs, no per-tick broadcasts and no repeat on template edits. */
    public static void sync(ServerPlayer player){
        if(server!=player.getServer()||store==null)return;
        var known=sent.computeIfAbsent(player,p->new HashSet<>());
        var pending=store.entries().entrySet().stream().filter(e->!known.contains(e.getKey())).toList();
        for(int i=0;i<pending.size();i++){
            var row=pending.get(i);PacketDistributor.sendToPlayer(player,new ItemDefinitionSnapshotPayload(row.getKey(),row.getValue(),i==pending.size()-1));known.add(row.getKey());
        }
    }
    public static void syncAll(){if(server!=null)for(var player:server.getPlayerList().getPlayers())sync(player);}
    /** An F8 edit belongs to this stack, including its full count. Native
     * components such as a backpack's inventory or a watch's pose stay intact. */
    public static void applyStackReference(ItemStack stack,String ref) {
        CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{
            if(ref.isEmpty())data.remove(REFERENCE);else data.putString(REFERENCE,ref);
        });
    }
    /** Called only after all validation and durable immutable saves. Existing values, damage,
     * timers and holder UUID stay attached to the same live stack object. */
    public static void applyReference(ItemStack stack,String ref,ItemBlueprint accepted){
        if(stack.getCount()!=1||BlueprintItem.id(stack).filter(accepted.id()::equals).isEmpty())throw new IllegalArgumentException("只能应用到原模板的单件物品");
        if(!ref.isEmpty()){
            if(!BlueprintStacks.individual(stack))CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->tag.putBoolean(EDITOR_IDENTITY,true));
            BlueprintStacks.makeIndividual(stack);
        }
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{if(ref.isEmpty())tag.remove(REFERENCE);else tag.putString(REFERENCE,ref);});
        BlueprintItem.metadata(stack,accepted);
        // Release only editor-created identity when absolutely no real state depends on it.
        // Restoring inheritance must not erase variables, durability, timers or a queued wait.
        if(ref.isEmpty())restoredStackableData(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe(),accepted.requiresIndividual(),stack.has(DataComponents.MAX_DAMAGE),BlueprintDeferredRuntime.retainsIdentity(stack))
                .ifPresent(tag->{stack.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));stack.set(DataComponents.MAX_STACK_SIZE,64);});
    }
    static Optional<net.minecraft.nbt.CompoundTag> restoredStackableData(net.minecraft.nbt.CompoundTag current,boolean required,boolean damage,boolean waiting){
        if(required||damage||waiting||!current.getBoolean(EDITOR_IDENTITY)||current.contains(REFERENCE))return Optional.empty();
        var clean=current.copy();clean.remove(EDITOR_IDENTITY);clean.remove("reality:individual");clean.remove("reality:holder_id");
        if(clean.contains("reality:variables",net.minecraft.nbt.Tag.TAG_COMPOUND)&&clean.getCompound("reality:variables").isEmpty())clean.remove("reality:variables");
        return clean.getAllKeys().equals(Set.of(BlueprintItem.BLUEPRINT_KEY))?Optional.of(clean):Optional.empty();
    }
}
