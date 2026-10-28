package com.reality.neoforge.client.render.block;

import com.reality.neoforge.network.creator.BuildingSceneLightPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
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
            if(entry.getValue()){if(set==null)set=chunks.computeIfAbsent(key,k->new BuildingPendingSet());set.add(pos);}
            else if(set!=null){set.remove(pos);if(set.isEmpty())chunks.remove(key);}
            // The preceding native block packets, like cache application, already use
            // ClientLevel.setBlock and update opacity/emission and sky sources. Rechecking
            // every owned cell here repeats that work and delays mesh readiness for seconds.
            // Later server light arrays still repair observer lighting through relight().
        }
    }
    public static void cachedCell(BlockPos pos,boolean managed){
        current();if(world==null)return;long key=ChunkPos.asLong(pos);var set=chunks.get(key);
        if(managed)chunks.computeIfAbsent(key,k->new BuildingPendingSet()).add(pos.immutable());else if(set!=null){set.remove(pos);if(set.isEmpty())chunks.remove(key);}
        // Cache application uses ClientLevel.setBlock: LevelChunk already updates sky sources
        // and queues changed opacity/emission. Do not repeat that work for every managed cell.
        // Incoming server light arrays still repair observer light through relight() below.
    }
    public static void relight(int x,int z){current();for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){var positions=chunks.get(ChunkPos.asLong(x+dx,z+dz));if(positions!=null)NativeVisualLighting.enqueueAll(positions);}}
    public static void unload(int x,int z){current();chunks.remove(ChunkPos.asLong(x,z));}
    private ClientBuildingScenes(){}
}
