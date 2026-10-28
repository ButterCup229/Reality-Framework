package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeBudget;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasTimeBudgetRecordStoreTest {
    @TempDir Path temp;
    static CanvasTimeBudgetRuntime.Snapshot row(UUID source,String generation){
        return new CanvasTimeBudgetRuntime(source,generation,new CanvasTimeBudget("fixed","shared","tick",20,1,1,1,1,0),
                new CanvasEventCombination("any",List.of(EventType.ON_INTERACT),0),0,null,s->{}).snapshot();
    }
    @Test void sameSourceAndGenerationHaveCompletelySeparateItemAndRuleLedgers()throws Exception{
        var s=row(UUID.randomUUID(),"generation");
        var rules=new CanvasTimeBudgetStore(temp);var items=new CanvasTimeBudgetStore(temp,CanvasTimeBudgetStore.Kind.ITEM);rules.save(s);
        assertTrue(items.catalog().entries().isEmpty());items.save(s);
        var r=new CanvasTimeBudgetRuntime(s.source(),s.generation(),s.budget(),s.actions(),0,s,n->{});r.immediateDebit(UUID.randomUUID(),20).consumeOnly().apply();rules.save(r.snapshot());
        assertEquals(s,new CanvasTimeBudgetStore(temp,CanvasTimeBudgetStore.Kind.ITEM).find(s.source(),s.generation()));
        assertEquals(r.snapshot(),new CanvasTimeBudgetStore(temp).find(s.source(),s.generation()));
        try(var a=Files.list(temp.resolve("creator-rule-budget-records"));var b=Files.list(temp.resolve("creator-item-budget-records"))){assertEquals(1,a.count());assertEquals(1,b.count());}
    }
    @Test void eachKindWritesOnlyTheChangedGenerationAndMarkerDoesNotGrow()throws Exception{
        for(var kind:CanvasTimeBudgetStore.Kind.values()){
            var data=temp.resolve(kind.name());var targets=new ArrayList<Path>();
            var store=new CanvasTimeBudgetStore(data,kind,(from,to)->{targets.add(to);Files.move(from,to,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);});
            var source=UUID.randomUUID();for(int i=0;i<64;i++)store.save(row(source,"generation-"+i));
            var marker=data.resolve(kind.fileStem()+".json");var bytes=Files.readAllBytes(marker);var modified=Files.getLastModifiedTime(marker);targets.clear();
            var before=store.find(source,"generation-32");var r=new CanvasTimeBudgetRuntime(source,before.generation(),before.budget(),before.actions(),0,before,n->{});r.immediateDebit(UUID.randomUUID(),20).consumeOnly().apply();store.save(r.snapshot());
            assertEquals(1,targets.size());assertEquals(kind.fileStem().replaceFirst("s$","")+"-records",targets.getFirst().getParent().getFileName().toString());
            assertArrayEquals(bytes,Files.readAllBytes(marker));assertEquals(modified,Files.getLastModifiedTime(marker));
            var restored=new CanvasTimeBudgetStore(data,kind);assertEquals(64,restored.catalog().entries().size());assertEquals(r.snapshot(),restored.find(source,"generation-32"));
        }
    }
    @Test void ruleFormatTwoUpgradeRetainsOriginalBytesAndUntouchedGeneration()throws Exception{
        var a=row(UUID.randomUUID(),"a");var b=row(UUID.randomUUID(),"b");var file=temp.resolve("creator-rule-budgets.json");
        var original=(" \n"+com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasTimeBudgetStore.Catalog(2,List.of(a,b)))+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);Files.write(file,original);
        var store=new CanvasTimeBudgetStore(temp);assertArrayEquals(original,Files.readAllBytes(file));assertFalse(Files.exists(temp.resolve("creator-rule-budget-records")));
        var r=new CanvasTimeBudgetRuntime(a.source(),a.generation(),a.budget(),a.actions(),0,a,s->{});r.immediateDebit(UUID.randomUUID(),20).consumeOnly().apply();store.save(r.snapshot());
        assertArrayEquals(original,Files.readAllBytes(temp.resolve("creator-rule-budgets.format-2.backup.json")));
        var restored=new CanvasTimeBudgetStore(temp);assertEquals(r.snapshot(),restored.find(a.source(),a.generation()));assertEquals(b,restored.find(b.source(),b.generation()));
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),CanvasTimeBudgetStore.Catalog.class));
    }
    @Test void ruleManifestCannotRedirectToItemRecordsOrUseTheirBackup()throws Exception{
        new CanvasTimeBudgetStore(temp,CanvasTimeBudgetStore.Kind.ITEM).save(row(UUID.randomUUID(),"item"));
        var rule=temp.resolve("creator-rule-budgets.json");
        Files.writeString(rule,"{\"format\":3,\"records\":\"creator-item-budget-records\"}");assertThrows(IOException.class,()->new CanvasTimeBudgetStore(temp));
        Files.writeString(rule,"{\"format\":3,\"records\":\"creator-rule-budget-records\",\"legacyBackup\":\"creator-item-budgets.format-2.backup.json\"}");assertThrows(IOException.class,()->new CanvasTimeBudgetStore(temp));
        assertEquals(1,new CanvasTimeBudgetStore(temp,CanvasTimeBudgetStore.Kind.ITEM).catalog().entries().size());
    }
}
