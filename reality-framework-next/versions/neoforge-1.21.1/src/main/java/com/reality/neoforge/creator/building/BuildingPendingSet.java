package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

/** 16^3 bit masks instead of one hash node per pending block per viewer.
 * Immutable masks may be shared by all viewers; writes copy only the touched slice. */
public final class BuildingPendingSet extends AbstractSet<BlockPos> {
    private static final class Slice {BitSet bits;boolean owned;Slice(BitSet bits,boolean owned){this.bits=bits;this.owned=owned;}void own(){if(!owned){bits=(BitSet)bits.clone();owned=true;}}}
    private final Map<SectionPos,Slice> slices=new LinkedHashMap<>();
    private final Map<Long,Set<SectionPos>> chunks=new HashMap<>();
    private int size;
    @Override public int size(){return size;}
    public SectionPos firstSection(){return slices.isEmpty()?null:slices.keySet().iterator().next();}
    public BitSet sectionMask(SectionPos section){var slice=slices.get(section);return slice==null?new BitSet():(BitSet)slice.bits.clone();}
    public int sectionSize(SectionPos section){var slice=slices.get(section);return slice==null?0:slice.bits.cardinality();}
    public void removeSection(SectionPos section){var slice=slices.get(section);if(slice!=null){size-=slice.bits.cardinality();removeSlice(section,slice);}}
    /** O(1) queue consumption, without copying the entire section index every tick/frame. */
    public BlockPos pollFirst(){
        var it=slices.entrySet().iterator();if(!it.hasNext())return null;
        var entry=it.next();var slice=entry.getValue();int bit=slice.bits.nextSetBit(0);
        slice.own();slice.bits.clear(bit);size--;if(slice.bits.isEmpty())removeSlice(entry.getKey(),slice);
        return entry.getKey().relativeToBlockPos((short)bit);
    }
    /** Correct a tool's optimistic section without allocating 4096 BlockPos objects. */
    public void addSection(SectionPos section){var slice=slices.computeIfAbsent(section,k->{index(k);return new Slice(new BitSet(4096),true);});slice.own();int before=slice.bits.cardinality();slice.bits.set(0,4096);size+=4096-before;}
    @Override public void clear(){slices.clear();chunks.clear();size=0;}
    private void index(SectionPos section){chunks.computeIfAbsent(ChunkPos.asLong(section.x(),section.z()),k->new HashSet<>()).add(section);}
    private void removeSlice(SectionPos section,Slice slice){
        if(!slices.remove(section,slice))return;
        long key=ChunkPos.asLong(section.x(),section.z());var members=chunks.get(key);
        if(members!=null){members.remove(section);if(members.isEmpty())chunks.remove(key);}
    }
    /** Direct lookup of the departing column: neither unrelated slices nor block coordinates are scanned. */
    public void removeChunk(int x,int z){
        var members=chunks.remove(ChunkPos.asLong(x,z));if(members==null)return;
        for(var section:members){var removed=slices.remove(section);if(removed!=null)size-=removed.bits.cardinality();}
    }
    @Override public boolean contains(Object key){if(!(key instanceof BlockPos pos))return false;var slice=slices.get(SectionPos.of(pos));return slice!=null&&slice.bits.get(SectionPos.sectionRelativePos(pos)&4095);}
    @Override public boolean add(BlockPos pos){var section=SectionPos.of(pos);var slice=slices.computeIfAbsent(section,k->{index(k);return new Slice(new BitSet(4096),true);});int index=SectionPos.sectionRelativePos(pos)&4095;if(slice.bits.get(index))return false;slice.own();slice.bits.set(index);size++;return true;}
    @Override public boolean remove(Object key){if(!(key instanceof BlockPos pos))return false;var section=SectionPos.of(pos);var slice=slices.get(section);int index=SectionPos.sectionRelativePos(pos)&4095;if(slice==null||!slice.bits.get(index))return false;slice.own();slice.bits.clear(index);size--;if(slice.bits.isEmpty())removeSlice(section,slice);return true;}
    @Override public boolean addAll(Collection<? extends BlockPos> values){
        if(!(values instanceof BuildingPendingSet other))return super.addAll(values);
        int before=size;
        for(var entry:other.slices.entrySet()){
            var ours=slices.get(entry.getKey());var theirs=entry.getValue();
            if(ours==null){theirs.owned=false;slices.put(entry.getKey(),new Slice(theirs.bits,false));index(entry.getKey());size+=theirs.bits.cardinality();}
            else if(ours.bits!=theirs.bits){ours.own();int count=ours.bits.cardinality();ours.bits.or(theirs.bits);size+=ours.bits.cardinality()-count;}
        }return before!=size;
    }
    /** Queue only columns currently sent to this viewer; entry events supply future columns. */
    public void addChunks(BuildingPendingSet other,Set<Long> watched){
        for(var chunk:watched)for(var section:other.chunks.getOrDefault(chunk,Set.of())){
            var theirs=other.slices.get(section);var ours=slices.get(section);
            if(ours==null){theirs.owned=false;slices.put(section,new Slice(theirs.bits,false));index(section);size+=theirs.bits.cardinality();}
            else if(ours.bits!=theirs.bits){ours.own();int before=ours.bits.cardinality();ours.bits.or(theirs.bits);size+=ours.bits.cardinality()-before;}
        }
    }
    /** Sort sections only, at most once per transition; never sort every coordinate. */
    void prioritize(BlockPos origin){if(slices.size()<2)return;var rows=new ArrayList<>(slices.entrySet());rows.sort(Comparator.comparingDouble(e->e.getKey().center().distSqr(origin)));slices.clear();for(var row:rows)slices.put(row.getKey(),row.getValue());}
    @Override public Iterator<BlockPos> iterator(){return new Iterator<>(){
        final Iterator<Map.Entry<SectionPos,Slice>> remaining=new ArrayList<>(slices.entrySet()).iterator();Map.Entry<SectionPos,Slice> section,lastSection;int next=-1,last=-1;boolean removable;
        @Override public boolean hasNext(){while(next<0&&remaining.hasNext()){section=remaining.next();next=section.getValue().bits.nextSetBit(0);}return next>=0;}
        @Override public BlockPos next(){if(!hasNext())throw new NoSuchElementException();last=next;lastSection=section;next=section.getValue().bits.nextSetBit(last+1);removable=true;return section.getKey().relativeToBlockPos((short)last);}
        @Override public void remove(){if(!removable)throw new IllegalStateException();var slice=lastSection.getValue();slice.own();slice.bits.clear(last);size--;if(slice.bits.isEmpty())removeSlice(lastSection.getKey(),slice);removable=false;}
    };}
}
