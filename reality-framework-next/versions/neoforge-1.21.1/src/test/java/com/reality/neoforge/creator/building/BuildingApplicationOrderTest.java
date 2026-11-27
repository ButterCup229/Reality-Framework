package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingApplicationOrderTest {
    @Test void preparedKeysExactlyMatchEveryDirectionIncludingBandAndDistanceTies(){
        var random=new Random(78134);var rows=new ArrayList<SectionPos>();
        for(int i=0;i<600;i++)rows.add(SectionPos.of(random.nextInt(100)-50,random.nextInt(256)-128,random.nextInt(100)-50));
        rows.addAll(List.of(SectionPos.of(-1875000,-128,1874999),SectionPos.of(1874999,127,-1875000),
                SectionPos.of(0,0,0),SectionPos.of(0,1,0),SectionPos.of(1,0,0),SectionPos.of(-1,0,0)));
        for(var origin:List.of(new double[]{8,8,8},new double[]{-0.1,31.99,-16.01},new double[]{30000000,319,-30000000})){
            for(var order:BuildingUpdateOrder.values()){
                var direct=new ArrayList<>(rows);var prepared=new ArrayList<>(rows);
                direct.sort((a,b)->order.compareApplication(a,b,origin[0],origin[1],origin[2]));
                prepared.sort(Comparator.comparing(s->order.applicationKey(s,origin[0],origin[1],origin[2])));
                assertEquals(direct,prepared,order.name());
                var modelDirect=new ArrayList<>(rows);var modelCached=new ArrayList<>(rows);
                modelDirect.sort((a,b)->order.compare(a,b,origin[0],origin[1],origin[2]));
                modelCached.sort((a,b)->order.compareDistances(a,dist(a,origin),b,dist(b,origin)));
                assertEquals(modelDirect,modelCached,"cached mesh distances: "+order);
                var pending=new BuildingPendingSet();for(var s:rows)pending.add(s.origin());
                var blockOrigin=BlockPos.containing(origin[0],origin[1],origin[2]);
                pending.prioritize(blockOrigin,order,s->0);
                direct=new ArrayList<>(new LinkedHashSet<>(rows));direct.sort((a,b)->order.compareApplication(a,b,blockOrigin.getX(),blockOrigin.getY(),blockOrigin.getZ()));
                assertEquals(direct,pending.leadingSections(1000));
            }
        }
    }
    @Test void lateNearbyPreparationBypassesBacklogWithoutLosingPriorityOrOldFront(){
        var pending=new BuildingPendingSet();var origin=new BlockPos(8,72,8);
        for(int x=100;x<5100;x++)pending.add(SectionPos.of(x,4,0).origin());
        pending.prioritize(origin,BuildingUpdateOrder.NEAR_FIRST,s->2);
        var near=SectionPos.of(3,4,0);pending.addSection(near);pending.inheritRanks(s->2);
        var window=pending.leadingSections(128,origin,BuildingUpdateOrder.NEAR_FIRST);
        assertEquals(128,window.size());assertEquals(SectionPos.of(100,4,0),window.getFirst());assertEquals(near,window.get(1));
        assertEquals(5000+4096,pending.size());assertEquals(4096,pending.sectionMask(near).cardinality());
        var changes=new BuildingPendingSet();var edit=SectionPos.of(4000,4,0);changes.add(edit.origin());
        pending.prioritizeChanges(changes,origin);pending.prioritize(origin,BuildingUpdateOrder.NEAR_FIRST,s->s.x()==101?0:2);
        window=pending.leadingSections(128,origin,BuildingUpdateOrder.NEAR_FIRST);
        assertEquals(edit,window.getFirst());assertEquals(SectionPos.of(101,4,0),window.get(1));assertTrue(window.indexOf(near)>1);
        pending.removeSection(near);assertFalse(pending.leadingSections(128,origin,BuildingUpdateOrder.NEAR_FIRST).contains(near));
    }
    @Test void movementFollowsCurrentAnchorAndRemoteWorkKeepsProgressUnderNearArrivals(){
        var pending=new BuildingPendingSet();var remote=new ArrayList<SectionPos>();
        for(int x=1000;x<1200;x++){var s=SectionPos.of(x,4,0);remote.add(s);pending.add(s.origin());}
        for(int tick=0;tick<remote.size();tick++){
            var origin=new BlockPos(tick*16,72,0);var nearby=SectionPos.of(tick,4,0);pending.add(nearby.origin());
            var window=pending.leadingSections(2,origin,BuildingUpdateOrder.NEAR_FIRST);
            assertEquals(remote.get(tick),window.getFirst());assertTrue(window.contains(nearby));
            for(var section:window)pending.removeSection(section);
        }
        assertTrue(pending.isEmpty());
    }
    @Test void nearbyProbesStayBoundedAndDoNotLookUpRankForMissingMembers(){
        var probes=new java.util.concurrent.atomic.AtomicInteger();var ranks=new java.util.concurrent.atomic.AtomicInteger();
        var result=BuildingNearFirstWindow.select(-0.1,-0.1,-0.1,s->{probes.incrementAndGet();return s.equals(SectionPos.of(-4,-1,-1));},s->{ranks.incrementAndGet();return 1;},128);
        assertEquals(343,probes.get());assertEquals(1,ranks.get());assertEquals(List.of(SectionPos.of(-4,-1,-1)),result);
        assertEquals(32,BuildingNearFirstWindow.select(8,8,8,s->true,s->0,128).size());
    }
    @Test void upwardWorkflowKeepsColumnsTogetherWhileDownwardKeepsTheFineFront(){
        var nearLow=SectionPos.of(0,4,0);var nearHigh=SectionPos.of(0,5,0);
        var farLow=SectionPos.of(8,4,0);var farHigh=SectionPos.of(8,5,0);
        var rows=List.of(farLow,nearLow,farHigh,nearHigh);
        assertEquals(List.of(nearHigh,farHigh,nearLow,farLow),ordered(rows,BuildingUpdateOrder.TOP_DOWN));
        assertEquals(List.of(nearLow,nearHigh,farLow,farHigh),ordered(rows,BuildingUpdateOrder.BOTTOM_UP));
        // Rendering keeps the globally highest/lowest candidates, independent of
        // how native lighting was fed in the preparation/application stage.
        assertTrue(BuildingUpdateOrder.TOP_DOWN.compare(farHigh,nearLow,8,72,8)<0);
    }
    @Test void sharedPendingMasksRemainIndependentAndExplicitEditsPrecedeBands(){
        var a=SectionPos.of(-1,4,0);var b=SectionPos.of(20,5,0);var c=SectionPos.of(20,4,0);
        for(var order:BuildingUpdateOrder.values()){
            var pending=new BuildingPendingSet();for(var s:List.of(a,b,c))pending.addSection(s);
            var other=new BuildingPendingSet();other.addAll(pending);var changes=new BuildingPendingSet();changes.add(c.origin());
            pending.prioritizeChanges(changes,BlockPos.ZERO);pending.prioritize(BlockPos.ZERO,order,s->s.equals(b)?0:1);
            assertEquals(c,pending.firstSection());assertEquals(a,other.firstSection());
            assertEquals(12288,other.size());assertEquals(4096,pending.sectionMask(c).cardinality());
        }
    }
    @Test void allWorkflowComparatorsAreTotalAndTransitiveAtNegativeBandBoundaries(){
        var random=new Random(1432);var rows=new ArrayList<SectionPos>();
        for(int i=0;i<300;i++)rows.add(SectionPos.of(random.nextInt(100)-50,random.nextInt(256)-128,random.nextInt(100)-50));
        rows.add(SectionPos.of(-1875000,-128,1874999));rows.add(SectionPos.of(1874999,127,-1875000));
        for(var order:BuildingUpdateOrder.values()){
            var sorted=ordered(rows,order);
            for(int i=0;i<sorted.size();i++)for(int j=i;j<sorted.size();j++){
                var a=sorted.get(i);var b=sorted.get(j);
                assertTrue(order.compareApplication(a,b,8,72,8)<=0);
                assertEquals(-Integer.signum(order.compareApplication(b,a,8,72,8)),Integer.signum(order.compareApplication(a,b,8,72,8)));
                if(!a.equals(b))assertNotEquals(0,order.compareApplication(a,b,8,72,8));
            }
        }
    }
    private static List<SectionPos> ordered(List<SectionPos> input,BuildingUpdateOrder order){
        var result=new ArrayList<>(input);result.sort((a,b)->order.compareApplication(a,b,8,72,8));return result;
    }
    private static double dist(SectionPos s,double[] origin){
        double x=s.x()*16d+8-origin[0],y=s.y()*16d+8-origin[1],z=s.z()*16d+8-origin[2];return x*x+y*y+z*z;
    }
}
