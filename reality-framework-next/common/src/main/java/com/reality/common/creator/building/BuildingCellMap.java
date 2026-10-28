package com.reality.common.creator.building;

import java.util.*;
import java.util.function.*;

/** Immutable 16x16x16 spatial slices. Each slice also has copy-on-write buckets so
 * a single-cell edit copies neither a whole building nor a full 4096-cell slice. */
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
    @Override public int size(){return size;}
    @Override public BuildingScene.Cell get(Object key){if(!(key instanceof String s))return null;var part=slices.get(section(s));return part==null?null:part.get(s);}
    @Override public boolean containsKey(Object key){return get(key)!=null;}
    BuildingCellMap with(Map<String,BuildingScene.Cell> changes,boolean onlyMissing){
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
        private static final int BUCKETS=64;
        @SuppressWarnings("unchecked") private static final Slice EMPTY=new Slice(new Map[BUCKETS],0);
        private final Map<String,BuildingScene.Cell>[] buckets;private final int size;
        // Derived immutable summary, never serialized. Unchanged slices retain it across edits.
        private volatile Set<BuildingScene.Cell> kinds;
        private Slice(Map<String,BuildingScene.Cell>[] buckets,int size){this.buckets=buckets;this.size=size;}
        Set<BuildingScene.Cell> kinds(){var result=kinds;if(result==null){var found=new HashSet<BuildingScene.Cell>();for(var bucket:buckets)if(bucket!=null)found.addAll(bucket.values());kinds=result=Set.copyOf(found);}return result;}
        private static int bucket(Object key){int hash=key.hashCode();return (hash^(hash>>>16))&(BUCKETS-1);}
        @Override public int size(){return size;}
        @Override public BuildingScene.Cell get(Object key){if(key==null)return null;var part=buckets[bucket(key)];return part==null?null:part.get(key);}
        @Override public Set<Entry<String,BuildingScene.Cell>> entrySet(){return entries(Arrays.asList(buckets),size);}
        Slice with(Map<String,BuildingScene.Cell> changes,boolean onlyMissing){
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
