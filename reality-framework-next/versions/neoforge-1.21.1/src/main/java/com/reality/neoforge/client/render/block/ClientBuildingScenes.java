package com.reality.neoforge.client.render.block;

import com.reality.neoforge.network.creator.BuildingSceneLightPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import com.reality.neoforge.creator.building.BuildingPendingSet;
import java.util.*;

/** Sparse relight index, not another renderer. Vanilla/Sodium/Iris mesh the received blocks. */
public final class ClientBuildingScenes {
    private static ClientLevel world;
    private static final Map<Long,BuildingPendingSet> chunks=new HashMap<>();
    private static void current(){var now=Minecraft.getInstance().level;if(now!=world){clear();world=now;}}
    public static void clear(){chunks.clear();world=null;}
    public static void apply(BuildingSceneLightPayload p){
        current();if(world==null||!world.dimension().location().equals(p.dimension()))return;
        for(var entry:p.positions().entrySet()){
            var pos=entry.getKey();long key=ChunkPos.asLong(pos);if(world.getChunkSource().getChunk(pos.getX()>>4,pos.getZ()>>4,false)==null)continue;
            var set=chunks.get(key);
            if((set!=null&&set.contains(pos))!=entry.getValue())
                com.reality.neoforge.client.buildingcache.ClientBuildingCache.nativeOwnershipChanged(p.dimension(),pos);
            if(entry.getValue()){if(set==null)set=chunks.computeIfAbsent(key,k->new BuildingPendingSet());set.add(pos);}
            else if(set!=null){set.remove(pos);if(set.isEmpty())chunks.remove(key);}
            // The preceding native block packets, like cache application, already use
            // ClientLevel.setBlock and update opacity/emission and sky sources. Rechecking
            // every owned cell here repeats that work and delays mesh readiness for seconds.
            // Later server light arrays still repair observer lighting through relight().
        }
    }
    public static void cachedCell(BlockPos pos,boolean managed){
        current();if(world==null)return;
        updateCellOwnership(chunks,pos,managed);
        // Cache application uses ClientLevel.setBlock: LevelChunk already updates sky sources
        // and queues changed opacity/emission. Do not repeat that work for every managed cell.
        // Incoming server light arrays still repair observer light through relight() below.
    }
    static void updateCellOwnership(Map<Long,BuildingPendingSet> ownership,BlockPos pos,boolean managed){
        long key=ChunkPos.asLong(pos);var set=ownership.get(key);
        if(managed)ownership.computeIfAbsent(key,k->new BuildingPendingSet()).add(pos.immutable());
        else if(set!=null){set.remove(pos);if(set.isEmpty())ownership.remove(key);}
    }
    /** Client-thread completion of a full, unchanged cached section. Ownership replaces
     * all 4096 cells, including formerly managed cells absent from the new mask. */
    public static void cachedSection(SectionPos section,BitSet managed){
        current();if(world==null)return;
        replaceSectionOwnership(chunks,section,managed);
    }
    /** Full matching block data may still enter/leave a building. Do no index write
     * when both the pixels and ownership already match; no relight is needed here. */
    public static boolean cachedSectionIfChanged(SectionPos section,BitSet managed){
        current();if(world==null)return false;
        return replaceSectionOwnershipIfChanged(chunks,section,managed);
    }
    static boolean replaceSectionOwnershipIfChanged(Map<Long,BuildingPendingSet> ownership,SectionPos section,BitSet managed){
        if(managed.length()>4096)throw new IllegalArgumentException("Section ownership exceeds 4096 cells");
        var positions=ownership.get(ChunkPos.asLong(section.x(),section.z()));
        if(positions==null?managed.isEmpty():positions.sectionMask(section).equals(managed))return false;
        replaceSectionOwnership(ownership,section,managed);return true;
    }
    /** Ownership for the contiguous portion actually applied this tick. Unvisited
     * cells keep their prior ownership, including when a slice spans several ticks. */
    public static void cachedRange(SectionPos section,BitSet managed,int from,int to){
        current();if(world==null)return;
        replaceRangeOwnership(chunks,section,managed,from,to);
    }
    static void replaceRangeOwnership(Map<Long,BuildingPendingSet> ownership,SectionPos section,BitSet managed,int from,int to){
        if(from<0||to<from||to>4096||managed.length()>4096)throw new IllegalArgumentException("Invalid section ownership range");
        if(from==to)return;
        if(from==0&&to==4096){replaceSectionOwnership(ownership,section,managed);return;}
        var positions=ownership.get(ChunkPos.asLong(section.x(),section.z()));
        var combined=positions==null?new BitSet(4096):positions.sectionMask(section);
        combined.clear(from,to);
        var applied=(BitSet)managed.clone();applied.clear(0,from);applied.clear(to,4096);combined.or(applied);
        replaceSectionOwnership(ownership,section,combined);
    }
    static void replaceSectionOwnership(Map<Long,BuildingPendingSet> ownership,SectionPos section,BitSet managed){
        if(managed.length()>4096)throw new IllegalArgumentException("Section ownership exceeds 4096 cells");
        long column=ChunkPos.asLong(section.x(),section.z());
        var positions=ownership.get(column);
        if(positions==null){
            if(managed.isEmpty())return;
            positions=new BuildingPendingSet();ownership.put(column,positions);
        }
        positions.removeSection(section);
        positions.addSectionMask(section,managed);
        if(positions.isEmpty())ownership.remove(column);
    }
    public static void relight(int x,int z){current();for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){var positions=chunks.get(ChunkPos.asLong(x+dx,z+dz));if(positions!=null)NativeVisualLighting.enqueueAll(positions);}}
    public static void relight(int x,int z,int minLightSection,BitSet affected){
        current();
        visitRepairs(chunks,x,z,minLightSection,affected,NativeVisualLighting::enqueueMask);
    }
    /** Bound the vertical footprint without discarding the horizontal border halo.
     * Both the ownership index and the packet masks remain immutable to the consumer. */
    static void visitRepairs(Map<Long,BuildingPendingSet> ownership,int x,int z,int minLightSection,
            BitSet affected,java.util.function.BiConsumer<SectionPos,BitSet> visit){
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            var positions=ownership.get(ChunkPos.asLong(x+dx,z+dz));if(positions==null)continue;
            for(int bit=affected.nextSetBit(0);bit>=0;bit=affected.nextSetBit(bit+1)){
                var section=SectionPos.of(x+dx,minLightSection+bit,z+dz);
                var mask=positions.sectionMask(section);
                if(!mask.isEmpty())visit.accept(section,mask);
            }
        }
    }
    public static void unload(int x,int z){current();chunks.remove(ChunkPos.asLong(x,z));}
    private ClientBuildingScenes(){}
}
