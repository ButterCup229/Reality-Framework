package com.reality.neoforge.client.refresh;

import com.reality.neoforge.network.creator.*;
import com.reality.neoforge.creator.building.BuildingUpdateOrder;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap;

/** Client-thread scheduling metadata, bounded independently from decoded content.
 * Hints never prove a cached block state or alter validation/cancellation. */
public final class ClientBuildingSchedule {
    static final int LIMIT=65536;
    // The wire key is the packed native section position. Keep insertion order for eviction.
    private static final Long2IntLinkedOpenHashMap ranks=new Long2IntLinkedOpenHashMap();
    static { ranks.defaultReturnValue(Integer.MIN_VALUE); }
    private static final Map<Long,Set<SectionPos>> columns=new HashMap<>();
    private static final it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap darkSky = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();
    public static int skyProof(long section){return darkSky.get(section);}
    public static boolean hasSkyProofs(){return !darkSky.isEmpty();}
    private static ResourceLocation dimension;
    private static Object world,connection;
    private static long version,revision,ticks,nextSend;
    private static BuildingUpdateOrder sent;
    private ClientBuildingSchedule(){}
    public static long revision(){return revision;}
    public static boolean active(){return version>0;}
    public static int rank(SectionPos section){return ranks.getOrDefault(section.asLong(),BuildingLayerPriorityPayload.LAST);}
    static boolean updateRank(long section,int rank){return ranks.put(section,rank)!=rank;}
    public static void tick(){
        var mc=Minecraft.getInstance();ticks++;
        if(connection!=mc.getConnection()){clear();connection=mc.getConnection();}
        if(world!=mc.level){resetRanks();world=mc.level;sent=null;}
        if(mc.level==null||mc.getConnection()==null||!mc.getConnection().hasChannel(BuildingOrderRequest.TYPE))return;
        var order=ClientRenderConfig.buildingOrder();
        if(sent!=order&&ticks>=nextSend){PacketDistributor.sendToServer(new BuildingOrderRequest(order));sent=order;nextSend=ticks+20;revision++;}
    }
    public static void receive(BuildingPriorityPayload p){
        receive(new BuildingLayerPriorityPayload(p.dimension(),p.version(),p.entries().stream().map(e->new BuildingLayerPriorityPayload.Entry(e.section(),e.rank()==BuildingPriorityPayload.LAST?BuildingLayerPriorityPayload.LAST:e.rank())).toList()));
    }
    public static void receive(BuildingLayerPriorityPayload p){receive(p,null);}
    public static void receive(BuildingLayerPriorityPayload p,byte[] proofs){
        var mc=Minecraft.getInstance();if(mc.level==null||!mc.level.dimension().location().equals(p.dimension()))return;
        if(connection!=mc.getConnection()){clear();connection=mc.getConnection();}
        if(world!=mc.level){resetRanks();world=mc.level;}
        if(!p.dimension().equals(dimension)||p.version()>version){resetRanks();dimension=p.dimension();version=p.version();}
        if(p.version()<version)return;
        var updated=new ArrayList<SectionPos>();
        int index=0;
        for(var row:p.entries()){
            int proof=proofs==null?0:(proofs[index>>>2]>>>((index&3)*2))&3;
            if(proof==0)darkSky.remove(row.section());else darkSky.put(row.section(),(byte)proof);
            index++;
            var section=SectionPos.of(row.section());boolean changed=updateRank(row.section(),row.rank());
            if(proofs==null || changed)updated.add(section);
            columns.computeIfAbsent(ChunkPos.asLong(section.x(),section.z()),ignored->new HashSet<>()).add(section);
            while(ranks.size()>LIMIT){var evicted=SectionPos.of(ranks.firstLongKey());remove(evicted);updated.add(evicted);}
        }
        if(!updated.isEmpty()){
            revision++;
            BlockVisualRefreshService.getInstance().schedulingUpdated(updated);
        }
    }
    private static void remove(SectionPos section){ranks.remove(section.asLong());darkSky.remove(section.asLong());long key=ChunkPos.asLong(section.x(),section.z());var members=columns.get(key);if(members!=null){members.remove(section);if(members.isEmpty())columns.remove(key);}}
    public static void unload(int x,int z){var members=columns.remove(ChunkPos.asLong(x,z));if(members!=null){for(var s:members){ranks.remove(s.asLong());darkSky.remove(s.asLong());}revision++;BlockVisualRefreshService.getInstance().schedulingUpdated(members);}}
    private static void resetRanks(){ranks.clear();columns.clear();darkSky.clear();dimension=null;version=0;revision++;BlockVisualRefreshService.getInstance().schedulingReset();}
    public static void clear(){resetRanks();world=connection=null;sent=null;ticks=nextSend=0;}
}
