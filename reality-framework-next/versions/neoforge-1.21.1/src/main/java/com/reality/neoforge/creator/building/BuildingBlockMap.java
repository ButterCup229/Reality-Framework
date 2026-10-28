package com.reality.neoforge.creator.building;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** Packed native coordinates avoid BlockPos hash collisions in large three-dimensional regions. */
final class BuildingBlockMap extends AbstractMap<BlockPos,BlockState> {
    private final Long2ObjectOpenHashMap<BlockState> cells=new Long2ObjectOpenHashMap<>();
    @Override public int size(){return cells.size();}
    @Override public boolean containsKey(Object key){return key instanceof BlockPos pos&&cells.containsKey(pos.asLong());}
    @Override public BlockState get(Object key){return key instanceof BlockPos pos?cells.get(pos.asLong()):null;}
    @Override public BlockState put(BlockPos pos,BlockState state){return cells.put(pos.asLong(),Objects.requireNonNull(state));}
    @Override public BlockState remove(Object key){return key instanceof BlockPos pos?cells.remove(pos.asLong()):null;}
    @Override public void clear(){cells.clear();}
    @Override public Set<Entry<BlockPos,BlockState>> entrySet(){return new AbstractSet<>(){
        @Override public int size(){return cells.size();}
        @Override public Iterator<Entry<BlockPos,BlockState>> iterator(){var iterator=cells.long2ObjectEntrySet().fastIterator();return new Iterator<>(){
            @Override public boolean hasNext(){return iterator.hasNext();}
            @Override public Entry<BlockPos,BlockState> next(){var entry=iterator.next();return Map.entry(BlockPos.of(entry.getLongKey()),entry.getValue());}
            @Override public void remove(){iterator.remove();}
        };}
    };}
}

/** Shared chunk membership retains eight bytes per coordinate, not a BlockPos object. */
final class BuildingPositionList extends AbstractList<BlockPos> implements RandomAccess {
    private final LongArrayList positions=new LongArrayList();
    @Override public int size(){return positions.size();}
    @Override public BlockPos get(int index){return BlockPos.of(positions.getLong(index));}
    @Override public boolean add(BlockPos pos){positions.add(pos.asLong());modCount++;return true;}
}
