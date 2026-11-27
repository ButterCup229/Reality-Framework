package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingSectionInputs;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import java.io.IOException;
import java.util.*;

/** Immutable section preparation. Only the caller captures/validates the live palette on the server thread. */
final class BuildingBulkSection {
    static final int MIN_CELLS = 512;
    static final int LARGE_BATCH_CELLS = 32768, LARGE_BATCH_SECTION_CELLS = 64;
    static final int WINDOW = BuildingTransferTuning.scanWindow();
    static final int MAX_PREPARING = BuildingTransferTuning.preparing();
    static final int MAX_IN_FLIGHT = BuildingTransferTuning.ordinaryWindow();
    // With zero there is no tick count or wall-clock deadline for bulk sends.
    // Byte admission and available space at the receiver still govern delivery.
    static final int SEND_PER_TICK = Math.max(0,Integer.getInteger("reality.buildingBulkSendPerTick",0));

    record Prepared(String hash, byte[] bytes, BitSet managed, Set<String> palette) {}
    // The packed endpoints describe ownership even when the card and native world both contain air.
    // -1 is native-only; 0..4095 covers the entire section.
    record Uniform(String block,int bounds,BlockState outside){
        boolean managed(){return bounds>=0;}
    }

    /** These exact registry states carry no geometry or block-entity data. Ownership
     * is still part of the prepared snapshot and must reach the client. */
    static boolean air(Prepared prepared) {
        if(prepared.palette().size()!=1)return false;
        return switch(prepared.palette().iterator().next()) {
            case "minecraft:air", "minecraft:cave_air", "minecraft:void_air" -> true;
            default -> false;
        };
    }
    static boolean windowAllows(int total,int air,boolean nextAir) {
        // Client USE queue is 256. Leave 64 slots for manifests/repairs, and keep
        // ordinary snapshots at their original 128 limit. Air may use the spare slots.
        return total>=air&&air>=0&&total<com.reality.neoforge.network.creator.BuildingCacheRequest.MAX_PENDING_USES-64
                &&total-air+(nextAir?0:1)<=MAX_IN_FLIGHT;
    }

    /** Prove both palette and ownership against the current view before reusing encoded bytes. */
    static Uniform uniform(List<BuildingScene.ProjectionSlice> layers,PalettedContainer<BlockState> original,net.minecraft.core.SectionPos section){
        if(!layers.isEmpty()){
            var top=layers.getFirst();
            var pos=new BuildingScene.Pos(section.x(),section.y(),section.z());
            var cell=top.uniformCell(pos);
            if(cell!=null)return new Uniform(cell.block(),4095,null);
            if(layers.size()!=1)return null;
            cell=top.uniformBoxCell(pos);
            if(cell==null)return null;
            var box=top.firstBox();
            int x=section.minBlockX(),y=section.minBlockY(),z=section.minBlockZ();
            int minX=Math.max(0,box.min().x()-x),minY=Math.max(0,box.min().y()-y),minZ=Math.max(0,box.min().z()-z);
            int maxX=Math.min(15,box.max().x()-x),maxY=Math.min(15,box.max().y()-y),maxZ=Math.min(15,box.max().z()-z);
            if(minX>maxX||minY>maxY||minZ>maxZ)return null;
            int lower=(minX<<8)|(minZ<<4)|minY,upper=(maxX<<8)|(maxZ<<4)|maxY;
            if(lower==0&&upper==4095)return new Uniform(cell.block(),4095,null);
            var nativeState=original.get(0,0,0);
            if(original.maybeHas(other->other!=nativeState))return null;
            return new Uniform(cell.block(),(lower<<12)|upper,nativeState);
        }
        var state=original.get(0,0,0);
        return original.maybeHas(other->other!=state)?null:new Uniform(BlockStateParser.serialize(state),-1,null);
    }

