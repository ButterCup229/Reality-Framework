package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/** Immutable section-indexed composition. Cold switches never flatten entire buildings.
 * Only a section actually read by collision/network/gameplay is expanded, once per snapshot. */
final class BuildingProjectionMap extends AbstractMap<BlockPos,BlockState> {
    record Layer(BuildingScene.ProjectionSlice source,boolean legacy){}
    private static final class Slice {
        final List<Layer> layers;Map<BlockPos,BlockState> blocks;Set<BlockPos> legacy;
        Slice(List<Layer> layers){this.layers=List.copyOf(layers);}
    }
    private final Map<SectionPos,Slice> slices=new HashMap<>();
    private final Function<String,BlockState> parse;
    private final Predicate<BlockState> protectedBlock;
    private int resolved;
    private long lastSection=Long.MIN_VALUE;private Slice lastSlice;
    BuildingProjectionMap(List<Map<String,BuildingScene.ProjectionSlice>> sources,List<Boolean> legacy,Function<String,BlockState> parse,Predicate<BlockState> protectedBlock){
        this.parse=parse;this.protectedBlock=protectedBlock;var grouped=new HashMap<SectionPos,List<Layer>>();
        for(int i=0;i<sources.size();i++)for(var e:sources.get(i).entrySet()){var p=BuildingScene.Pos.parse(e.getKey());grouped.computeIfAbsent(SectionPos.of(p.x(),p.y(),p.z()),k->new ArrayList<>()).add(new Layer(e.getValue(),legacy.get(i)));}
        grouped.forEach((key,layers)->slices.put(key,new Slice(layers)));
    }
    int resolvedSections(){return resolved;}
    /** Expose immutable descriptors without expanding any cells. Legacy filtering stays server-side. */
    List<BuildingScene.ProjectionSlice> cacheLayers(SectionPos section){var slice=slices.get(section);if(slice==null||slice.layers.stream().anyMatch(Layer::legacy))return List.of();return slice.layers.stream().map(Layer::source).toList();}
    long estimatedCells(){return (long)slices.size()*4096;}
    private Slice resolve(SectionPos key){
        var slice=slices.get(key);if(slice==null||slice.blocks!=null)return slice;
        var cells=new BuildingBlockMap();var legacy=new BuildingPendingSet();
        for(var layer:slice.layers)layer.source.visit((p,c)->{var pos=new BlockPos(p.x(),p.y(),p.z());if(cells.containsKey(pos))return;var state=parse.apply(c.block());if(!layer.legacy||!protectedBlock.test(state)){cells.put(pos,state);if(layer.legacy)legacy.add(pos);}});
        slice.blocks=cells;slice.legacy=legacy;resolved++;return slice;
    }
    private Slice at(BlockPos pos){long key=SectionPos.asLong(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4);if(key!=lastSection){lastSlice=resolve(SectionPos.of(pos));lastSection=key;}return lastSlice;}
    /** Unchanged descriptors reuse already-expanded slices; comparisons never visit cell data. */
    BuildingPendingSet difference(BuildingProjectionMap before){
        var changes=new BuildingPendingSet();
        for(var e:slices.entrySet()){var old=before==null?null:before.slices.get(e.getKey());if(old!=null&&e.getValue().layers.equals(old.layers)){if(old.blocks!=null){e.getValue().blocks=old.blocks;e.getValue().legacy=old.legacy;}}else if(!sparseDifference(e.getValue(),old,changes)){mask(e.getKey(),e.getValue(),changes);if(old!=null)mask(e.getKey(),old,changes);}}
        if(before!=null)for(var e:before.slices.entrySet())if(!slices.containsKey(e.getKey()))mask(e.getKey(),e.getValue(),changes);
        return changes;
    }
    private static boolean sparseDifference(Slice next,Slice old,BuildingPendingSet changes){
        if(old==null||next.layers.size()!=old.layers.size())return false;var points=new HashSet<BuildingScene.Pos>();
        for(int i=0;i<next.layers.size();i++){var a=next.layers.get(i);var b=old.layers.get(i);if(a.equals(b))continue;if(a.legacy!=b.legacy)return false;var delta=a.source.sparseChanges(b.source);if(delta==null)return false;points.addAll(delta);}
        for(var p:points)changes.add(new BlockPos(p.x(),p.y(),p.z()));return true;
    }
    private static void mask(SectionPos key,Slice slice,BuildingPendingSet mask){
        if(slice.layers.stream().anyMatch(l->l.source.original().size()==4096)){mask.addSection(key);return;}
        for(var layer:slice.layers)for(var coord:layer.source.original().keySet()){var p=BuildingScene.Pos.parse(coord);mask.add(new BlockPos(p.x(),p.y(),p.z()));}
    }
    Map<Long,BuildingPendingSet> chunks(){var chunks=new HashMap<Long,BuildingPendingSet>();for(var e:slices.entrySet()){var s=e.getKey();mask(s,e.getValue(),chunks.computeIfAbsent(ChunkPos.asLong(s.x(),s.z()),k->new BuildingPendingSet()));}return chunks;}
    @Override public boolean isEmpty(){return size()==0;}
    @Override public BlockState get(Object key){if(!(key instanceof BlockPos pos))return null;var s=at(pos);return s==null?null:s.blocks.get(pos);}
    @Override public boolean containsKey(Object key){return get(key)!=null;}
    @Override public int size(){int count=0;for(var key:slices.keySet())count+=resolve(key).blocks.size();return count;}
    @Override public Set<Entry<BlockPos,BlockState>> entrySet(){return new AbstractSet<>(){
        @Override public int size(){return BuildingProjectionMap.this.size();}
        @Override public Iterator<Entry<BlockPos,BlockState>> iterator(){return slices.keySet().stream().flatMap(s->resolve(s).blocks.entrySet().stream()).iterator();}
    };}
    Set<BlockPos> legacy(){return new AbstractSet<>(){
        @Override public boolean contains(Object key){if(!(key instanceof BlockPos pos))return false;var s=at(pos);return s!=null&&s.legacy.contains(pos);}
        @Override public int size(){int count=0;for(var key:slices.keySet())count+=resolve(key).legacy.size();return count;}
        @Override public Iterator<BlockPos> iterator(){return slices.keySet().stream().flatMap(s->resolve(s).legacy.stream()).iterator();}
    };}
}
