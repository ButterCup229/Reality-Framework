package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Derived PAK pages for the authoring snapshots. Play deltas never enter this catalog. */
final class BuildingImportPresets implements BuildingPreparedExtras {
    private static final String BLOCK="block-light/", DRAFT="draft/";
    private static final int PAGE=512, MAX_BYTES=64<<20;
    final BuildingDarkSkyPresets sky=new BuildingDarkSkyPresets();
    private final Map<String,Map<String,byte[]>> blocks=new ConcurrentHashMap<>();
    @Override public int version(){return 2;}
    private static BuildingSceneStore.Entry source(BuildingScene.Recording record){
        return new BuildingSceneStore.Entry(1,record,record,false);
    }
    @Override public Map<String,byte[]> prepare(BuildingSceneStore.Entry entry)throws IOException{
        var named=new LinkedHashMap<String,byte[]>();
        var primary=entry.published()==null?entry.draft():entry.published();
        named.putAll(sky.prepare(source(primary)));
        var sources=new ArrayList<>(List.of(primary));
        if(primary!=entry.draft()){
            sources.add(entry.draft());
            sky.prepare(source(entry.draft())).forEach((key,v)->named.put(DRAFT+key,v));
        }
        var cooker=new BuildingLocalLight.Cooker();
        var seen=new HashSet<String>();var page=new LinkedHashMap<String,byte[]>();
        int bytes=0,pages=0;
        outer:for(var record:sources){
            var cards=new ArrayList<String>();if(!record.config().rootRemoved())cards.add("base");
            for(var phase:record.config().phases())if(record.states().containsKey(phase.id()))cards.add(phase.id());
            for(var card:cards)for(var projection:record.cardProjectionSlices(card,List.of()).values()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Block light cook cancelled");
                var compiled=projection.prepared();if(compiled==null)continue;
                String hash=compiled.manifest().result();if(!seen.add(hash))continue;
                var frame=cooker.cook(compiled);if(frame==null)continue;
                bytes+=34+frame.length;
                if(bytes>MAX_BYTES)break outer;
                page.put(hash,frame);
                if(page.size()==PAGE){named.put(BLOCK+pages++,encode(page));page.clear();}
            }
        }
        if(!page.isEmpty()||pages==0)named.put(BLOCK+pages,encode(page));
        return named;
    }
    private static byte[] encode(Map<String,byte[]> page)throws IOException{
        var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(new java.util.zip.DeflaterOutputStream(bytes))){
            out.writeInt(0x52464231);out.writeInt(page.size());
            for(var row:page.entrySet()){
                out.write(HexFormat.of().parseHex(row.getKey()));out.writeShort(row.getValue().length);out.write(row.getValue());
            }
        }
        return bytes.toByteArray();
    }
    @Override public void loaded(BuildingSceneStore.Entry entry,Map<String,byte[]> named)throws IOException{
        var primary=entry.published()==null?entry.draft():entry.published();
        var skyFrames=new HashMap<String,byte[]>();var draftFrames=new HashMap<String,byte[]>();
        var frames=new HashMap<String,byte[]>();int pages=0;long total=0;
        for(var row:named.entrySet()){
            if(row.getKey().startsWith(BLOCK)){
                if(++pages>4096)throw new IOException("Too many block light pages");
                try(var in=new DataInputStream(new java.util.zip.InflaterInputStream(new ByteArrayInputStream(row.getValue())))){
                    if(in.readInt()!=0x52464231)throw new IOException("Invalid block light page");
                    int count=in.readInt();if(count<0||count>PAGE)throw new IOException("Invalid block light count");
                    for(int i=0;i<count;i++){
                        byte[] digest=new byte[32];in.readFully(digest);int n=in.readUnsignedShort();
                        if(n!=1&&n!=2048)throw new IOException("Invalid block light size");
                        if((total+=34+n)>MAX_BYTES)throw new IOException("Decoded block light exceeds budget");
                        var frame=new byte[n];in.readFully(frame);
                        if(n==1&&(frame[0]&255)>15||frames.put(HexFormat.of().formatHex(digest),frame)!=null)throw new IOException("Invalid block light record");
                    }
                    if(in.read()!=-1)throw new IOException("Trailing block light bytes");
                }
            }else if(row.getKey().startsWith(DRAFT))draftFrames.put(row.getKey().substring(DRAFT.length()),row.getValue());
            else skyFrames.put(row.getKey(),row.getValue());
        }
        if(pages==0)throw new IOException("Missing block light directory");
        if(primary!=entry.draft())new BuildingDarkSkyPresets().loaded(source(entry.draft()),draftFrames);
        sky.loaded(source(primary),skyFrames);
        blocks.put(primary.config().id(),Map.copyOf(frames));
    }
    byte[] frame(String hash){
        for(var board:blocks.values()){var result=board.get(hash);if(result!=null)return result;}
        return null;
    }
    void forget(String id){blocks.remove(id);sky.forget(id);}
}
