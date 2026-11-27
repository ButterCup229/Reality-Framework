package com.reality.common.creator.building;

import com.reality.common.creator.building.cache.*;
import java.io.*;
import java.util.*;

/** Portable preprocessed slice. A transmission-compatible blob is also the source
 * representation when possible. Large palettes retain every state in a separate
 * binary representation and keep using the existing native synchronization path. */
final class BuildingPreparedSlice {
    static final int MAX_BYTES = 3 * 1024 * 1024;
    private static final int BLOB = 0x52465331, LARGE = 0x52465332;
    private BuildingPreparedSlice() {}

    static byte[] encode(BuildingCellMap.Slice slice) throws IOException {
        var names = new String[4096];var occupied = new BitSet(4096);
        if (slice.size() == 4096 && slice.kinds().size() == 1) {
            Arrays.fill(names, slice.kinds().iterator().next().block());
            occupied.set(0, names.length);
        } else if (slice.size() >= 128) {
            // Capture already owns section-local cells. Reuse the wire-order projection without allocating coordinate strings.
            var local = slice.localCells(slice.section());
            for (int i = 0; i < local.length; i++) {
                if (local[i] == null) continue;
                names[i] = local[i].block();
                occupied.set(i);
            }
        } else {
            slice.forEach((key, cell) -> {
                var p = BuildingScene.Pos.parse(key);
                int i = (p.x() & 15) << 8 | (p.z() & 15) << 4 | (p.y() & 15);
                names[i] = cell.block();
                occupied.set(i);
            });
        }
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) {
            if (slice.kinds().size() <= 256) {
                var blob = new BuildingCacheBlob(names, occupied);byte[] bytes = blob.encode();
                out.writeInt(BLOB);out.write(bytes);
                slice.prepared = compiled(blob, bytes);
            } else {
                out.writeInt(LARGE);var palette = new TreeSet<String>();for(String name:names)if(name!=null)palette.add(name);
                out.writeInt(palette.size());var ids = new HashMap<String,Integer>();int index=0;
                for(String name:palette){ids.put(name,index++);out.writeUTF(name);}
                out.writeInt(occupied.cardinality());
                for(int i=occupied.nextSetBit(0);i>=0;i=occupied.nextSetBit(i+1)){out.writeShort(i);out.writeShort(ids.get(names[i]));}
            }
        }
        byte[] encoded=buffer.toByteArray();
        slice.preparedSource();
        return encoded;
    }
    static BuildingCellMap.Slice decode(String section, byte[] bytes) throws IOException {
        if(bytes.length<5||bytes.length>MAX_BYTES)throw new IOException("Invalid prepared slice size");
        var pos=BuildingScene.Pos.parse(section);BuildingCellMap cells;
        BuildingLayerCompiler.Compiled prepared=null;
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){
            int magic=in.readInt();var palette=new ArrayList<BuildingScene.Cell>();int[] positions=new int[4096],values=new int[4096];int used=0;
            if(magic==BLOB){
                byte[] encoded=in.readAllBytes();var blob=BuildingCacheBlob.decode(encoded);prepared=compiled(blob,encoded);
                for(String name:blob.palette())palette.add(new BuildingScene.Cell(name));
                for(int i=0;i<4096;i++){
                    int index=blob.paletteIndex(i);
                    if(blob.managed(i)!=(index!=0))throw new IOException("Prepared source coverage mismatch");
                    if(index!=0){positions[used]=toStorage(i);values[used++]=index-1;}
                }
            }else if(magic==LARGE){
                int count=in.readInt();if(count<257||count>4096)throw new IOException("Invalid large palette");
                for(int i=0;i<count;i++)palette.add(new BuildingScene.Cell(in.readUTF()));
                int size=in.readInt();if(size<1||size>4096)throw new IOException("Invalid prepared coverage");
                for(int i=0;i<size;i++){positions[used]=toStorage(in.readUnsignedShort());values[used++]=in.readUnsignedShort();}
                if(in.read()!=-1)throw new IOException("Trailing prepared bytes");
            }else throw new IOException("Unknown prepared slice format");
            if(used==4096){
                var indices=new int[4096];var seen=new BitSet(4096);
                for(int i=0;i<4096;i++){int at=positions[i];if(at>=4096||seen.get(at))throw new IOException("Duplicate prepared position");seen.set(at);indices[at]=values[i];}
                cells=palette.size()==1?BuildingCellMap.uniformSection(pos.x(),pos.y(),pos.z(),palette.getFirst()):BuildingCellMap.paletteSection(pos.x(),pos.y(),pos.z(),palette,indices);
            }else cells=BuildingCellMap.sparseSection(pos.x(),pos.y(),pos.z(),palette,Arrays.copyOf(positions,used),Arrays.copyOf(values,used));
        }catch(IllegalArgumentException failure){throw new IOException("Invalid prepared slice",failure);}
        var result=cells.storageSlices().get(section);if(result==null)throw new IOException("Noncanonical section");
        result.prepared=prepared;return result.onDemand(prepared==null?null:prepared.contents().getFirst());
    }
    private static int toStorage(int i)throws IOException{
        if(i>=4096)throw new IOException("Prepared position outside section");
        return (i&0xf00)|((i&15)<<4)|((i>>4)&15);
    }
    private static BuildingLayerCompiler.Compiled compiled(BuildingCacheBlob blob,byte[] bytes){
        String hash=BuildingCacheBlob.hash(bytes);
        var managed=new BitSet(4096);for(int i=0;i<4096;i++)if(blob.managed(i))managed.set(i);
        return new BuildingLayerCompiler.Compiled(new BuildingSectionManifest(hash,List.of(hash)),List.of(new BuildingLayerCompiler.Content(hash,bytes)),managed,Set.copyOf(blob.palette()));
    }
}