    static Prepared prepare(List<BuildingScene.ProjectionSlice> layers, PalettedContainer<BlockState> original, net.minecraft.core.SectionPos section) throws IOException {
        if(Thread.currentThread().isInterrupted())throw new IOException("Cancelled bulk section");
        var prepared=layers.isEmpty()?null:layers.getFirst().prepared();
        if(prepared!=null){var content=prepared.contents().getFirst();return new Prepared(content.hash(),content.bytes(),prepared.coverage(),prepared.palette());}
        var names = new String[4096];
        var managed = new BitSet(4096);
        // Explicit air owns its coordinate too; lower layers must not leak through it.
        for (var layer : layers) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled bulk section");
            var local=layer.localCells(new BuildingScene.Pos(section.x(),section.y(),section.z()));
            if(local!=null){
                for(int i=0;i<4096;i++)if(names[i]==null&&local[i]!=null){names[i]=local[i].block();managed.set(i);}
                continue;
            }
            layer.visit((pos, cell) -> {
                int i = ((pos.x() & 15) << 8) | ((pos.z() & 15) << 4) | (pos.y() & 15);
                if (names[i] == null) { names[i] = cell.block(); managed.set(i); }
            });
        }
        var serialized = new IdentityHashMap<BlockState, String>();
        for (int i = managed.nextClearBit(0); i < 4096; i = managed.nextClearBit(i + 1)) {
            var state = original.get(i >> 8, i & 15, (i >> 4) & 15);
            names[i] = serialized.computeIfAbsent(state, BlockStateParser::serialize);
        }
        var blob = new BuildingCacheBlob(names, managed);
        var bytes = blob.encode();
        // The encoder already deduplicated these 4096 cells. Reuse that palette
        // instead of sizing another hash table for the full section on every job.
        return new Prepared(BuildingCacheBlob.hash(bytes), bytes, managed, Set.copyOf(blob.palette()));
    }

    /** A tiny file describes both a repeated edge and its native exterior. The receiver
     * builds the 4096-cell palette. Uniform source descriptions hold no world objects. */
    static Prepared constantInput(Uniform pattern)throws IOException{
        String outside=pattern.outside()==null?null:BlockStateParser.serialize(pattern.outside());
        var bytes=BuildingSectionInputs.rectangle(pattern.block(),pattern.bounds(),outside);
        var allowed=new HashSet<String>();allowed.add(pattern.block());if(outside!=null)allowed.add(outside);
        var owned=new BitSet(4096);int bounds=pattern.bounds();
        if(bounds==4095)owned.set(0,4096);
        else if(bounds>=0){
            int a=bounds>>>12,b=bounds&4095;
            for(int x=a>>>8;x<=b>>>8;x++)for(int z=a>>>4&15;z<=(b>>>4&15);z++){
                int row=(x<<8)|(z<<4);owned.set(row+(a&15),row+(b&15)+1);
            }
        }
        return new Prepared(BuildingCacheBlob.hash(bytes),bytes,owned,Set.copyOf(allowed));
    }

    /** Project disclosure rights on immutable snapshots. Send disjoint inputs from each
     * authorized layer and only the exposed native background. No final palette, result
     * blob or DEFLATE work runs here; the client materializes those from the file. */
    static Prepared authorizedInputs(List<BuildingScene.ProjectionSlice> layers,PalettedContainer<BlockState> original,
                                    net.minecraft.core.SectionPos section)throws IOException{
        var owned=new BitSet(4096);
        var groups=new ArrayList<BuildingSectionInputs.Group>();
        var allowed=new HashSet<String>();
        var localSection=new BuildingScene.Pos(section.x(),section.y(),section.z());
        for(var layer:layers){
            if(owned.cardinality()==4096)break;
            if(Thread.currentThread().isInterrupted())throw new IOException("Cancelled building inputs");
            var byState=new LinkedHashMap<String,BitSet>();
            var local=layer.localCells(localSection);
            if(local!=null){
                for(int i=owned.nextClearBit(0);i<4096;i=owned.nextClearBit(i+1)){
                    if(local[i]!=null){byState.computeIfAbsent(local[i].block(),key->new BitSet()).set(i);owned.set(i);}
                }
            }else layer.visit((p,cell)->{
                int i=((p.x()&15)<<8)|((p.z()&15)<<4)|(p.y()&15);
                if(!owned.get(i)){byState.computeIfAbsent(cell.block(),key->new BitSet()).set(i);owned.set(i);}
            });
            byState.forEach((name,mask)->groups.add(new BuildingSectionInputs.Group(name,mask,true)));
            allowed.addAll(byState.keySet());
        }
        String fill=null;
        if(owned.cardinality()!=4096){
            var state=original.get(0,0,0);
            if(!original.maybeHas(other->other!=state)){
                fill=BlockStateParser.serialize(state);allowed.add(fill);
            }else{
                var nativeGroups=new LinkedHashMap<BlockState,BitSet>();
                for(int i=owned.nextClearBit(0);i<4096;i=owned.nextClearBit(i+1))
                    nativeGroups.computeIfAbsent(original.get(i>>>8,i&15,i>>>4&15),key->new BitSet()).set(i);
                nativeGroups.forEach((block,mask)->{
                    String name=BlockStateParser.serialize(block);allowed.add(name);
                    groups.add(new BuildingSectionInputs.Group(name,mask,false));
                });
            }
        }
        var bytes=BuildingSectionInputs.groups(groups,fill);
        return new Prepared(BuildingCacheBlob.hash(bytes),bytes,owned,Set.copyOf(allowed));
    }

    /** Exact uncovered-cell comparison: palette membership alone cannot detect moved native blocks. */
    static boolean nativeMatches(PalettedContainer<BlockState> captured, PalettedContainer<BlockState> live, BitSet managed) {
        if (managed.cardinality() == 4096) return true;
        for (int i = managed.nextClearBit(0); i < 4096; i = managed.nextClearBit(i + 1)) {
            int x = i >> 8, y = i & 15, z = (i >> 4) & 15;
            if (captured.get(x, y, z) != live.get(x, y, z)) return false;
        }
        return true;
    }
}
