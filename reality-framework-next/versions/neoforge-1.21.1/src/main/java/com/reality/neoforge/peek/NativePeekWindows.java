package com.reality.neoforge.peek;

import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Per-dimension optical bindings for actually placed native blocks. The original block
 * and its block entity stay in charge of rendering, drops, menus and inventory. */
public final class NativePeekWindows extends SavedData {
    private record Window(ResourceLocation item, String configuration, CompoundTag values) {}
    private static final Factory<NativePeekWindows> FACTORY=new Factory<>(NativePeekWindows::new,NativePeekWindows::load);
    private static final Map<ServerLevel,NativePeekWindows> loaded=new WeakHashMap<>();
    private final Map<Long,Window> windows=new HashMap<>();
    private static NativePeekWindows of(ServerLevel level){
        return loaded.computeIfAbsent(level,l->l.getDataStorage().computeIfAbsent(FACTORY,"reality_peek_windows"));
    }
    public static void placed(ServerPlayer player,BlockPos pos,BlockState state,ItemStack stack){
        if(!(stack.getItem() instanceof BlockItem item)||item.getBlock()!=state.getBlock())return;
        String ref=BlueprintItemOverrides.reference(stack);
        if(ref.isEmpty())return;
        var definition=BlueprintItem.definition(stack,player.level()).orElse(null);
        if(definition==null||definition.canvas()==null||definition.canvas().nodes().stream().noneMatch(n->n.capabilities().peek()!=null))return;
        var values=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound("reality:variables").copy();
        var data=of(player.serverLevel());data.windows.put(pos.asLong(),new Window(BuiltInRegistries.ITEM.getKey(item),ref,values));data.setDirty();
    }
    public static void changed(ServerLevel level,BlockPos pos,BlockState before,BlockState after){
        if(before.getBlock()==after.getBlock()||!level.getServer().isSameThread())return;
        var data=of(level);if(!data.windows.isEmpty()&&data.windows.remove(pos.asLong())!=null)data.setDirty();
    }
    static PeekProjectionService.Source source(ServerPlayer player,BlockPos pos){
        var level=player.serverLevel();var window=of(level).windows.get(pos.asLong());if(window==null)return null;
        var item=BuiltInRegistries.ITEM.getOptional(window.item).orElse(null);
        if(!(item instanceof BlockItem block)||!level.getBlockState(pos).is(block.getBlock()))return null;
        var stack=new ItemStack(item);BlueprintItemOverrides.applyStackReference(stack,window.configuration);
        if(!window.values.isEmpty())CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->tag.put("reality:variables",window.values.copy()));
        var def=BlueprintItem.definition(stack,level).orElse(null);if(def==null)return null;
        var selected=def.resolve(new BlueprintContext(stack,level,player,def.references()));
        var peek=selected.capabilities().peek();
        return peek==null?null:new PeekProjectionService.Source(peek,pos.asLong()+":"+window.configuration+":"+selected.stateId());
    }
    private static NativePeekWindows load(CompoundTag tag,HolderLookup.Provider registry){
        var data=new NativePeekWindows();
        for(var raw:tag.getList("windows",Tag.TAG_COMPOUND)){var row=(CompoundTag)raw;
            var item=ResourceLocation.tryParse(row.getString("item"));var ref=row.getString("configuration");
            if(item!=null&&com.reality.common.creator.content.ItemDefinitionSnapshotStore.validHash(ref))
                data.windows.put(row.getLong("pos"),new Window(item,ref,row.getCompound("values")));
        }return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registry){
        var list=new ListTag();
        windows.forEach((pos,w)->{var row=new CompoundTag();row.putLong("pos",pos);row.putString("item",w.item.toString());row.putString("configuration",w.configuration);row.put("values",w.values.copy());list.add(row);});
        tag.put("windows",list);return tag;
    }
}
