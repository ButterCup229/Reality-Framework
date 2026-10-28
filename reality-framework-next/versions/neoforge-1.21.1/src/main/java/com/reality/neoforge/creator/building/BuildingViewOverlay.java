package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;
import java.util.stream.Stream;

/** Private edit delta over an immutable, shareable render snapshot. No full-map copy on first edit. */
final class BuildingViewOverlay extends AbstractMap<BlockPos,BlockState> {
    private final Map<BlockPos,BlockState> base;
    private final Map<BlockPos,BlockState> edits=new HashMap<>();
    private final Map<Long,Integer> editedSections=new HashMap<>();
    private int sizeDelta;
    BuildingViewOverlay(Map<BlockPos,BlockState> base){this.base=base;}
    Set<BlockPos> changedPositions(){return edits.keySet();}
    boolean hasEdits(net.minecraft.core.SectionPos section){return editedSections.containsKey(section.asLong());}
    private void edit(BlockPos pos,BlockState state,boolean remove){boolean had=edits.containsKey(pos);if(remove)edits.remove(pos);else edits.put(pos.immutable(),state);boolean has=edits.containsKey(pos);if(had==has)return;long key=net.minecraft.core.SectionPos.asLong(pos);int count=editedSections.getOrDefault(key,0)+(has?1:-1);if(count==0)editedSections.remove(key);else editedSections.put(key,count);}
    @Override public BlockState get(Object key){return edits.containsKey(key)?edits.get(key):base.get(key);}
    @Override public boolean containsKey(Object key){return get(key)!=null;}
    @Override public int size(){return base.size()+sizeDelta;}
    @Override public boolean isEmpty(){return size()==0;}
    @Override public BlockState put(BlockPos pos,BlockState state){Objects.requireNonNull(state);var old=get(pos);if(old==null)sizeDelta++;edit(pos,state,Objects.equals(base.get(pos),state));return old;}
    @Override public BlockState remove(Object key){var old=get(key);if(old!=null){sizeDelta--;edit((BlockPos)key,null,!base.containsKey(key));}return old;}
    @Override public Set<Entry<BlockPos,BlockState>> entrySet(){return new AbstractSet<>(){
        @Override public int size(){return BuildingViewOverlay.this.size();}
        @Override public Iterator<Entry<BlockPos,BlockState>> iterator(){return Stream.concat(base.entrySet().stream().filter(e->!edits.containsKey(e.getKey())),edits.entrySet().stream().filter(e->e.getValue()!=null).map(e->Map.entry(e.getKey(),e.getValue()))).iterator();}
    };}
}
