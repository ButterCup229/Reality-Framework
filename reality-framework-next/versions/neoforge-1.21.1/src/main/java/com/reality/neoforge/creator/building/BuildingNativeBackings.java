package com.reality.neoforge.creator.building;

import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;
import java.util.function.Predicate;

/** Coordinate-owned functional data. A card never owns a copy of an inventory.
 * Only newly created functional blocks are registered; existing native machines are untouched.
 * The native backing runs while applied. Its original structural state is projected to players
 * outside that card, and restored physically on withdrawal without spilling the inventory. */
final class BuildingNativeBackings extends SavedData {
    private static final Factory<BuildingNativeBackings> FACTORY=new Factory<>(BuildingNativeBackings::new,BuildingNativeBackings::load);
    private static final class Entry {
        BlockState original,block;CompoundTag data;boolean installed;
        final Set<String> owners=new HashSet<>();
        Entry(BlockState original,BlockState block){this.original=original;this.block=block;}
    }
    private final Map<BlockPos,Entry> entries=new HashMap<>();
    private final Map<Long,Set<BlockPos>> chunks=new HashMap<>();
    static BuildingNativeBackings of(ServerLevel level){return level.getDataStorage().computeIfAbsent(FACTORY,"reality_building_backings");}
    private void add(BlockPos pos,Entry entry){pos=pos.immutable();entries.put(pos,entry);chunks.computeIfAbsent(net.minecraft.world.level.ChunkPos.asLong(pos),k->new HashSet<>()).add(pos);}
    static BuildingNativeBackings load(CompoundTag tag,HolderLookup.Provider lookup){
        var result=new BuildingNativeBackings();
        for(var value:tag.getList("entries",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)value;var e=new Entry(NbtUtils.readBlockState(lookup.lookupOrThrow(Registries.BLOCK),row.getCompound("original")),NbtUtils.readBlockState(lookup.lookupOrThrow(Registries.BLOCK),row.getCompound("block")));
            e.installed=row.getBoolean("installed");if(row.contains("data"))e.data=row.getCompound("data").copy();
            for(var owner:row.getList("owners",Tag.TAG_STRING))e.owners.add(owner.getAsString());result.add(BlockPos.of(row.getLong("pos")),e);
        }
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookup){
        var rows=new ListTag();entries.forEach((pos,e)->{var row=new CompoundTag();row.putLong("pos",pos.asLong());row.put("original",NbtUtils.writeBlockState(e.original));row.put("block",NbtUtils.writeBlockState(e.block));row.putBoolean("installed",e.installed);if(e.data!=null)row.put("data",e.data.copy());var owners=new ListTag();e.owners.forEach(id->owners.add(StringTag.valueOf(id)));row.put("owners",owners);rows.add(row);});tag.put("entries",rows);return tag;
    }
    Set<BlockPos> positions(){return entries.keySet();}
    Set<BlockPos> positions(long chunk){return chunks.getOrDefault(chunk,Set.of());}
    boolean installed(BlockPos pos){var e=entries.get(pos);return e!=null&&e.installed;}
    /** A native multipart edit is committed together with its card cell. Failure restores
     * only this coordinate, without dropping an inventory or copying it into the card. */
    void multipart(ServerLevel level, String scene, BlockPos pos, BlockState host, Runnable action) {
        validate(level,Map.of(pos,host));
        var real=actual(level,pos);var old=entries.get(pos);
        var oldEntity=level.getBlockEntity(pos);
        var oldData=oldEntity==null?null:oldEntity.saveWithFullMetadata(level.registryAccess());
        Entry snapshot=null;
        if(old!=null){snapshot=new Entry(old.original,old.block);snapshot.installed=old.installed;snapshot.data=old.data==null?null:old.data.copy();snapshot.owners.addAll(old.owners);}
        try {
            update(level,scene,Map.of(pos,host),Set.of(pos),id->id.equals(scene)||old!=null&&old.installed);
            action.run();setDirty();
        } catch(RuntimeException error) {
            level.removeBlockEntity(pos);
            level.setBlock(pos,real,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
            if(oldEntity!=null){oldEntity.clearRemoved();oldEntity.loadWithComponents(oldData,level.registryAccess());level.setBlockEntity(oldEntity);}
            if(snapshot==null){entries.remove(pos);var set=chunks.get(net.minecraft.world.level.ChunkPos.asLong(pos));if(set!=null){set.remove(pos);if(set.isEmpty())chunks.remove(net.minecraft.world.level.ChunkPos.asLong(pos));}}
            else entries.put(pos.immutable(),snapshot);
            setDirty();throw error;
        }
    }
    BlockState original(BlockPos pos,BlockState actual){var e=entries.get(pos);return e!=null&&e.installed&&actual.getBlock()==e.block.getBlock()?e.original:actual;}
    private static BlockState actual(ServerLevel level,BlockPos pos){var chunk=level.getChunkSource().getChunk(pos.getX()>>4,pos.getZ()>>4,false);return chunk==null?null:chunk.getBlockState(pos);}
    /** Validate a whole batch before changing ownership or native blocks. */
    void validate(ServerLevel level,Map<BlockPos,BlockState> wanted){
        validateTypes(wanted);
        for(var pair:wanted.entrySet()){
            var real=actual(level,pair.getKey());if(real==null)throw new IllegalStateException("功能方块区块未加载："+pair.getKey().toShortString());
        }
    }
    /** Stored ownership/data conflicts can be checked even while a chunk is absent.
     * Actual installation continues to require the strict loaded-chunk validation. */
    void validateTypes(Map<BlockPos,BlockState> wanted){
        for(var pair:wanted.entrySet()){
            var e=entries.get(pair.getKey());if(e!=null&&(!e.owners.isEmpty()||e.data!=null)&&e.block.getBlock()!=pair.getValue().getBlock())throw new IllegalStateException("同坐标已有另一种共享功能方块数据，请先处理原始功能类型："+pair.getKey().toShortString());
        }
    }
    Set<BlockPos> update(ServerLevel level,String scene,Map<BlockPos,BlockState> wanted,Set<BlockPos> touched,Predicate<String> enabled){
        validate(level,wanted);
        var changed=new HashSet<BlockPos>();
        for(var pos:touched==null?entries.keySet():touched){var e=entries.get(pos);if(e!=null&&!wanted.containsKey(pos)&&e.owners.remove(scene))changed.add(pos);}
        for(var pair:wanted.entrySet()){
            var pos=pair.getKey();var real=actual(level,pos);var e=entries.get(pos);
            if(e==null){if(BuildingSceneBlocks.shared(real))continue;e=new Entry(real,pair.getValue());add(pos,e);}
            if(e.owners.isEmpty()&&e.block.getBlock()!=pair.getValue().getBlock()){
                // Keep archived inventory rather than silently discarding it for another type.
                if(e.data!=null)throw new IllegalStateException("此坐标保存着另一种功能方块的数据，请先在原始建筑中处理："+pos.toShortString());
                e.block=pair.getValue();
            }
            if(e.owners.add(scene)||e.installed!=e.owners.stream().anyMatch(enabled))changed.add(pos);
        }
        if(!changed.isEmpty())setDirty();for(var pos:changed)reconcile(level,pos,enabled);return changed;
    }
    void forget(ServerLevel level,String scene,Predicate<String> enabled){
        for(var pair:entries.entrySet())if(pair.getValue().owners.remove(scene)){setDirty();reconcile(level,pair.getKey(),enabled);}
    }
    void reconcile(ServerLevel level,BlockPos pos,Predicate<String> enabled){
        var e=entries.get(pos);if(e==null)return;var real=actual(level,pos);if(real==null)return;
        boolean wanted=e.owners.stream().anyMatch(enabled);
        if(e.installed&&real.getBlock()!=e.block.getBlock()){
            // A command or another mod changed the real world; never overwrite that edit.
            e.installed=false;e.original=real;setDirty();return;
        }
        if(wanted==e.installed)return;
        if(wanted){
            if(BuildingSceneBlocks.shared(real))return;
            e.original=real;
            if(!level.setBlock(pos,e.block,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE))throw new IllegalStateException("无法创建共享功能方块："+pos.toShortString());
            if(e.data!=null){var entity=level.getBlockEntity(pos);if(entity!=null)entity.loadWithComponents(e.data,level.registryAccess());}
            e.installed=true;
        }else{
            e.block=real;var entity=level.getBlockEntity(pos);if(entity!=null)e.data=entity.saveWithFullMetadata(level.registryAccess());
            // Remove the entity before onRemove so vanilla containers cannot drop a second copy.
            level.removeBlockEntity(pos);
            if(!level.setBlock(pos,e.original,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE)){
                if(entity!=null){entity.clearRemoved();level.setBlockEntity(entity);}throw new IllegalStateException("无法恢复原始建筑："+pos.toShortString());
            }
            e.installed=false;
        }
        setDirty();
    }
    /** Original-mode structural edits never replace or copy the live shared inventory. */
    void editOriginal(ServerLevel level,BlockPos pos,BlockState state){
        var e=entries.get(pos);if(e==null||!e.installed)throw new IllegalStateException("此位置没有建筑功能覆盖");
        if(BuildingSceneBlocks.shared(state)){
            var entity=level.getBlockEntity(pos);if(entity!=null)e.data=entity.saveWithFullMetadata(level.registryAccess());
            if(state.getBlock()!=e.block.getBlock())level.removeBlockEntity(pos);
            if(!level.setBlock(pos,state,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE)&&actual(level,pos)!=state)throw new IllegalStateException("无法修改原始功能方块");
            // The new real functional block now owns this coordinate. Old card data stays archived.
            e.installed=false;
        }
        e.original=state;setDirty();
    }
}
