package com.reality.common.creator.building;

import java.util.*;
import java.util.function.*;

/** Immutable 16x16x16 spatial slices. Dense disk/capture palettes stay compact
 * through edits; tiny sparse slices use copy-on-write buckets. */
final class BuildingCellMap extends AbstractMap<String,BuildingScene.Cell> {
    private static final BuildingCellMap EMPTY=new BuildingCellMap(Map.of(),0);
    private final Map<String,Slice> slices;
    private final int size;
    private BuildingCellMap(Map<String,Slice> slices,int size){this.slices=Collections.unmodifiableMap(slices);this.size=size;}
    static BuildingCellMap copyOf(Map<String,BuildingScene.Cell> source){return source instanceof BuildingCellMap cells?cells:EMPTY.with(source,false);}
    static String section(int sx,int sy,int sz){return sx+","+sy+","+sz;}
    static String section(String key){var p=BuildingScene.Pos.parse(key);return section(p.x()>>4,p.y()>>4,p.z()>>4);}
    Map<String,Slice> storageSlices(){return slices;}
    Set<BuildingScene.Cell> kinds(){var kinds=new HashSet<BuildingScene.Cell>();for(var slice:slices.values())kinds.addAll(slice.kinds());return kinds;}
    void forEachMatching(Predicate<BuildingScene.Cell> predicate,BiConsumer<String,BuildingScene.Cell> consumer){
        for(var slice:slices.values())if(slice.kinds().stream().anyMatch(predicate))slice.forEach((key,cell)->{if(predicate.test(cell))consumer.accept(key,cell);});
    }
    static BuildingCellMap fromSlices(Map<String,Slice> slices){return new BuildingCellMap(new HashMap<>(slices),slices.values().stream().mapToInt(Map::size).sum());}
    /** A validated complete single-palette disk slice needs no retained coordinate
     * strings or hash buckets. Only the edited slice receives new palette data. */
    static BuildingCellMap uniformSection(int x,int y,int z,BuildingScene.Cell cell){
        var min=new BuildingScene.Pos(Math.multiplyExact(x,16),Math.multiplyExact(y,16),Math.multiplyExact(z,16));
        new BuildingScene.Pos(min.x()+15,min.y()+15,min.z()+15);
        return fromSlices(Map.of(section(x,y,z),Slice.uniform(min,cell)));
    }
    /** Complete disk palettes keep their validated local indices in memory.
     * Caller inputs are copied and unaffected slices remain shared. */
    static BuildingCellMap paletteSection(int x,int y,int z,List<BuildingScene.Cell> palette,int[] values){
        var min=new BuildingScene.Pos(Math.multiplyExact(x,16),Math.multiplyExact(y,16),Math.multiplyExact(z,16));
        new BuildingScene.Pos(min.x()+15,min.y()+15,min.z()+15);
        var cells=List.copyOf(palette).toArray(BuildingScene.Cell[]::new);
        if(cells.length==0||cells.length>4096||values.length!=4096)throw new IllegalArgumentException("Invalid complete palette");
        var indices=new short[4096];
        for(int i=0;i<indices.length;i++){
            int value=values[i];if(value<0||value>=cells.length)throw new IllegalArgumentException("Invalid palette index");
            indices[i]=(short)value;
        }
        return fromSlices(Map.of(section(x,y,z),new Slice(new Slice.Packed(min,cells,indices))));
    }
    /** Larger sparse disk slices retain local indices too. -1 is an absent key,
     * never air: absence and explicit air have different overlay semantics. */
    static BuildingCellMap sparseSection(int x,int y,int z,List<BuildingScene.Cell> palette,int[] positions,int[] values){
        var min=new BuildingScene.Pos(Math.multiplyExact(x,16),Math.multiplyExact(y,16),Math.multiplyExact(z,16));
        var cells=List.copyOf(palette).toArray(BuildingScene.Cell[]::new);
        if(cells.length==0||cells.length>4096||positions.length==0||positions.length>4096
                ||values==null&&cells.length!=1||values!=null&&values.length!=positions.length)
            throw new IllegalArgumentException("Invalid sparse palette");
        var indices=new short[4096];Arrays.fill(indices,(short)-1);
        for(int i=0;i<positions.length;i++){
            int local=positions[i],value=values==null?0:values[i];
            if(local<0||local>=4096||indices[local]!=-1||value<0||value>=cells.length)
                throw new IllegalArgumentException("Invalid sparse index");
            // Edge sections may contain valid cells without containing all 4096.
            new BuildingScene.Pos(min.x()+(local>>8),min.y()+(local>>4&15),min.z()+(local&15));
            indices[local]=(short)value;
        }
        return fromSlices(Map.of(section(x,y,z),new Slice(new Slice.Packed(min,cells,indices))));
    }
    @Override public int size(){return size;}
    @Override public BuildingScene.Cell get(Object key){if(!(key instanceof String s))return null;var p=BuildingScene.Pos.parse(s);var part=slices.get(section(p.x()>>4,p.y()>>4,p.z()>>4));return part==null?null:part.getParsed(s,p);}
    @Override public boolean containsKey(Object key){return get(key)!=null;}
    /** Trusted immutable slices can be joined without expanding their coordinate keys. */
    private BuildingCellMap withSlices(BuildingCellMap changes,boolean onlyMissing){
        if(changes.isEmpty())return this;
        if(isEmpty())return changes;
        Map<String,Slice> next=null;int count=size;
        for(var e:changes.slices.entrySet()){
            var previous=slices.get(e.getKey());var incoming=e.getValue();
            var part=previous==null?incoming:previous==incoming||onlyMissing&&previous.size()==4096?previous:previous.with(incoming,onlyMissing);
            if(part==previous)continue;
            if(next==null)next=new HashMap<>(slices);
            next.put(e.getKey(),part);count=Math.addExact(count,part.size()-(previous==null?0:previous.size()));
        }
        return next==null?this:new BuildingCellMap(next,count);
    }
    boolean samePositions(BuildingCellMap other){
        if(this==other)return true;
        if(size!=other.size||!slices.keySet().equals(other.slices.keySet()))return false;
        for(var e:slices.entrySet()){
            var a=e.getValue();var b=other.slices.get(e.getKey());
            if(a!=b&&(a.size()!=b.size()||a.size()!=4096&&!a.positionMask().equals(b.positionMask())))return false;
        }
        return true;
    }
    boolean inside(BuildingScene.Box box){
        for(var e:slices.entrySet()){
            var s=BuildingScene.Pos.parse(e.getKey());int x=s.x()<<4,y=s.y()<<4,z=s.z()<<4;
            if(x>=box.min().x()&&x+15<=box.max().x()&&y>=box.min().y()&&y+15<=box.max().y()&&z>=box.min().z()&&z+15<=box.max().z())continue;
            if(!e.getValue().insideClippedBox(box,x,y,z))return false;
        }
        return true;
    }
    BuildingCellMap with(Map<String,BuildingScene.Cell> changes,boolean onlyMissing){
        if(changes instanceof BuildingCellMap compact)return withSlices(compact,onlyMissing);
        var grouped=new HashMap<String,Map<String,BuildingScene.Cell>>();
        String lastSec=null;Map<String,BuildingScene.Cell> lastGrp=null;
        int lastSx=Integer.MIN_VALUE,lastSy=Integer.MIN_VALUE,lastSz=Integer.MIN_VALUE;
        for(var e:changes.entrySet()){
            var k=e.getKey();
            var p=BuildingScene.Pos.parse(k);
            var v=Objects.requireNonNull(e.getValue());
            int sx=p.x()>>4,sy=p.y()>>4,sz=p.z()>>4;
            Map<String,BuildingScene.Cell> grp;
            if(lastSec!=null&&sx==lastSx&&sy==lastSy&&sz==lastSz){
                grp=lastGrp;
            }else{
                String sec=section(sx,sy,sz);
                grp=grouped.computeIfAbsent(sec,s->new HashMap<>());
                lastSec=sec;lastGrp=grp;lastSx=sx;lastSy=sy;lastSz=sz;
            }
            grp.put(k,v);
        }
        Map<String,Slice> next=null;int count=size;
        for(var e:grouped.entrySet()){var previous=slices.getOrDefault(e.getKey(),Slice.EMPTY);var part=previous.with(e.getValue(),onlyMissing);if(part==previous)continue;if(next==null)next=new HashMap<>(slices);next.put(e.getKey(),part);count+=part.size()-previous.size();}
        return next==null?this:new BuildingCellMap(next,count);
    }
    @Override public Set<Entry<String,BuildingScene.Cell>> entrySet(){return entries(slices.values(),size);}
    private static Set<Entry<String,BuildingScene.Cell>> entries(Collection<? extends Map<String,BuildingScene.Cell>> parts,int size){
        return new AbstractSet<>(){
            @Override public int size(){return size;}
            @Override public Iterator<Entry<String,BuildingScene.Cell>> iterator(){return new Iterator<>(){
                final Iterator<? extends Map<String,BuildingScene.Cell>> remaining=parts.iterator();Iterator<Entry<String,BuildingScene.Cell>> current=Collections.emptyIterator();
                @Override public boolean hasNext(){while(!current.hasNext()&&remaining.hasNext()){var part=remaining.next();current=part==null?Collections.emptyIterator():part.entrySet().iterator();}return current.hasNext();}
                @Override public Entry<String,BuildingScene.Cell> next(){if(!hasNext())throw new NoSuchElementException();return current.next();}
            };}
        };
    }
    static final class Slice extends AbstractMap<String,BuildingScene.Cell> {
        // Optional derived bytes prepared by the save/read worker. The slice is
        // immutable; an edit creates a new slice and cannot retain stale bytes.
        volatile com.reality.common.creator.building.cache.BuildingLayerCompiler.Compiled prepared;
        private static final int BUCKETS=64;
        @SuppressWarnings("unchecked") private static final Slice EMPTY=new Slice(new Map[BUCKETS],0);
        private final Map<String,BuildingScene.Cell>[] buckets;private final int size;
        private record Packed(BuildingScene.Pos min,BuildingScene.Cell[] palette,short[] indices,BuildingDecodedCache.Index source) {
            Packed(BuildingScene.Pos min,BuildingScene.Cell[] palette,short[] indices){this(min,palette,indices,null);}
            short[] values(){return source==null?indices:source.values();}
            BuildingScene.Cell at(int index){return source!=null && source.nativeCapture!=null
                        ?palette[source.nativeCapture.at(index>>>8,(index>>>4)&15,index&15)]:at(values(),index);}
            BuildingScene.Cell at(short[] data,int index){int value=data==null?0:data[index];return value<0?null:palette[value];}
        }
        // Saving may replace only this lossless representation, never the cells.
        // A reader holding the old immutable array can finish through eviction.
        private volatile Packed packed;
        // Derived immutable summary, never serialized. Unchanged slices retain it across edits.
        private volatile Set<BuildingScene.Cell> kinds;
        private volatile PositionMask positions;
        private record PositionMask(BitSet bits, BuildingScene.Pos section) {}
        private Slice(Map<String,BuildingScene.Cell>[] buckets,int size){this.buckets=buckets;this.size=size;this.packed=null;}
        private Slice(Packed packed){
            this.packed=packed;this.buckets=null;int count=packed.indices==null?4096:0;
            var used=new HashSet<BuildingScene.Cell>();
            if(packed.indices==null)used.add(packed.at(0));else {
                var seen=new BitSet(packed.palette.length);for(short index:packed.indices)if(index>=0){seen.set(index);count++;}
                for(int index=seen.nextSetBit(0);index>=0;index=seen.nextSetBit(index+1))used.add(packed.palette[index]);
            }
            this.size=count;this.kinds=Set.copyOf(used);
        }
        // Capture has already counted the occupied cells and only interns used palette entries.
        private Slice(Packed packed,int count,Set<BuildingScene.Cell> kinds){
            this.packed=packed;this.buckets=null;this.size=count;this.kinds=kinds;
        }
        private Slice(Slice original,BuildingDecodedCache.Index source){
            packed=new Packed(original.packed.min,original.packed.palette,null,source);buckets=null;size=original.size;
            kinds=original.kinds();positions=original.positionSummary();prepared=original.prepared;
        }
        /** A verified disk slice keeps only a compressed index until it is used.
         * Metadata checks and publication eligibility do not decode its cells. */
        Slice onDemand(com.reality.common.creator.building.cache.BuildingLayerCompiler.Content source){
            return packed==null||packed.indices==null?this:new Slice(this,source==null?new BuildingDecodedCache.Index(packed.indices):new BuildingDecodedCache.Index(source));
        }
        void preparedSource(){
            var current=packed;
            if(current==null || current.indices==null && (current.source==null || current.source.nativeCapture==null))return;
            // The complete compressed contents remain owned even if the disk commit
            // later fails. Eviction cannot discard an unsaved edit or affect retry.
            positionSummary();
            // Fresh captures use x/y/z palette encounter order. Wire blobs use
            // x/z/y order, so retain these exact local indices when compressing
            // in place. Disk-loaded slices can reuse the wire payload directly.
            // One-time packing must not populate the gameplay decode cache with the imported scene.
            var index=new BuildingDecodedCache.Index(current.indices!=null?current.indices:current.source.nativeCapture.unpack());
            if(current.source!=null && index.encodedBytes()>=current.source.encodedBytes())return;
            packed=new Packed(current.min,current.palette,null,index);
        }
        static Slice captured(BuildingScene.Pos min,BuildingScene.Cell[] palette,BuildingPackedCapture words,Set<BuildingScene.Cell> kinds){
            return new Slice(new Packed(min,palette,null,new BuildingDecodedCache.Index(words)),4096,Set.copyOf(kinds));
        }
        static Slice uniform(BuildingScene.Pos min, BuildingScene.Cell cell) {
            return new Slice(new Packed(min, new BuildingScene.Cell[]{Objects.requireNonNull(cell)}, null));
        }
        /** Takes values from one validated section; retains palette indices, never
         * caller arrays or per-voxel strings. Null means absent, including protected cells. */
        static Slice compact(BuildingScene.Pos min,BuildingScene.Cell[] cells){
            if(cells.length!=4096)throw new IllegalArgumentException("Invalid section size");
            return encodeSection(min, i -> cells[i]);
        }
        /** Consume a full section directly into its stored palette, in canonical x/y/z order. */
        static Slice readFull(BuildingScene.Pos min, BuildingCaptureBuffer.SectionReader reader){
            return encodeSection(min, i -> reader.get(i>>>8,(i>>>4)&15,i&15));
        }
        private static Slice encodeSection(BuildingScene.Pos min,IntFunction<BuildingScene.Cell> source){
            var palette=new LinkedHashMap<BuildingScene.Cell,Integer>();var indices=new short[4096];
            int count=0;BuildingScene.Cell last=null;short lastIndex=0;
            for(int i=0;i<indices.length;i++){
                var cell=source.apply(i);if(cell==null){indices[i]=-1;continue;}
                if(cell!=last){
                    Integer index=palette.get(cell);
                    if(index==null){index=palette.size();palette.put(cell,index);}
                    last=cell;lastIndex=index.shortValue();
                }
                indices[i]=lastIndex;count++;
            }
            if(count==0)return EMPTY;
            return new Slice(new Packed(min,palette.keySet().toArray(BuildingScene.Cell[]::new),count==4096&&palette.size()==1?null:indices),count,Set.copyOf(palette.keySet()));
        }
        // Conservative owned-container accounting for capture admission, not JVM heap telemetry.
        long captureBytes(){return packed==null?256L+size*192L:256L+packed.palette.length*64L+(packed.source!=null?packed.source.encodedBytes():packed.indices==null?0:8192);}
        Set<BuildingScene.Cell> kinds(){var result=kinds;if(result==null){var found=new HashSet<BuildingScene.Cell>();for(var bucket:buckets)if(bucket!=null)found.addAll(bucket.values());kinds=result=Set.copyOf(found);}return result;}
        /** All keys were grouped/validated by BuildingCellMap.with. One existing key
         * proves the slice coordinate without constructing the 4096-bit position summary. */
        boolean inSection(BuildingScene.Pos section){
            if(packed!=null)return (packed.min.x()>>4)==section.x()&&(packed.min.y()>>4)==section.y()&&(packed.min.z()>>4)==section.z();
            for(var bucket:buckets)if(bucket!=null&&!bucket.isEmpty()){
                var pos=BuildingScene.Pos.parse(bucket.keySet().iterator().next());
                return (pos.x()>>4)==section.x()&&(pos.y()>>4)==section.y()&&(pos.z()>>4)==section.z();
            }
            return false;
        }
        BuildingScene.Pos section(){return positionSummary().section;}
        /** One cache acquisition per section; the caller owns the x/z/y result.
         * Bulk projection must not acquire a cache lock or construct a string per voxel. */
        BuildingScene.Cell[] localCells(BuildingScene.Pos section){
            return localCells(section,null);
        }
        /** A coverage owner may provide air for absent positions. Absence stays
         * null everywhere else, including ordinary sparse layers. */
        BuildingScene.Cell[] localCells(BuildingScene.Pos section,BuildingScene.Cell missing){
            if(!inSection(section))return null;
            var cells=new BuildingScene.Cell[4096];
            var current=packed;
            if(current!=null){
                if(current.source!=null && current.source.nativeCapture!=null){
                    current.source.nativeCapture.fillLocalCells(cells,current.palette);
                    return cells; // Native-word slices cover every position, including explicit air.
                }
                var data=current.values();
                if(missing==null)for(int i=0;i<4096;i++)cells[(i&0xf00)|((i&15)<<4)|((i>>4)&15)]=current.at(data,i);
                else for(int i=0;i<4096;i++){var cell=current.at(data,i);cells[(i&0xf00)|((i&15)<<4)|((i>>4)&15)]=cell==null?missing:cell;}
            }else{
                if(missing!=null)Arrays.fill(cells,missing);
                for(var entry:entrySet()){
                    var pos=BuildingScene.Pos.parse(entry.getKey());cells[(pos.x()&15)<<8|(pos.z()&15)<<4|(pos.y()&15)]=entry.getValue();
                }
            }
            return cells;
        }
        /** Derived from immutable coordinates. Callers own the returned mask. */
        BitSet positionMask(){
            return (BitSet)positionSummary().bits.clone();
        }
        /** Slice keys were validated as canonical coordinates when grouped.
         * A mismatched caller section must retain the generic counting path. */
        BitSet positionMask(BuildingScene.Pos section){
            var summary=positionSummary();
            return section.equals(summary.section)?(BitSet)summary.bits.clone():null;
        }
        /** Query an immutable mask without cloning it or constructing an air overlay.
         * The caller supplies this slice's section, as indexed by storageSlices().
         * Each x/z row checks the entire clipped y interval, including both corners. */
        boolean containsBox(BuildingScene.Pos section,BuildingScene.Box box){
            if(size==4096)return true;
            var summary=positionSummary();
            if(!section.equals(summary.section))throw new IllegalArgumentException("Mismatched stored section");
            int sx=section.x()<<4,sy=section.y()<<4,sz=section.z()<<4;
            int minX=Math.max(sx,box.min().x()),maxX=Math.min(sx+15,box.max().x());
            int minY=Math.max(sy,box.min().y()),maxY=Math.min(sy+15,box.max().y());
            int minZ=Math.max(sz,box.min().z()),maxZ=Math.min(sz+15,box.max().z());
            if(minY>maxY)return true;
            for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
                int row=((x-sx)<<8)|((z-sz)<<4);
                if(summary.bits.nextClearBit(row+minY-sy)<=row+maxY-sy)return false;
            }
            return true;
        }
        /** Packed occupancy uses x/z/y rows. Jump to the next occupied row without materializing world-coordinate strings. */
        private boolean insideClippedBox(BuildingScene.Box box,int x,int y,int z){
            if(size==4096 || x>box.max().x() || x+15<box.min().x() || y>box.max().y() || y+15<box.min().y()
                    || z>box.max().z() || z+15<box.min().z())return false;
            var bits=positionSummary().bits;
            int lastY=Math.min(y+15,box.max().y())-y;
            for(int i=bits.nextSetBit(0);i>=0;){
                int px=x+(i>>8), py=y+(i&15), pz=z+((i>>4)&15);
                if(px<box.min().x() || px>box.max().x() || py<box.min().y() || py>box.max().y()
                        || pz<box.min().z() || pz>box.max().z())return false;
                i=bits.nextSetBit((i&~15)+lastY+1);
            }
            return true;
        }
        private PositionMask positionSummary(){
            var result=positions;
            if(result==null){
                var bits=new BitSet(4096);
                if(packed!=null){
                    if(size==4096)bits.set(0,4096);
                    else {var data=packed.values();for(int i=0;i<4096;i++)if(packed.at(data,i)!=null)bits.set((i&0xf00)|((i&15)<<4)|((i>>4)&15));}
                    positions=result=new PositionMask(bits,new BuildingScene.Pos(packed.min.x()>>4,packed.min.y()>>4,packed.min.z()>>4));
                    return result;
                }
                BuildingScene.Pos section=null;
                for(String key:keySet()){
                    var pos=BuildingScene.Pos.parse(key);
                    if(section==null)section=new BuildingScene.Pos(pos.x()>>4,pos.y()>>4,pos.z()>>4);
                    int index=(pos.x()&15)<<8|(pos.z()&15)<<4|(pos.y()&15);
                    bits.set(index);
                }
                result=new PositionMask(bits,section);
                positions=result;
            }
            return result;
        }
        private static int bucket(Object key){int hash=key.hashCode();return (hash^(hash>>>16))&(BUCKETS-1);}
        @Override public int size(){return size;}
        @Override public BuildingScene.Cell get(Object key){
            if(packed!=null){
                if(!(key instanceof String text))return null;
                // Slice's Map contract returns null for a non-key, including a
                // noncanonical numeric spelling; it must not expose parse errors.
                try{return getParsed(text,BuildingScene.Pos.parse(text));
                }catch(IllegalArgumentException ignored){return null;}
            }
            if(key==null)return null;var part=buckets[bucket(key)];return part==null?null:part.get(key);
        }
        private BuildingScene.Cell getParsed(String key,BuildingScene.Pos p){
            if(packed==null)return get(key);
            var min=packed.min;
            int x=p.x()-min.x(),y=p.y()-min.y(),z=p.z()-min.z();
            return x>=0&&x<16&&y>=0&&y<16&&z>=0&&z<16?packed.at(x<<8|y<<4|z):null;
        }
        // Blank-range projection probes every coordinate in the section. Values
        // are non-null, so membership can use the same bucket lookup as get.
        @Override public boolean containsKey(Object key){return get(key)!=null;}
        @Override public Set<Entry<String,BuildingScene.Cell>> entrySet(){
            if(packed==null)return entries(Arrays.asList(buckets),size);
            return new AbstractSet<>(){
                @Override public int size(){return size;}
                @Override public Iterator<Entry<String,BuildingScene.Cell>> iterator(){return new Iterator<>(){
                    final short[] data=packed.values();int next;
                    @Override public boolean hasNext(){while(next<4096&&packed.at(data,next)==null)next++;return next<4096;}
                    @Override public Entry<String,BuildingScene.Cell> next(){
                        if(!hasNext())throw new NoSuchElementException();int i=next++;var min=packed.min;
                        return Map.entry((min.x()+(i>>8))+","+(min.y()+(i>>4&15))+","+(min.z()+(i&15)),packed.at(data,i));
                    }
                };}
            };
        }
        Slice with(Map<String,BuildingScene.Cell> changes,boolean onlyMissing){
            if(packed!=null||size>=128||changes.size()>=128){
                BuildingScene.Cell[] values=null;BuildingScene.Pos min=packed==null?null:packed.min;
                for(var entry:changes.entrySet()){
                    var old=get(entry.getKey());
                    if(onlyMissing&&old!=null||entry.getValue().equals(old))continue;
                    var pos=BuildingScene.Pos.parse(entry.getKey());
                    if(values==null){
                        values=new BuildingScene.Cell[4096];
                        if(min==null)min=new BuildingScene.Pos(pos.x()&~15,pos.y()&~15,pos.z()&~15);
                        if(packed!=null){var data=packed.values();for(int i=0;i<4096;i++)values[i]=packed.at(data,i);}
                        else for(var e:entrySet()){var p=BuildingScene.Pos.parse(e.getKey());values[(p.x()&15)<<8|(p.y()&15)<<4|p.z()&15]=e.getValue();}
                    }
                    values[(pos.x()&15)<<8|(pos.y()&15)<<4|pos.z()&15]=entry.getValue();
                }
                return values==null?this:compact(min,values);
            }
            Map<String,BuildingScene.Cell>[] next=null;var changed=new BitSet(BUCKETS);int count=size;
            for(var e:changes.entrySet()){
                int index=bucket(e.getKey());var part=next==null?buckets[index]:next[index];var old=part==null?null:part.get(e.getKey());
                if(onlyMissing&&old!=null||e.getValue().equals(old))continue;if(next==null)next=buckets.clone();
                if(!changed.get(index)){next[index]=part==null?new HashMap<>():new HashMap<>(part);changed.set(index);}next[index].put(e.getKey(),e.getValue());if(old==null)count++;
            }
            if(next==null)return this;for(int i=changed.nextSetBit(0);i>=0;i=changed.nextSetBit(i+1))next[i]=Collections.unmodifiableMap(next[i]);return new Slice(next,count);
        }
    }
}
