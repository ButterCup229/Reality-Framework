package com.reality.neoforge.client.peek;

import com.reality.neoforge.network.peek.PeekBuildingSections;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.*;

/** Client-thread optical data. Nothing here writes a ClientLevel, block entity or cache used by ordinary players. */
public final class PeekBuildingCache {
    private static final int MAX_VISIBLE=4096;
    private static final Long2ObjectOpenHashMap<PeekBuildingSlice> sections=new Long2ObjectOpenHashMap<>();
    private static final Map<Long,Long> checked=new HashMap<>();
    private static List<Long> interest=List.of(),pending=List.of();
    private static Set<Long> retained=Set.of();
    private static int sequence;
    private static long generation,nextRequest,timeout;
    private static boolean enabled;
    static boolean enabled(){return enabled;}
    static void clear(){
        for(long key:sections.keySet())dirty(key);
        sections.clear();checked.clear();interest=List.of();retained=Set.of();pending=List.of();generation=0;enabled=false;nextRequest=timeout=0;
    }
    static void interest(List<BlockPos> visible,net.minecraft.world.phys.Vec3 eye){
        if(!enabled)return;
        interest=visible.stream().sorted(Comparator.comparingDouble(p->p.distToCenterSqr(eye.x-7.5,eye.y-7.5,eye.z-7.5)))
                .limit(MAX_VISIBLE).map(SectionPos::asLong).toList();
        retained=new HashSet<>(interest);checked.keySet().retainAll(retained);
        var iter=sections.keySet().iterator();while(iter.hasNext()){long key=iter.nextLong();if(!retained.contains(key)){iter.remove();dirty(key);}}
    }
    static void tick(){
        var mc=Minecraft.getInstance();if(!enabled||!PublishedPeek.active()||mc.level==null||mc.getConnection()==null||!mc.getConnection().hasChannel(PeekBuildingSections.Request.TYPE))return;
        long now=mc.level.getGameTime();if(now<nextRequest||!pending.isEmpty()&&now<timeout)return;
        pending=interest.stream().filter(k->!checked.containsKey(k)).limit(PeekBuildingSections.BATCH).toList();
        if(pending.isEmpty())pending=interest.stream().filter(k->now-checked.getOrDefault(k,now)>=200).sorted(Comparator.comparingLong(checked::get)).limit(PeekBuildingSections.BATCH).toList();
        if(pending.isEmpty())return;
        nextRequest=now+5;timeout=now+25;sequence=sequence==Integer.MAX_VALUE?1:sequence+1;
        PacketDistributor.sendToServer(new PeekBuildingSections.Request(PublishedPeek.subscription(),sequence,pending));
    }
    public static void accept(PeekBuildingSections.Reply reply){
        var mc=Minecraft.getInstance();
        if(mc.level==null||!PublishedPeek.hasSource()||!PublishedPeek.subscription().equals(reply.session())||reply.generation()<generation)return;
        if(reply.generation()!=generation){clear();generation=reply.generation();enabled=reply.enabled();PeekRenderer.buildingViewChanged();}
        if(!enabled||reply.sequence()==0||reply.sequence()!=sequence)return;
        for(var row:reply.rows()){
            long key=row.section();if(!pending.contains(key)||!retained.contains(key))continue;
            checked.put(key,mc.level.getGameTime());var before=sections.get(key);int[] after=row.states();
            if(after.length==0){if(before!=null){sections.remove(key);dirty(key);}continue;}
            if(before==null||!before.matches(after)){sections.put(key,PeekBuildingSlice.pack(after));dirty(key);}
        }
        pending=List.of();
    }
    static boolean contains(BlockPos p){return enabled&&sections.containsKey(SectionPos.asLong(p));}
    static BlockState at(BlockPos p){
        if(!enabled)return null;var a=sections.get(SectionPos.asLong(p));if(a==null)return null;
        int id=a.at(((p.getY()&15)<<8)|((p.getZ()&15)<<4)|(p.getX()&15));return id==0?null:Block.stateById(id-1);
    }
    private static void dirty(long key){
        var p=SectionPos.of(key);
        for(int x=-1;x<=1;x++)for(int y=-1;y<=1;y++)for(int z=-1;z<=1;z++)PeekRenderer.sectionDirty(p.x()+x,p.y()+y,p.z()+z);
    }
    private PeekBuildingCache(){}
}
