package com.reality.core.holder;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;
class VariableChangeJournalTest {
    final List<List<VariableChangeJournal.Change>> events=new ArrayList<>();final VariableId x=VariableId.parse("change:x");
    @BeforeEach void listen(){VariableChangeJournal.listen(events::add);}
    @AfterEach void stop(){VariableChangeJournal.listen(null);}
    @Test void actualBindingChangesOnlyAndIndependentOperations(){var h=SimpleVariableHolder.world();h.set(x,1);h.set(x,1);h.add(x,0);h.set(x,2);h.removeExplicit(x);h.removeExplicit(x);assertEquals(3,events.size());assertNull(events.getFirst().getFirst().before());assertNull(events.getLast().getFirst().after());for(int i=0;i<10000;i++)h.get(x);assertEquals(3,events.size());}
    @Test void nestedCommitIsOneFinalBatchAndRollbackNeverEscapes(){var h=SimpleVariableHolder.world();h.set(x,1);events.clear();try(var outer=VariableChangeJournal.batch()){h.set(x,2);try(var inner=VariableChangeJournal.batch()){h.set(x,3);inner.commit();}assertTrue(events.isEmpty());outer.commit();}assertEquals(1,events.size());assertEquals(1d,events.getFirst().getFirst().before());assertEquals(3d,events.getFirst().getFirst().after());events.clear();try(var aborted=VariableChangeJournal.batch()){h.set(x,4);h.set(x,3);}assertTrue(events.isEmpty());try(var same=VariableChangeJournal.batch()){h.set(x,4);h.set(x,3);same.commit();}assertTrue(events.isEmpty());}
    @Test void modifiersReportEffectiveChangeAndExpiryOnceNotRefresh(){var now=new AtomicLong();var h=SimpleVariableHolder.world();h.clock(now::get);h.set(x,50);events.clear();h.modifiers(List.of(new TemporaryModifier("test:bonus",x.toString(),10,20)));assertEquals(60d,events.getFirst().getFirst().after());h.modifiers(List.of(new TemporaryModifier("test:bonus",x.toString(),10,30)));assertEquals(1,events.size());now.set(30);h.expireModifiers();h.expireModifiers();assertEquals(2,events.size());assertEquals(60d,events.getLast().getFirst().before());assertEquals(50d,events.getLast().getFirst().after());}
    @Test void listenerDoesNotLeakIntoOtherThreads() throws Exception {var t=new Thread(()->SimpleVariableHolder.world().set(x,2));t.start();t.join();assertTrue(events.isEmpty());}
}
