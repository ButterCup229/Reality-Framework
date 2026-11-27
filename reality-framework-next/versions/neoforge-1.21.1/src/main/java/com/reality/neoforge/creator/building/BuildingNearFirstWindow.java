package com.reality.neoforge.creator.building;

import net.minecraft.core.SectionPos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Bridges the delay of global distance-index migration while the observer moves.
 * Only probes existing queue membership (343 lookups), never worlds or chunks.
 * Call on the queue owner's thread. Returned members consume the caller's existing
 * window/budget; the caller must retain its oldest/global progress lanes. */
public final class BuildingNearFirstWindow {
    public static final int LIMIT=32;
    private static final int RADIUS=3;
    private BuildingNearFirstWindow(){}
    private record Candidate(SectionPos section,int rank,BuildingUpdateOrder.ApplicationKey key){}

    /** Repeated windows during one dispatch share the same eye. Only cache coordinates
     * and their geometric order. Read readiness and card priority again on each pass. */
    public static final class Window {
        private double eyeX=Double.NaN,eyeY,eyeZ;
        private final Candidate[] positions=new Candidate[343];
        private final SectionPos[] picked=new SectionPos[LIMIT];
        private final int[] ranks=new int[LIMIT];

        public List<SectionPos> select(double x,double y,double z,Predicate<SectionPos> present,
                                      ToIntFunction<SectionPos> rank,int limit){
            int capacity=Math.min(LIMIT,limit);
            if(capacity<=0)return List.of();
            if(x!=eyeX||y!=eyeY||z!=eyeZ){
                int sx=(int)Math.floor(x/16),sy=(int)Math.floor(y/16),sz=(int)Math.floor(z/16);
                int index=0;
                for(int dx=-RADIUS;dx<=RADIUS;dx++)for(int dy=-RADIUS;dy<=RADIUS;dy++)for(int dz=-RADIUS;dz<=RADIUS;dz++){
                    var section=SectionPos.of(sx+dx,sy+dy,sz+dz);
                    positions[index++]=new Candidate(section,0,BuildingUpdateOrder.NEAR_FIRST.applicationKey(section,x,y,z));
                }
                java.util.Arrays.sort(positions,Comparator.comparing(Candidate::key));
                eyeX=x;eyeY=y;eyeZ=z;
            }
            int size=0;
            for(var position:positions){
                var section=position.section();
                if(!present.test(section))continue;
                int priority=rank.applyAsInt(section);
                // Equal priorities already arrive in the exact geometric order.
                if(size==capacity && priority>=ranks[size-1])continue;
                int index=size==capacity?size-1:size++;
                while(index>0&&ranks[index-1]>priority){
                    ranks[index]=ranks[index-1];picked[index]=picked[index-1];index--;
                }
                ranks[index]=priority;picked[index]=section;
            }
            return List.copyOf(java.util.Arrays.asList(picked).subList(0,size));
        }
    }

    public static List<SectionPos> select(double x,double y,double z,Predicate<SectionPos> present,
                                         ToIntFunction<SectionPos> rank,int limit){
        if(limit<=0)return List.of();
        int sx=(int)Math.floor(x/16),sy=(int)Math.floor(y/16),sz=(int)Math.floor(z/16);
        var candidates=new ArrayList<Candidate>();
        for(int dx=-RADIUS;dx<=RADIUS;dx++)for(int dy=-RADIUS;dy<=RADIUS;dy++)for(int dz=-RADIUS;dz<=RADIUS;dz++){
            var section=SectionPos.of(sx+dx,sy+dy,sz+dz);
            if(present.test(section))candidates.add(new Candidate(section,rank.applyAsInt(section),
                    BuildingUpdateOrder.NEAR_FIRST.applicationKey(section,x,y,z)));
        }
        candidates.sort(Comparator.comparingInt(Candidate::rank).thenComparing(Candidate::key));
        return candidates.stream().limit(Math.min(LIMIT,limit)).map(Candidate::section).toList();
    }
}
