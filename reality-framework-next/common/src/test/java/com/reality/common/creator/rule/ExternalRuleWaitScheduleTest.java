package com.reality.common.creator.rule;

import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventCombination;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ExternalRuleWaitScheduleTest {
    static ExternalRuleProgressStore.Catalog waiting(UUID player,ExternalRule rule,long due){return new ExternalRuleProgressStore.Catalog(2,player,List.of(new ExternalRuleProgressStore.Entry(rule.id(),rule.generation(),new CanvasEventCombination.State(0,0,null,1,"event"),"WAITING",new ExternalRuleProgressStore.Wait(due,3))));}
    @Test void budgetIsFairAndOfflinePlayersAreRemovedWithoutPollingFiles(){
        var r=ExternalRuleProgressStoreTest.delayed(1);var rules=Map.of(r.id(),r);var schedule=new ExternalRuleWaitSchedule();var catalogs=new ArrayList<ExternalRuleProgressStore.Catalog>();
        for(int i=0;i<4096;i++){var c=waiting(UUID.randomUUID(),r,10);catalogs.add(c);schedule.sync(c,rules,1);}
        assertEquals(10,schedule.nextWake());assertTrue(schedule.poll(9,32).isEmpty());var seen=new HashSet<ExternalRuleWaitSchedule.Key>();
        for(int tick=10;tick<138;tick++){var batch=schedule.poll(tick,32);assertEquals(32,batch.size());for(var p:batch){assertTrue(seen.add(p.key()));schedule.retry(p.key(),1000);}}
        assertEquals(4096,seen.size());assertEquals(1000,schedule.nextWake());
        for(var c:catalogs)schedule.sync(c,rules,200);assertEquals(1000,schedule.nextWake(),"unrelated changes retain retry/fairness");
        for(var c:catalogs)schedule.forget(c.player());assertEquals(Long.MAX_VALUE,schedule.nextWake());
        schedule.sync(catalogs.getFirst(),rules,1001);assertEquals(1,schedule.poll(1001,32).size(),"login restores original overdue wait");
    }
    @Test void changedOrDisabledGenerationAndUncertainCompletionCannotWake(){
        var r=ExternalRuleProgressStoreTest.delayed(1);var player=UUID.randomUUID();var c=waiting(player,r,10);var schedule=new ExternalRuleWaitSchedule();schedule.sync(c,Map.of(r.id(),r),1);
        schedule.sync(c,Map.of(r.id(),r.enabled(false)),2);assertEquals(Long.MAX_VALUE,schedule.nextWake());
        schedule.sync(c,Map.of(r.id(),r.generation(2)),2);assertTrue(schedule.poll(100,32).isEmpty());
        var s=c.entries().getFirst();var interrupted=new ExternalRuleProgressStore.Catalog(2,player,List.of(new ExternalRuleProgressStore.Entry(r.id(),1,s.state(),"EXECUTING",s.pending())));
        schedule.sync(interrupted,Map.of(r.id(),r),2);assertTrue(schedule.poll(100,32).isEmpty());
    }
}
