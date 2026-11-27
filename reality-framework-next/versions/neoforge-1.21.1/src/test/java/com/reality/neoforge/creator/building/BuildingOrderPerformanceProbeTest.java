package com.reality.neoforge.creator.building;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in scheduling-kernel comparison, not a game/FPS benchmark. Reads only the
 * section coordinates of an isolated manifest; both paths consume identical rows. */
@EnabledIfEnvironmentVariable(named="RF_BUILDING_ORDER_MANIFEST",matches=".+")
class BuildingOrderPerformanceProbeTest {
    private static volatile long consumed;
    private record Keyed(SectionPos section,int rank,BuildingUpdateOrder.ApplicationKey key){}
    private record Sample(double millis,long allocated){}
    private static List<SectionPos> sort(List<SectionPos> input,Map<SectionPos,Integer> ranks,BuildingUpdateOrder order,boolean keyed){
        if(!keyed||!order.usesApplicationKeys()){
            var rows=new ArrayList<>(input);
            rows.sort((a,b)->{int c=Integer.compare(ranks.get(a),ranks.get(b));return c!=0?c:order.compareApplication(a,b,8,72,8);});
            return rows;
        }
        var rows=new ArrayList<Keyed>(input.size());
        for(var s:input)rows.add(new Keyed(s,ranks.get(s),order.applicationKey(s,8,72,8)));
        rows.sort(Comparator.comparingInt(Keyed::rank).thenComparing(Keyed::key));
        var result=new ArrayList<SectionPos>(input.size());for(var row:rows)result.add(row.section());return result;
    }
    private static long allocated(){return ((com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean()).getThreadAllocatedBytes(Thread.currentThread().threadId());}
    private static Sample measure(List<SectionPos> rows,Map<SectionPos,Integer> ranks,BuildingUpdateOrder order,boolean keyed){
        long alloc=allocated(),start=System.nanoTime();var result=sort(rows,ranks,order,keyed);long elapsed=System.nanoTime()-start,bytes=allocated()-alloc;
        long checksum=0;for(var section:result)checksum=checksum*31+section.asLong();consumed=checksum;return new Sample(elapsed/1e6,bytes);
    }
    private static double median(List<Sample> samples){return samples.stream().mapToDouble(Sample::millis).sorted().skip(samples.size()/2).findFirst().orElseThrow();}
    private static double max(List<Sample> samples){return samples.stream().mapToDouble(Sample::millis).max().orElseThrow();}
    @Test void compareAllDirectionsAndBoundedNearAdmission()throws Exception{
        var manifest=JsonParser.parseString(Files.readString(Path.of(System.getenv("RF_BUILDING_ORDER_MANIFEST")))).getAsJsonObject();
        var input=new ArrayList<SectionPos>();
        for(String pos:manifest.getAsJsonObject("draft").getAsJsonObject("original").keySet()){
            var xyz=pos.split(",");input.add(SectionPos.of(Integer.parseInt(xyz[0]),Integer.parseInt(xyz[1]),Integer.parseInt(xyz[2])));
        }
        Collections.shuffle(input,new Random(78134));var ranks=new HashMap<SectionPos,Integer>();for(var s:input)ranks.put(s,Math.floorMod(s.x(),3));
        for(var order:BuildingUpdateOrder.values()){
            assertEquals(sort(input,ranks,order,false),sort(input,ranks,order,true));
            for(int i=0;i<30;i++){measure(input,ranks,order,false);measure(input,ranks,order,true);}
            var old=new ArrayList<Sample>();var updated=new ArrayList<Sample>();
            for(int i=0;i<21;i++){
                if(i%2==0){old.add(measure(input,ranks,order,false));updated.add(measure(input,ranks,order,true));}
                else{updated.add(measure(input,ranks,order,true));old.add(measure(input,ranks,order,false));}
            }
            System.out.printf(Locale.ROOT,"ORDER_PROBE order=%s sections=%d oldMedianMs=%.4f newMedianMs=%.4f oldMaxMs=%.4f newMaxMs=%.4f oldAllocBytes=%d newAllocBytes=%d checksum=%d%n",
                    order,input.size(),median(old),median(updated),max(old),max(updated),old.getLast().allocated,updated.getLast().allocated,consumed);
        }
        var pending=new BuildingPendingSet();for(int x=100;x<10100;x++)pending.add(SectionPos.of(x,4,0).origin());
        var near=SectionPos.of(3,4,0);pending.add(near.origin());pending.inheritRanks(s->1);
        assertFalse(pending.leadingSections(128).contains(near));assertTrue(pending.leadingSections(128,new BlockPos(8,72,8),BuildingUpdateOrder.NEAR_FIRST).contains(near));
        for(int i=0;i<1000;i++)pending.leadingSections(128,new BlockPos(8,72,8),BuildingUpdateOrder.NEAR_FIRST);
        long alloc=allocated(),start=System.nanoTime();
        for(int i=0;i<2000;i++)consumed=pending.leadingSections(128,new BlockPos(8,72,8),BuildingUpdateOrder.NEAR_FIRST).get(1).asLong();
        System.out.printf(Locale.ROOT,"NEAR_WINDOW_PROBE queued=10001 window=128 iterations=2000 averageMicros=%.3f allocPerPassBytes=%d nearAdmitted=true%n",(System.nanoTime()-start)/2e6,(allocated()-alloc)/2000);
    }
}
