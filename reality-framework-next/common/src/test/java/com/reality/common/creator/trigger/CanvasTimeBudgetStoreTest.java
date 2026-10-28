package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeBudget;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class CanvasTimeBudgetStoreTest {
    @TempDir Path temp;
    static final UUID SOURCE=UUID.randomUUID(),PLAYER=UUID.randomUUID();
    static final CanvasTimeBudget BUDGET=new CanvasTimeBudget("fixed","player","tick",10,.25,.5,2,.25,0);
    CanvasTimeBudgetRuntime runtime(CanvasTimeBudgetStore store){return new CanvasTimeBudgetRuntime(SOURCE,"generation",BUDGET,new CanvasEventCombination("any",List.of(EventType.ON_INTERACT),0),0,store.find(SOURCE,"generation"),s->{try{store.save(s);}catch(IOException e){throw new UncheckedIOException(e);}});}
    static void input(CanvasTimeBudgetRuntime runtime,long now){runtime.accept(PLAYER,PLAYER,List.of(new CanvasTimeBudgetRuntime.Audience(PLAYER,0)),EventType.ON_INTERACT,now,"input:"+now);}
    Map<String,String> savedFiles()throws IOException{
        var result=new TreeMap<String,String>();try(var files=Files.walk(temp)){
            for(var path:files.filter(Files::isRegularFile).toList())result.put(temp.relativize(path).toString(),Files.getLastModifiedTime(path)+":"+Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
        }return result;
    }
    @Test void absentLoadIsReadOnlyAndCatchupDoesNotReplayActions()throws Exception{
        var store=new CanvasTimeBudgetStore(temp);assertFalse(Files.exists(temp.resolve("creator-rule-budgets.json")));
        var runtime=runtime(store);runtime.checkpoint();input(runtime,1);var files=savedFiles();
        var restored=runtime(new CanvasTimeBudgetStore(temp));assertEquals(2,restored.balance(PLAYER,1_000_000).balance().doubleValue());
        assertTrue(restored.ready(1_000_000).isEmpty());assertEquals(files,savedFiles());
        input(restored,1_000_000);assertEquals(1,restored.ready(1_000_000).size());
        var count=new AtomicInteger();assertTrue(restored.finish(restored.ready(1_000_000).getFirst(),count::incrementAndGet));assertEquals(1,count.get());assertTrue(restored.ready(1_000_001).isEmpty());
        assertEquals(1.75,runtime(new CanvasTimeBudgetStore(temp)).balance(PLAYER,1_000_001).balance().doubleValue());
    }
    @Test void insufficientClicksAndIdleRefillDoNotScheduleAnAutomaticWakeOrSave()throws Exception{
        var r=runtime(new CanvasTimeBudgetStore(temp));r.checkpoint();assertTrue(r.ready(0).isEmpty());assertEquals(Long.MAX_VALUE,r.nextWake());
        input(r,1);assertEquals(Long.MAX_VALUE,r.nextWake());assertTrue(r.ready(1).isEmpty());
        var files=savedFiles();
        for(int tick=2;tick<20;tick++)assertTrue(r.ready(tick).isEmpty());assertEquals(files,savedFiles());
        assertTrue(r.ready(20).isEmpty());input(r,20);assertTrue(r.finish(r.ready(20).getFirst(),()->{}));assertTrue(r.ready(21).isEmpty());assertEquals(Long.MAX_VALUE,r.nextWake());
    }
    @Test void failedReplacementLeavesMemoryAndDiskUnchanged()throws Exception{
        var good=new CanvasTimeBudgetStore(temp);var original=runtime(good);original.checkpoint();var files=savedFiles();var attempts=new AtomicInteger();
        var bad=new CanvasTimeBudgetStore(temp,(from,to)->{attempts.incrementAndGet();throw new AccessDeniedException(to.toString());});var current=runtime(bad);
        assertThrows(UncheckedIOException.class,()->input(current,20));assertEquals(4,attempts.get());assertTrue(current.snapshot().pending().isEmpty());assertEquals(files,savedFiles());
    }
    @Test void outputThenSaveFailureRestoresAnExecutingRecordAndNeverReplays()throws Exception{
        var executing=new AtomicBoolean();var store=new CanvasTimeBudgetStore(temp,(from,to)->{
            if(to.getParent().getFileName().toString().equals("creator-rule-budget-records")){
                var row=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(from),CanvasTimeBudgetRuntime.Snapshot.class);
                if(row.pending().stream().anyMatch(CanvasTimeBudgetRuntime.Pending::executing))executing.set(true);
                else if(executing.get())throw new AccessDeniedException(to.toString());
            }
            Files.move(from,to,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        });
        var runtime=runtime(store);runtime.checkpoint();input(runtime,20);var outputs=new AtomicInteger();
        assertThrows(UncheckedIOException.class,()->runtime.finish(runtime.ready(20).getFirst(),outputs::incrementAndGet));assertEquals(1,outputs.get());
        var restored=runtime(new CanvasTimeBudgetStore(temp));assertTrue(restored.snapshot().pending().getFirst().executing());assertTrue(restored.ready(1000).isEmpty());assertEquals(1,outputs.get());
    }

    @Test void oldCatalogLoadsWithoutWritingAndFirstUpgradeKeepsExactBackup()throws Exception{
        var source=new CanvasTimeBudgetRuntime(SOURCE,"generation",BUDGET,new CanvasEventCombination("any",List.of(EventType.ON_INTERACT),0),0,null,s->{});
        input(source,20);var s=source.snapshot();var old=new CanvasTimeBudgetRuntime.Snapshot(1,s.source(),s.generation(),s.activation(),s.budget(),s.actions(),s.counters(),s.progress(),s.pending());
        var file=temp.resolve("creator-rule-budgets.json");var bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasTimeBudgetStore.Catalog(1,List.of(old))).getBytes(java.nio.charset.StandardCharsets.UTF_8);Files.write(file,bytes);
        var store=new CanvasTimeBudgetStore(temp);var restored=runtime(store);assertArrayEquals(bytes,Files.readAllBytes(file));assertTrue(restored.ready(100).isEmpty());
        restored.checkpoint();assertArrayEquals(bytes,Files.readAllBytes(temp.resolve("creator-rule-budgets.format-1.backup.json")));assertEquals(CanvasTimeBudgetStore.FORMAT,new CanvasTimeBudgetStore(temp).catalog().format());
        assertEquals(old.pending(),store.find(SOURCE,"generation").legacy().pending());
    }
    @Test void malformedFileIsNotReplacedAndSameGenerationCannotResetActivation()throws Exception{
        var file=temp.resolve("creator-rule-budgets.json");Files.writeString(file,"{bad}");assertThrows(IOException.class,()->new CanvasTimeBudgetStore(temp));assertEquals("{bad}",Files.readString(file));
        var data=temp.resolve("valid");var store=new CanvasTimeBudgetStore(data);var r=runtime(store);r.checkpoint();var s=r.snapshot();
        assertThrows(IllegalArgumentException.class,()->store.save(new CanvasTimeBudgetRuntime.Snapshot(s.format(),s.source(),s.generation(),1,s.budget(),s.actions(),List.of(),List.of(),List.of())));
    }
}
