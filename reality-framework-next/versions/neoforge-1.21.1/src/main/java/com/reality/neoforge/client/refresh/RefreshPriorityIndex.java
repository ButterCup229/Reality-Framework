package com.reality.neoforge.client.refresh;

import com.reality.neoforge.creator.building.BuildingUpdateOrder;
import net.minecraft.core.SectionPos;
import java.util.*;
import java.util.function.ToIntFunction;

/** Live membership shared by all four workflows. Height fronts are immediately
 * indexed; distance fronts migrate in bounded pieces when the camera moves.
 * Neither index owns a world task or changes its version, readiness or lifetime. */
final class RefreshPriorityIndex {
    static final int REINDEX_PER_TICK=512;
    private static final class Member {
        final int rank;
        long epoch;
        Member(int rank,long epoch){this.rank=rank;this.epoch=epoch;}
    }
    private final LinkedHashMap<SectionPos,Member> members=new LinkedHashMap<>();
    private final TreeMap<Integer,LinkedHashSet<SectionPos>> groups=new TreeMap<>();
    private final BandIndex heights=new BandIndex(SectionPos::y);
    private BandIndex distances,rebuilding;
    private Focus focus,rebuildingFocus;
    private long epoch,visits,lastRebuild;
    private int remaining,lastIndexed;

    /** Section-sized bands make the frontier stable within one neighborhood.
     * Selection inside the bounded candidate window still uses the actual eye. */
    private record Focus(int x,int y,int z) {
        static Focus of(SectionRefreshOrder.View view){return new Focus(
                (int)Math.floor(view.x()/16),(int)Math.floor(view.y()/16),(int)Math.floor(view.z()/16));}
        int band(SectionPos section){
            double dx=(double)section.x()-x,dy=(double)section.y()-y,dz=(double)section.z()-z;
            return (int)Math.floor(Math.sqrt(dx*dx+dy*dy+dz*dz));
        }
    }
    private static final class BandIndex {
        final ToIntFunction<SectionPos> coordinate;
        final TreeMap<Integer,TreeMap<Integer,LinkedHashSet<SectionPos>>> ranks=new TreeMap<>();
        BandIndex(ToIntFunction<SectionPos> coordinate){this.coordinate=coordinate;}
        void put(SectionPos section,int rank){ranks.computeIfAbsent(rank,k->new TreeMap<>())
                .computeIfAbsent(coordinate.applyAsInt(section),k->new LinkedHashSet<>()).add(section);}
        void remove(SectionPos section,int rank){
            var bands=ranks.get(rank);if(bands==null)return;
            int band=coordinate.applyAsInt(section);var entries=bands.get(band);if(entries==null)return;
            entries.remove(section);if(entries.isEmpty())bands.remove(band);if(bands.isEmpty())ranks.remove(rank);
        }
        void rotate(SectionPos section,int rank){
            var bands=ranks.get(rank);if(bands==null)return;
            var entries=bands.get(coordinate.applyAsInt(section));
            if(entries!=null)entries.addLast(section);
        }
        List<SectionPos> leading(int limit,boolean reverse){
            if(limit<=0)return List.of();var result=new ArrayList<SectionPos>(limit);
            for(var bands:ranks.values())for(var entries:(reverse?bands.descendingMap():bands).values())
                for(var section:entries){result.add(section);if(result.size()==limit)return result;}
            return result;
        }
    }
    void put(SectionPos section,int rank){
        var existing=members.get(section);if(existing!=null&&existing.rank==rank)return;
        if(existing!=null)remove(section);
        members.put(section,new Member(rank,epoch));
        groups.computeIfAbsent(rank,k->new LinkedHashSet<>()).add(section);heights.put(section,rank);
        if(distances!=null)distances.put(section,rank);
        if(rebuilding!=null)rebuilding.put(section,rank);
    }
    void remove(SectionPos section){
        var member=members.remove(section);if(member==null)return;int rank=member.rank;
        var group=groups.get(rank);group.remove(section);if(group.isEmpty())groups.remove(rank);
        heights.remove(section,rank);if(distances!=null)distances.remove(section,rank);
        if(rebuilding!=null){if(member.epoch==epoch)rebuilding.remove(section,rank);else remaining--;}
    }
    List<SectionPos> leading(int limit){
        if(limit<=0)return List.of();var result=new ArrayList<SectionPos>(limit);
        for(var group:groups.values())for(var section:group){result.add(section);if(result.size()==limit)return result;}
        return result;
    }
    List<SectionPos> leading(int limit,SectionRefreshOrder.View view){
        lastIndexed=0;
        return switch(view.order()){
            case TOP_DOWN -> heights.leading(limit,true);
            case BOTTOM_UP -> heights.leading(limit,false);
            case NEAR_FIRST,FAR_FIRST -> {
                advanceDistance(Focus.of(view));
                yield distances==null?leading(limit):distances.leading(limit,view.order()==BuildingUpdateOrder.FAR_FIRST);
            }
        };
    }
    private void advanceDistance(Focus desired){
        visits++;
        // Coalesce motion while a migration is in progress: restarting it on
        // every movement packet would prevent the new frontier from ever landing.
        if(rebuilding==null&&!desired.equals(focus)&&(distances==null||visits-lastRebuild>=10)){
            rebuildingFocus=desired;rebuilding=new BandIndex(desired::band);
            remaining=members.size();epoch++;lastRebuild=visits;
        }
        if(rebuilding==null)return;
        int budget=Math.min(REINDEX_PER_TICK,members.size());
        for(int i=0;i<budget&&remaining>0;i++){
            var section=members.sequencedKeySet().getFirst();var member=members.get(section);
            if(member.epoch!=epoch){rebuilding.put(section,member.rank);member.epoch=epoch;remaining--;lastIndexed++;}
            members.putLast(section,member);
        }
        if(remaining==0){distances=rebuilding;focus=rebuildingFocus;rebuilding=null;rebuildingFocus=null;}
    }
    void rotate(Collection<SectionPos> scanned){
        for(var section:scanned){var member=members.get(section);if(member==null)continue;
            int rank=member.rank;groups.get(rank).addLast(section);
            heights.rotate(section,rank);if(distances!=null)distances.rotate(section,rank);
            if(rebuilding!=null&&member.epoch==epoch)rebuilding.rotate(section,rank);
        }
    }
    void clear(){members.clear();groups.clear();heights.ranks.clear();distances=rebuilding=null;focus=rebuildingFocus=null;remaining=lastIndexed=0;epoch=visits=lastRebuild=0;}
    int size(){return members.size();}
    boolean prioritized(){return !groups.isEmpty()&&groups.firstKey()<com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST;}
    record IndexWork(int indexed,int remaining){}
    IndexWork indexWork(){return new IndexWork(lastIndexed,remaining);}
}
