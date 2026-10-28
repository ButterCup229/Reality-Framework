package com.reality.neoforge.client.refresh;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** Bounded event-driven scans; no world scan per frame and no eager list of all block positions. */
public final class BlockLightScanQueue {
    private static final class Job {final Set<ResourceLocation> types=new HashSet<>();int cursor;boolean repeat;}
    private final Map<SectionPos,Job> jobs=new LinkedHashMap<>();
    public void enqueue(SectionPos section,Set<ResourceLocation> types){
        if(types.isEmpty())return;var job=jobs.computeIfAbsent(section,k->new Job());
        // Coalesce a later repeat; restarting immediately would starve all later cells/sections
        // when frequent light packets arrive during a large visual update.
        job.types.addAll(types);if(job.cursor>0)job.repeat=true;
    }
    public int drain(int budget,Predicate<SectionPos> loaded,BiConsumer<BlockPos,Set<ResourceLocation>> visit){
        int count=0;var iterator=jobs.entrySet().iterator();var pos=new BlockPos.MutableBlockPos();var repeats=new LinkedHashMap<SectionPos,Job>();
        while(iterator.hasNext()&&count<budget){var entry=iterator.next();var s=entry.getKey();var job=entry.getValue();
            if(!loaded.test(s)){iterator.remove();continue;}
            while(job.cursor<4096&&count<budget){int i=job.cursor++;pos.set(s.minBlockX()+(i&15),s.minBlockY()+((i>>8)&15),s.minBlockZ()+((i>>4)&15));visit.accept(pos,job.types);count++;}
            if(job.cursor==4096){iterator.remove();if(job.repeat){job.repeat=false;job.cursor=0;repeats.put(s,job);}}
        }
        jobs.putAll(repeats);return count;
    }
    public void unload(int x,int z){jobs.keySet().removeIf(s->s.x()==x&&s.z()==z);}
    public int size(){return jobs.size();}
    public void clear(){jobs.clear();}
}
