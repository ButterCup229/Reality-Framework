package com.reality.neoforge.client.peek;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeekCacheRecencyTest {
    @Test void revisitingOldGeometryProtectsItAheadOfMoreRecentlyCreatedButUnusedGeometry(){
        var costs=new LinkedHashMap<String,Long>();
        costs.put("old-but-revisited",40L);costs.put("new-but-abandoned",40L);costs.put("visible",20L);
        var history=new PeekCacheRecency<String>();
        history.viewed("old-but-revisited");history.viewed("new-but-abandoned");
        history.viewed(List.of("old-but-revisited","not-built"),costs.keySet());
        var result=PeekCacheAdmission.plan(costs,Set.of("visible"),"incoming",40,100,10,history.priorities());
        assertTrue(result.accepted());assertEquals(List.of("new-but-abandoned"),result.evictions());
        assertFalse(history.priorities().containsKey("not-built"));
        assertEquals(List.of("old-but-revisited","new-but-abandoned","visible"),new ArrayList<>(costs.keySet()));
    }
    @Test void unusedSpeculationGoesBeforeAnyActuallyViewedHiddenGeometry(){
        var costs=new LinkedHashMap<String,Long>();
        costs.put("viewed",40L);costs.put("speculative",40L);costs.put("visible",20L);
        var history=new PeekCacheRecency<String>();history.viewed("viewed");history.viewed("visible");
        var result=PeekCacheAdmission.plan(costs,Set.of("visible"),"incoming",40,100,10,history.priorities());
        assertEquals(List.of("speculative"),result.evictions());
    }
    @Test void currentViewProtectionOutranksRecencyAndFailedAdmissionChangesNothing(){
        var costs=new LinkedHashMap<String,Long>();costs.put("visible",60L);costs.put("hidden",40L);
        var history=new PeekCacheRecency<String>();history.viewed("hidden");
        assertEquals(List.of("hidden"),PeekCacheAdmission.plan(costs,Set.of("visible"),"incoming",40,100,10,history.priorities()).evictions());
        var result=PeekCacheAdmission.plan(costs,Set.of("visible"),"incoming",41,100,10,history.priorities());
        assertFalse(result.accepted());assertTrue(result.evictions().isEmpty());
        assertEquals(100,costs.values().stream().mapToLong(Long::longValue).sum());
    }
    @Test void removedOrInvalidatedWorldCannotKeepRecencyEntries(){
        var history=new PeekCacheRecency<String>();history.viewed("a");history.viewed("b");
        history.remove("a");assertEquals(Set.of("b"),history.priorities().keySet());
        history.clear();assertTrue(history.priorities().isEmpty());
    }
    @Test void alternatingThreeViewsReusesTheirWorkingSetWithExpandedBudget(){
        // 3 views * 600 resident sections * 100 KiB ~= 176 MiB. No real terrain or GL needed.
        // Replay left/center/right/center/left to expose churn, not just a one-time admission.
        assertEquals(1800,walk(PeekWarmup.VIEW_MAX_BYTES));
        assertTrue(walk(128L*1024*1024)>1800,"The same working set must demonstrate pressure under the old limit");
        assertTrue(1800L*100*1024<PeekWarmup.MAX_BYTES,"Warmup can hold this working set too");
        assertTrue(PeekWarmup.MAX_BYTES<PeekWarmup.VIEW_MAX_BYTES,"Reserve space for visible misses");
    }
    private static int walk(long limit){
        var costs=new LinkedHashMap<Integer,Long>();var history=new PeekCacheRecency<Integer>();
        int builds=0;
        for(int view:new int[]{0,1,2,1,0,1,2,1,0}){
            var visible=new LinkedHashSet<Integer>();
            for(int i=0;i<600;i++)visible.add(view*600+i);
            history.viewed(visible,costs.keySet());
            for(int key:visible){
                if(costs.containsKey(key))continue;
                var result=PeekCacheAdmission.plan(costs,visible,key,100L*1024,limit,PeekWarmup.VIEW_MAX_SECTIONS,history.priorities());
                assertTrue(result.accepted());
                for(int victim:result.evictions()){costs.remove(victim);history.remove(victim);}
                costs.put(key,100L*1024);history.viewed(key);builds++;
            }
        }
        return builds;
    }
}
