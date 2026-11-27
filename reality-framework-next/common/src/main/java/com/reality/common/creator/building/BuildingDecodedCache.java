package com.reality.common.creator.building;

import java.io.*;
import java.lang.ref.*;
import java.util.*;
import java.util.zip.*;

/** Server-side decoded section indices only. Compressed immutable source and
 * palette/coverage metadata are owned by the recording, never evicted here.
 * Weak owners prevent a cached array from keeping a closed catalog alive. */
public final class BuildingDecodedCache {
    private static final long ARRAY_BYTES=16+4096*2+256;
    public static final long DEFAULT_BYTES=128L<<20;
    private static long budget=DEFAULT_BYTES,retained,sequence,hits,decodes,decodeNanos,evictions;
    private static final ReferenceQueue<Index> queue=new ReferenceQueue<>();
    private static final Map<Index,Slot> lookup=new WeakHashMap<>();
    private static final LinkedHashMap<Long,Slot> lru=new LinkedHashMap<>(64,.75f,true);
    private static final class Slot extends WeakReference<Index> {
        final long id;final short[] values;
        Slot(Index owner,short[] values){super(owner,queue);id=++sequence;this.values=values;}
    }
    static final class Index {
        private final byte[] compressed;
        private final com.reality.common.creator.building.cache.BuildingLayerCompiler.Content source;
        final BuildingPackedCapture nativeCapture;
        Index(BuildingPackedCapture captured){nativeCapture=captured;source=null;compressed=null;}
        Index(short[] values){
            nativeCapture=null;source=null;
            if(values.length!=4096)throw new IllegalArgumentException("Invalid section indices");
            byte[] raw=new byte[8192];for(int i=0;i<values.length;i++){raw[i*2]=(byte)(values[i]>>>8);raw[i*2+1]=(byte)values[i];}
            var bytes=new ByteArrayOutputStream();var deflater=new Deflater(Deflater.BEST_SPEED);
            try(var stream=new DeflaterOutputStream(bytes,deflater)){stream.write(raw);stream.finish();compressed=bytes.toByteArray();}
            catch(IOException impossible){throw new UncheckedIOException(impossible);}finally{deflater.end();}
        }
        // Reuse the already prepared/verified PAK payload without recompressing
        // or keeping a second persistent copy of its bytes during startup.
        Index(com.reality.common.creator.building.cache.BuildingLayerCompiler.Content source){this.source=Objects.requireNonNull(source);compressed=null;nativeCapture=null;}
        int encodedBytes(){return nativeCapture!=null?nativeCapture.bytes():source==null?compressed.length:source.size();}
        /** Read-only array. Callers changing a section must copy, never edit this cache. */
        short[] values(){return acquire(this);}
        private short[] decode(){
            if(nativeCapture!=null)return nativeCapture.unpack();
            if(source!=null){
                try{
                    var blob=com.reality.common.creator.building.cache.BuildingCacheBlob.decode(source.bytes());var values=new short[4096];
                    for(int i=0;i<4096;i++)values[(i&0xf00)|((i&15)<<4)|((i>>4)&15)]=(short)(blob.paletteIndex(i)-1);
                    return values;
                }catch(IOException failure){throw new UncheckedIOException("Invalid immutable prepared indices",failure);}
            }
            try(var in=new InflaterInputStream(new ByteArrayInputStream(compressed))){
                byte[] bytes=in.readNBytes(8193);if(bytes.length!=8192)throw new IOException("Invalid decoded section size");
                var values=new short[4096];for(int i=0;i<values.length;i++)values[i]=(short)((bytes[i*2]&255)<<8|(bytes[i*2+1]&255));return values;
            }catch(IOException failure){throw new UncheckedIOException("Invalid immutable section indices",failure);}
        }
    }
    private static short[] acquire(Index index){
        synchronized(BuildingDecodedCache.class){drain();var hit=lookup.get(index);if(hit!=null){lru.get(hit.id);hits++;return hit.values;}}
        long started=System.nanoTime();short[] values=index.decode();long elapsed=System.nanoTime()-started;
        synchronized(BuildingDecodedCache.class){
            drain();decodes++;decodeNanos+=elapsed;var raced=lookup.get(index);if(raced!=null){lru.get(raced.id);return raced.values;}
            if(budget<ARRAY_BYTES)return values;
            var slot=new Slot(index,values);lookup.put(index,slot);lru.put(slot.id,slot);retained+=ARRAY_BYTES;trim();return values;
        }
    }
    private static void drain(){for(Slot slot;(slot=(Slot)queue.poll())!=null;)if(lru.remove(slot.id)!=null)retained-=ARRAY_BYTES;}
    private static void trim(){
        var it=lru.values().iterator();while(retained>budget&&it.hasNext()){
            var slot=it.next();it.remove();var owner=slot.get();if(owner!=null)lookup.remove(owner);retained-=ARRAY_BYTES;evictions++;
        }
    }
    /** Total across all saved buildings and players in this server JVM. */
    public static synchronized void budget(long bytes){if(bytes<0)throw new IllegalArgumentException("Negative cache budget");budget=bytes;drain();trim();}
    public static synchronized void clear(){lookup.clear();lru.clear();while(queue.poll()!=null){}retained=0;hits=decodes=decodeNanos=evictions=0;}
    public record Stats(long budgetBytes,long retainedBytes,int entries,long hits,long decodes,long decodeNanos,long evictions){}
    public static synchronized Stats stats(){drain();return new Stats(budget,retained,lru.size(),hits,decodes,decodeNanos,evictions);}
    private BuildingDecodedCache(){}
}
