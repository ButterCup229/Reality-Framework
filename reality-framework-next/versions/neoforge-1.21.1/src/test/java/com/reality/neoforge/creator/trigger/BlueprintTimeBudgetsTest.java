package com.reality.neoforge.creator.trigger;

import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasTimeBudget;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import net.minecraft.nbt.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlueprintTimeBudgetsTest {
    @Test void manyIdleClocksNeverEnumerateSettlementRuntimesOrRewriteNbt(){
        var entries=new ArrayList<BlueprintTimeBudgets.Entry>();for(int i=0;i<128;i++)entries.add(entry("test:idle_"+i));
        var now=new AtomicLong();var stored=new AtomicReference<>(new CompoundTag());var writes=new AtomicInteger();
        var clocks=load(SOURCE,entries,now,stored.get(),tag->{stored.set(tag);writes.incrementAndGet();});int activated=writes.get();var original=stored.get().copy();
        for(int i=1;i<=5000;i++){now.set(i);assertTrue(clocks.ready().isEmpty());}
        assertEquals(0,clocks.pendingPolls());assertEquals(activated,writes.get());assertEquals(original,stored.get());
    }
    @Test void onlyThePendingEntryIsPolledAndOfflineBackoffSleepsThenResumes(){
        var first=entry("test:busy");var entries=new ArrayList<BlueprintTimeBudgets.Entry>();entries.add(first);for(int i=0;i<127;i++)entries.add(entry("test:idle_"+i));
        var now=new AtomicLong();var stored=new AtomicReference<>(new CompoundTag());var clocks=load(SOURCE,entries,now,stored.get(),stored::set);now.set(100);
        var actor=UUID.randomUUID();var runtime=clocks.runtime(first.program().id());assertTrue(runtime.accept(actor,actor,List.of(new CanvasTimeBudgetRuntime.Audience(actor,0)),EventType.ON_INTERACT,100,"real-input"));
        var request=clocks.ready().getFirst();assertEquals(1,clocks.pendingPolls());runtime.defer(request.ticket(),120);
        now.set(101);assertTrue(clocks.ready().isEmpty());long polls=clocks.pendingPolls();assertEquals(2,polls);var before=stored.get().copy();
        for(int i=102;i<120;i++){now.set(i);assertTrue(clocks.ready().isEmpty());}assertEquals(polls,clocks.pendingPolls());assertEquals(before,stored.get());
        now.set(120);var due=clocks.ready();assertEquals(1,due.size());assertTrue(runtime.finish(due.getFirst().ticket(),()->{}));long complete=clocks.pendingPolls();
        for(int i=121;i<=500;i++){now.set(i);assertTrue(clocks.ready().isEmpty());}assertEquals(complete,clocks.pendingPolls());
    }
    @Test void restoredPendingEntriesAreIndexedAndPartialActionsNeverWake(){
        var first=entry("test:restore");var now=new AtomicLong();var stored=new AtomicReference<>(new CompoundTag());var live=load(SOURCE,List.of(first),now,stored.get(),stored::set);now.set(100);var actor=UUID.randomUUID();
        live.runtime(first.program().id()).accept(actor,actor,List.of(new CanvasTimeBudgetRuntime.Audience(actor,0)),EventType.ON_INTERACT,100,"real-input");
        var restored=load(SOURCE,List.of(first),now,stored.get(),stored::set);var pending=restored.ready();assertEquals(1,pending.size());assertEquals(1,restored.pendingPolls());restored.runtime(first.program().id()).finish(pending.getFirst().ticket(),()->{});
        var p=first.program();var combined=new com.reality.core.creator.trigger.CanvasEventProgram(p.owner(),p.event(),p.nodes(),UUID.randomUUID(),null,new CanvasEventCombination("all",List.of(EventType.ON_INTERACT,EventType.ON_BREAK_COMPLETE),0));
        var two=new BlueprintTimeBudgets.Entry(combined,first.binding(),first.audience());var partial=load(SOURCE,List.of(two),now,new CompoundTag(),tag->{});now.set(200);partial.runtime(combined.id()).accept(actor,actor,List.of(new CanvasTimeBudgetRuntime.Audience(actor,0)),EventType.ON_INTERACT,200,"one-step");
        for(int i=200;i<300;i++){now.set(i);assertTrue(partial.ready().isEmpty());}assertEquals(0,partial.pendingPolls());
    }
    @Test void togglingOnlyDisclosureDoesNotResetAnExistingPhysicalClockOrWrite(){
        var old=entry("test:charge");var now=new AtomicLong();var saved=new AtomicReference<>(new CompoundTag());
        var runtime=load(SOURCE,List.of(old),now,saved.get(),saved::set);now.set(90);
        var b=old.binding();var shown=new BlueprintTimeBudgets.Entry(old.program(),new CanvasTimeBudgetBinding(b.enabled(),b.id(),b.name(),b.value(),true),old.audience());
        assertEquals(BlueprintTimeBudgets.signature(old),BlueprintTimeBudgets.signature(shown));
        var copy=load(SOURCE,List.of(shown),now,saved.get(),tag->fail("display toggle must not grant a new clock"));
        assertTrue(copy.hasDisplays());assertFalse(runtime.hasDisplays());assertEquals(.9,copy.read(SELF,VariableId.parse("test:charge"),null,null).orElseThrow());
    }
    private static final UUID SOURCE=UUID.randomUUID();
    private static final StudioDataInput.Subject SELF=new StudioDataInput.Subject(VariableDomain.BLOCK,null);
    private static BlueprintTimeBudgets.Entry entry(String id){
        var node=new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true);
        var program=new CanvasEventProgram(UUID.randomUUID(),EventType.ON_INTERACT,List.of(node),UUID.randomUUID(),null);
        return new BlueprintTimeBudgets.Entry(program,new CanvasTimeBudgetBinding(true,id,"储量",new CanvasTimeBudget("fixed","shared","tick",10,.1,1,2,.5,0)),"none");
    }
    private static BlueprintTimeBudgets load(UUID source,List<BlueprintTimeBudgets.Entry> entries,AtomicLong now,CompoundTag tag,java.util.function.Consumer<CompoundTag> save){
        return new BlueprintTimeBudgets(source,VariableDomain.BLOCK,entries,now.get(),now::get,tag,save);
    }
    @Test void restoresOriginalClockAndReadsDoNotWrite(){
        var e=entry("test:charge");var now=new AtomicLong();var stored=new AtomicReference<>(new CompoundTag());var writes=new AtomicInteger();
        var live=load(SOURCE,List.of(e),now,stored.get(),tag->{stored.set(tag);writes.incrementAndGet();});
        assertEquals(1,writes.get());now.set(95);
        for(int i=0;i<30;i++)assertEquals(.9,live.read(SELF,VariableId.parse(e.binding().id()),null,null).orElseThrow());
        assertEquals(1,writes.get());var reloaded=load(SOURCE,List.of(e),now,stored.get(),tag->fail("reload should not write"));
        assertEquals(.9,reloaded.read(SELF,VariableId.parse(e.binding().id()),null,null).orElseThrow());
        assertEquals(100,reloaded.nextVisualChange(List.of(StudioDataInput.timer(SELF,e.binding().id())),null));
        now.set(10000);assertEquals(2,reloaded.read(SELF,VariableId.parse(e.binding().id()),null,null).orElseThrow());
        assertEquals(Long.MAX_VALUE,reloaded.nextVisualChange(List.of(StudioDataInput.timer(SELF,e.binding().id())),null));
    }
    @Test void nativeBudgetEndpointAndOutputSettlementUseOneRestorableBalance(){
        var e=entry("test:charge");var now=new AtomicLong();var stored=new AtomicReference<>(new CompoundTag());
        var live=load(SOURCE,List.of(e),now,stored.get(),stored::set);var runtime=live.runtime(e.program().id());now.set(100);
        var actor=UUID.randomUUID();runtime.accept(actor,actor,List.of(new CanvasTimeBudgetRuntime.Audience(actor,0)),EventType.ON_INTERACT,100,"interaction");
        assertTrue(runtime.finish(live.ready().getFirst().ticket(),()->live.target(SELF,VariableId.parse("test:charge"),null,null).plan("add",.1).apply()));
        assertEquals(.6,live.read(SELF,VariableId.parse("test:charge"),null,null).orElseThrow());
        var change=live.target(SELF,VariableId.parse("test:charge"),null,null).plan("set",1.5);change.apply();change.restore();
        var reload=load(SOURCE,List.of(e),now,stored.get(),tag->fail("reload should not write"));
        assertEquals(.6,reload.read(SELF,VariableId.parse("test:charge"),null,null).orElseThrow());assertTrue(reload.ready().isEmpty());
    }
    @Test void copiedPhysicalIdentityCannotInheritTheOldClock(){
        var e=entry("test:charge");var now=new AtomicLong();var stored=new AtomicReference<>(new CompoundTag());
        load(SOURCE,List.of(e),now,stored.get(),stored::set);now.set(500);
        var copy=load(UUID.randomUUID(),List.of(e),now,stored.get(),stored::set);
        assertEquals(0,copy.read(SELF,VariableId.parse("test:charge"),null,null).orElseThrow());
    }
    @Test void malformedMetadataCannotBecomeANewCounter(){
        var e=entry("test:charge");var now=new AtomicLong();var stored=new AtomicReference<>(new CompoundTag());load(SOURCE,List.of(e),now,stored.get(),stored::set);
        for(String field:List.of("source","format","rows")){
            var broken=stored.get().copy();broken.putString(field,"broken");assertThrows(IllegalArgumentException.class,()->load(SOURCE,List.of(e),now,broken,tag->fail("must preserve old data")));
            broken.remove(field);assertThrows(IllegalArgumentException.class,()->load(SOURCE,List.of(e),now,broken,tag->fail("must not save")));
        }
        String key=stored.get().getCompound("rows").getAllKeys().iterator().next();
        for(String value:List.of(""," ","null")){var broken=stored.get().copy();broken.getCompound("rows").putString(key,value);assertThrows(RuntimeException.class,()->load(SOURCE,List.of(e),now,broken,tag->fail("must not reset")));}
    }
    @Test void validateAllEntriesBeforeCreatingAnyNewClock(){
        var old=entry("test:old");var now=new AtomicLong();var stored=new AtomicReference<>(new CompoundTag());load(SOURCE,List.of(old),now,stored.get(),stored::set);
        stored.get().getCompound("rows").putString(old.program().id()+":"+BlueprintTimeBudgets.signature(old),"null");
        assertThrows(RuntimeException.class,()->load(SOURCE,List.of(entry("test:new"),old),now,stored.get(),tag->fail("no partial activation")));
    }
}
