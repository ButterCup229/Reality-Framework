package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

/** 16^3 bit masks instead of one hash node per pending block per viewer.
 * Immutable masks may be shared by all viewers; writes copy only the touched slice. */
public final class BuildingPendingSet extends AbstractSet<BlockPos> {
    enum Order { DISTANCE, COLUMN, SKY_FRONTIER }
    private static final class Slice {BitSet bits;boolean owned;Slice(BitSet bits,boolean owned){this.bits=bits;this.owned=owned;}void own(){if(!owned){bits=(BitSet)bits.clone();owned=true;}}}
    private final LinkedHashMap<SectionPos,Slice> slices=new LinkedHashMap<>();
    private final Map<Long,Set<SectionPos>> chunks=new HashMap<>();
    private final Set<SectionPos> preferred=new HashSet<>();
    private final Map<SectionPos,Integer> ranks=new HashMap<>();
    private int size;
    @Override public int size(){return size;}
    public SectionPos firstSection(){return slices.isEmpty()?null:slices.keySet().iterator().next();}
    /** Bounded scheduling window: preparing slices retain their priority instead of moving behind the whole building. */
    List<SectionPos> leadingSections(int limit){return slices.keySet().stream().limit(limit).toList();}
    /** Admit nearby existing work immediately between global reorders. Keep one
     * old-front slot so movement cannot indefinitely displace all remote work. */
    List<SectionPos> leadingSections(int limit,BlockPos origin,BuildingUpdateOrder order){
        if(limit<=1||order!=BuildingUpdateOrder.NEAR_FIRST||slices.size()<=limit)return leadingSections(limit);
        var leading=leadingSections(limit);
        var nearby=BuildingNearFirstWindow.select(origin.getX(),origin.getY(),origin.getZ(),
                slices::containsKey,this::rank,Math.min(BuildingNearFirstWindow.LIMIT,limit-1));
        if(nearby.isEmpty())return leading;
        var first=firstSection();var window=new LinkedHashSet<>(leading);window.addAll(nearby);
        var rows=new ArrayList<Scheduled>();
        for(var section:window)if(!section.equals(first))rows.add(scheduled(section,origin,order));
        rows.sort(SCHEDULE_ORDER);
        var result=new ArrayList<SectionPos>(limit);result.add(first);
        for(var row:rows){if(result.size()==limit)break;result.add(row.section);}
        return result;
    }
    BlockPos pollSection(SectionPos section){
        var slice=slices.get(section);if(slice==null)return null;
        int bit=slice.bits.nextSetBit(0);slice.own();slice.bits.clear(bit);size--;
        if(slice.bits.isEmpty())removeSlice(section,slice);
        return section.relativeToBlockPos((short)bit);
    }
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
    /** Merge an owned or shared descriptor mask without retaining mutable input. */
    public void addSectionMask(SectionPos section,BitSet mask){
        if(mask.length()>4096)throw new IllegalArgumentException("Section mask exceeds 4096 positions");
        if(mask.isEmpty())return;
        var slice=slices.get(section);
        if(slice==null){slices.put(section,new Slice((BitSet)mask.clone(),true));index(section);size+=mask.cardinality();return;}
        slice.own();int before=slice.bits.cardinality();slice.bits.or(mask);size+=slice.bits.cardinality()-before;
    }
    @Override public void clear(){slices.clear();chunks.clear();preferred.clear();ranks.clear();size=0;}
    private void index(SectionPos section){chunks.computeIfAbsent(ChunkPos.asLong(section.x(),section.z()),k->new HashSet<>()).add(section);}
    private void removeSlice(SectionPos section,Slice slice){
        if(!slices.remove(section,slice))return;
        preferred.remove(section);
        ranks.remove(section);
        long key=ChunkPos.asLong(section.x(),section.z());var members=chunks.get(key);
        if(members!=null){members.remove(section);if(members.isEmpty())chunks.remove(key);}
    }
    /** Direct lookup of the departing column: neither unrelated slices nor block coordinates are scanned. */
    public void removeChunk(int x,int z){
        var members=chunks.remove(ChunkPos.asLong(x,z));if(members==null)return;
        for(var section:members){var removed=slices.remove(section);preferred.remove(section);ranks.remove(section);if(removed!=null)size-=removed.bits.cardinality();}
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
    /** Recent explicit edits precede background coverage until their sections drain.
     * Only this queue owns the preference, including when coordinate masks are shared. */
    void prioritizeChanges(BuildingPendingSet changes,BlockPos origin){
        var sections=new ArrayList<SectionPos>();
        for(var section:changes.slices.keySet())if(slices.containsKey(section))sections.add(section);
        sections.sort(Comparator.comparingDouble(section->section.center().distSqr(origin)));
        for(int index=sections.size()-1;index>=0;index--){
            var section=sections.get(index);
            preferred.add(section);
            slices.putFirst(section,slices.get(section));
        }
    }
    /** Sort section descriptors, retaining explicit edits when new watched columns arrive. */
    void prioritize(BlockPos origin){
        prioritize(origin,false);
    }
    /** Large-switch experiment: keep each nearby column together, top down, so
     * skylight is less likely to propagate through repeatedly changing column tops.
     * This changes only descriptor order, never coverage, ownership or task count. */
    void prioritize(BlockPos origin,boolean columns){
        prioritize(origin,columns?Order.COLUMN:Order.DISTANCE);
    }
    void prioritize(BlockPos origin,Order strategy){
        if(slices.size()<2)return;
        var rows=new ArrayList<>(slices.entrySet());
        var order=Comparator.<Map.Entry<SectionPos,Slice>>comparingInt(entry->preferred.contains(entry.getKey())?0:1);
        // Keep a three-column-radius neighborhood first. Beyond it, finish upper
        // layers before lower layers to avoid repeatedly opening skylight paths.
        if(strategy==Order.SKY_FRONTIER)order=order
                .thenComparingInt(entry->horizontalDistance(entry.getKey(),origin)<=48d*48d?0:1)
                .thenComparingInt(entry->horizontalDistance(entry.getKey(),origin)<=48d*48d?0:-entry.getKey().y());
        if(strategy!=Order.DISTANCE)order=order.thenComparingDouble(entry->horizontalDistance(entry.getKey(),origin))
                .thenComparingLong(entry->ChunkPos.asLong(entry.getKey().x(),entry.getKey().z()))
                .thenComparingInt(entry->-entry.getKey().y());
        else order=order.thenComparingDouble(entry->entry.getKey().center().distSqr(origin));
        rows.sort(order);
        slices.clear();
        for(var row:rows)slices.put(row.getKey(),row.getValue());
    }
    int rank(SectionPos section){return preferred.contains(section)?-1:ranks.getOrDefault(section,com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST);}
    /** Retain the departing layer's priority for native restoration, without retaining
     * its large projection snapshot. Current coverage replaces this hint on the next sort. */
    void inheritRanks(java.util.function.ToIntFunction<SectionPos> priority){
        for(var section:slices.keySet())ranks.putIfAbsent(section,priority.applyAsInt(section));
    }
    /** Observer-local descriptor sort. Layer order precedes spatial order; edits
     * retain first priority. Called on view/config changes, never once per block. */
    void prioritize(BlockPos origin,BuildingUpdateOrder order,java.util.function.ToIntFunction<SectionPos> priority){
        for(var section:slices.keySet()){int rank=priority.applyAsInt(section);if(rank<com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST||!ranks.containsKey(section))ranks.put(section,rank);}
        if(!order.usesApplicationKeys()){
            var rows=new ArrayList<>(slices.entrySet());
            rows.sort((a,b)->{int compared=Integer.compare(rank(a.getKey()),rank(b.getKey()));
                return compared!=0?compared:order.compareApplication(a.getKey(),b.getKey(),origin.getX(),origin.getY(),origin.getZ());});
            slices.clear();for(var row:rows)slices.put(row.getKey(),row.getValue());
            return;
        }
        var rows=new ArrayList<Scheduled>(slices.size());
        for(var section:slices.keySet())rows.add(scheduled(section,origin,order));
        rows.sort(SCHEDULE_ORDER);
        slices.clear();for(var row:rows)slices.put(row.section,row.slice);
    }
    private record Scheduled(SectionPos section,Slice slice,int rank,BuildingUpdateOrder.ApplicationKey key){}
    private static final Comparator<Scheduled> SCHEDULE_ORDER=Comparator.comparingInt(Scheduled::rank).thenComparing(Scheduled::key);
    private Scheduled scheduled(SectionPos section,BlockPos origin,BuildingUpdateOrder order){
        return new Scheduled(section,slices.get(section),rank(section),order.applicationKey(section,origin.getX(),origin.getY(),origin.getZ()));
    }
    private static double horizontalDistance(SectionPos section,BlockPos origin){
        double dx=section.minBlockX()+8d-origin.getX(),dz=section.minBlockZ()+8d-origin.getZ();
        return dx*dx+dz*dz;
    }
    @Override public Iterator<BlockPos> iterator(){return new Iterator<>(){
        final Iterator<Map.Entry<SectionPos,Slice>> remaining=new ArrayList<>(slices.entrySet()).iterator();Map.Entry<SectionPos,Slice> section,lastSection;int next=-1,last=-1;boolean removable;
        @Override public boolean hasNext(){while(next<0&&remaining.hasNext()){section=remaining.next();next=section.getValue().bits.nextSetBit(0);}return next>=0;}
        @Override public BlockPos next(){if(!hasNext())throw new NoSuchElementException();last=next;lastSection=section;next=section.getValue().bits.nextSetBit(last+1);removable=true;return section.getKey().relativeToBlockPos((short)last);}
        @Override public void remove(){if(!removable)throw new IllegalStateException();var slice=lastSection.getValue();slice.own();slice.bits.clear(last);size--;if(slice.bits.isEmpty())removeSlice(lastSection.getKey(),slice);removable=false;}
    };}
}
