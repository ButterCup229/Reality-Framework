package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeBudget;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasItemBudgetStoreTest {
    @TempDir Path temp;
    private static final String MANIFEST="creator-item-budgets.json",DIRECTORY="creator-item-budget-records";
    private static final UUID PLAYER=UUID.randomUUID();
    private static final CanvasTimeBudget BUDGET=new CanvasTimeBudget("fixed","player","tick",10,.25,.5,2,.25,0);
    private static final CanvasEventCombination ACTIONS=new CanvasEventCombination("any",List.of(EventType.ON_USE_AIR),0);
    private static final CanvasTimeBudgetStore.Replacement MOVE=(from,to)->Files.move(from,to,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    private static CanvasTimeBudgetRuntime.Snapshot initial(){return new CanvasTimeBudgetRuntime(UUID.randomUUID(),"generation",BUDGET,ACTIONS,0,null,s->{}).snapshot();}
    private static CanvasTimeBudgetRuntime.Snapshot spend(CanvasTimeBudgetRuntime.Snapshot s){
        var r=new CanvasTimeBudgetRuntime(s.source(),s.generation(),s.budget(),s.actions(),s.activation(),s,next->{});
        long now=s.counters().stream().mapToLong(c->c.state().time()).max().orElse(s.activation())+20;
        var debit=r.immediateDebit(PLAYER,now);assertNotNull(debit);debit.consumeOnly().apply();return r.snapshot();
    }
    private static byte[] bytes(Object value){return com.reality.common.creator.schema.CreatorJson.JSON.toJson(value).getBytes(StandardCharsets.UTF_8);}
    private static Path record(Path data,CanvasTimeBudgetRuntime.Snapshot s)throws Exception{
        return data.resolve(DIRECTORY).resolve(s.source()+"-"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.generation().getBytes(StandardCharsets.UTF_8)))+".json");
    }
    private static void legacy(Path data,List<CanvasTimeBudgetRuntime.Snapshot> rows,int format)throws Exception{
        Files.createDirectories(data);Files.write(data.resolve(MANIFEST),bytes(new CanvasTimeBudgetStore.Catalog(format,rows)));
    }
    private static void marker(Path data,String backup)throws Exception{
        Files.createDirectories(data.resolve(DIRECTORY));
        Files.writeString(data.resolve(MANIFEST),"{\"format\":3,\"records\":\""+DIRECTORY+"\""+(backup==null?"":",\"legacyBackup\":\""+backup+"\"")+"}");
    }

    @Test void absentAndReloadAreReadOnlyAndIdenticalSnapshotDoesNotWrite()throws Exception{
        var data=temp.resolve("fresh");var calls=new AtomicInteger();
        var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,data,(from,to)->{calls.incrementAndGet();MOVE.move(from,to);});
        assertFalse(Files.exists(data));assertTrue(store.catalog().entries().isEmpty());
        var s=initial();store.save(s);assertEquals(2,calls.get());var index=Files.readAllBytes(data.resolve(MANIFEST));
        store.save(s);assertEquals(2,calls.get());assertEquals(s,new CanvasTimeBudgetStore(data,CanvasTimeBudgetStore.Kind.ITEM).find(s.source(),s.generation()));
        assertArrayEquals(index,Files.readAllBytes(data.resolve(MANIFEST)));
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(new String(index,StandardCharsets.UTF_8),CanvasTimeBudgetStore.Catalog.class));
    }

    @Test void changingOneOf128ItemsOnlyWritesItsOwnRecord()throws Exception{
        var written=new ArrayList<Path>();var size=new AtomicLong();
        var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,(from,to)->{written.add(to);size.addAndGet(Files.size(from));MOVE.move(from,to);});
        var rows=new ArrayList<CanvasTimeBudgetRuntime.Snapshot>();
        for(int i=0;i<128;i++){var s=initial();rows.add(s);store.save(s);}
        var fixed=FileTime.fromMillis(1_600_000_000_000L);var before=new LinkedHashMap<Path,byte[]>();
        for(var s:rows){var file=record(temp,s);Files.setLastModifiedTime(file,fixed);before.put(file,Files.readAllBytes(file));}
        Files.setLastModifiedTime(temp.resolve(MANIFEST),fixed);var manifest=Files.readAllBytes(temp.resolve(MANIFEST));
        written.clear();size.set(0);var next=spend(rows.get(0));store.save(next);
        assertEquals(List.of(record(temp,next)),written);assertEquals(bytes(next).length,size.get());
        assertTrue(size.get()*50<bytes(new CanvasTimeBudgetStore.Catalog(2,rows)).length);
        for(int i=1;i<rows.size();i++){var file=record(temp,rows.get(i));assertArrayEquals(before.get(file),Files.readAllBytes(file));assertEquals(fixed,Files.getLastModifiedTime(file));}
        assertArrayEquals(manifest,Files.readAllBytes(temp.resolve(MANIFEST)));assertEquals(fixed,Files.getLastModifiedTime(temp.resolve(MANIFEST)));
        var restored=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE);assertEquals(128,restored.catalog().entries().size());assertEquals(next,restored.find(next.source(),next.generation()));
    }

    @Test void firstMutationOfLegacyKeepsExactBackupAndReloadMergesOnlyChangedRow()throws Exception{
        for(int format:List.of(1,2)){
            var data=temp.resolve("v"+format);var a=initial();var b=initial();
            if(format==1){a=new CanvasTimeBudgetRuntime.Snapshot(1,a.source(),a.generation(),a.activation(),a.budget(),a.actions(),a.counters(),a.progress(),a.pending());b=new CanvasTimeBudgetRuntime.Snapshot(1,b.source(),b.generation(),b.activation(),b.budget(),b.actions(),b.counters(),b.progress(),b.pending());}
            legacy(data,List.of(a,b),format);var original=Files.readAllBytes(data.resolve(MANIFEST));var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,data,MOVE);
            assertFalse(Files.exists(data.resolve(DIRECTORY)));assertArrayEquals(original,Files.readAllBytes(data.resolve(MANIFEST)));
            var next=spend(a);store.save(next);assertArrayEquals(original,Files.readAllBytes(data.resolve("creator-item-budgets.format-"+format+".backup.json")));
            assertFalse(Files.exists(record(data,b)));var restored=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,data,MOVE);
            assertEquals(next,restored.find(a.source(),a.generation()));assertEquals(b,restored.find(b.source(),b.generation()));
            assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(data.resolve(MANIFEST)),CanvasTimeBudgetStore.Catalog.class));
        }
    }

    @Test void failedUpgradeRecordStillReloadsLegacyAndRetryDoesNotReseed()throws Exception{
        var s=spend(initial());legacy(temp,List.of(s),2);var original=Files.readAllBytes(temp.resolve(MANIFEST));var attempts=new AtomicInteger();
        var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,(from,to)->{if(to.getParent().getFileName().toString().equals(DIRECTORY)){attempts.incrementAndGet();throw new AccessDeniedException(to.toString());}MOVE.move(from,to);});
        var next=spend(s);assertThrows(IOException.class,()->store.save(next));assertEquals(4,attempts.get());assertEquals(s,store.find(s.source(),s.generation()));
        assertArrayEquals(original,Files.readAllBytes(temp.resolve("creator-item-budgets.format-2.backup.json")));
        var restored=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE);assertEquals(s,restored.find(s.source(),s.generation()));restored.save(next);
        assertEquals(next,new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE).find(s.source(),s.generation()));
    }

    @Test void failedExistingRecordReplaceKeepsMemoryBytesAndCleansTemporary()throws Exception{
        var s=initial();new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE).save(s);var original=Files.readAllBytes(record(temp,s));
        var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,(from,to)->{throw new IOException("injected record failure");});
        assertThrows(IOException.class,()->store.save(spend(s)));assertEquals(s,store.find(s.source(),s.generation()));assertArrayEquals(original,Files.readAllBytes(record(temp,s)));
        try(var files=Files.list(temp.resolve(DIRECTORY))){assertEquals(1,files.count());}
    }

    @Test void failedMarkerReplaceLeavesOriginalAndCompleteBackup()throws Exception{
        var s=initial();legacy(temp,List.of(s),2);var original=Files.readAllBytes(temp.resolve(MANIFEST));
        var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,(from,to)->{throw new IOException("injected manifest failure");});
        assertThrows(IOException.class,()->store.save(spend(s)));assertArrayEquals(original,Files.readAllBytes(temp.resolve(MANIFEST)));
        assertArrayEquals(original,Files.readAllBytes(temp.resolve("creator-item-budgets.format-2.backup.json")));
        assertEquals(s,new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE).find(s.source(),s.generation()));
    }

    @Test void externalRecordChangesAndLossAreNeverOverwritten()throws Exception{
        var s=initial();var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE);store.save(s);var file=record(temp,s);
        var changed=spend(s);Files.write(file,bytes(changed));assertThrows(IOException.class,()->store.save(changed));assertEquals(s,store.find(s.source(),s.generation()));assertArrayEquals(bytes(changed),Files.readAllBytes(file));
        Files.delete(file);assertThrows(IOException.class,()->store.save(changed));assertFalse(Files.exists(file));
        var unknown=initial();Files.write(record(temp,unknown),bytes(unknown));assertThrows(IOException.class,()->store.save(unknown));
    }

    @Test void manifestChangesOrMissingDirectoryStopSaveAndMissingDirectoryStopsLoad()throws Exception{
        var s=initial();var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE);store.save(s);var file=temp.resolve(MANIFEST);var header=Files.readAllBytes(file);
        Files.writeString(file,"{}");assertThrows(IOException.class,()->store.save(spend(s)));assertEquals("{}",Files.readString(file));
        Files.delete(file);assertThrows(IOException.class,()->store.save(spend(s)));Files.write(file,header);
        Files.delete(record(temp,s));Files.delete(temp.resolve(DIRECTORY));assertThrows(IOException.class,()->new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE));assertThrows(IOException.class,()->store.save(initial()));
    }

    @Test void corruptAndMismatchedRecordsRefuseLoadingWithoutChangingFiles()throws Exception{
        for(String variant:List.of("wrong-name","utf8","oversize","directory","missing-marker")){
            var data=temp.resolve(variant);marker(data,null);var s=initial();var file=record(data,s);
            switch(variant){
                case "wrong-name"->Files.write(data.resolve(DIRECTORY).resolve("unknown.json"),bytes(s));
                case "utf8"->Files.write(file,new byte[]{(byte)0xc3,(byte)0x28});
                case "oversize"->Files.write(file,new byte[CanvasTimeBudgetStore.MAX_BYTES+1]);
                case "directory"->Files.createDirectory(file);
                case "missing-marker"->{Files.write(file,bytes(s));Files.delete(data.resolve(MANIFEST));}
            }
            assertThrows(IOException.class,()->new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,data,MOVE),variant);
        }
    }

    @Test void backupTraversalVersionMismatchAndConflictingBackupAreRejected()throws Exception{
        var escape=temp.resolve("escape");marker(escape,"../outside.json");assertThrows(IOException.class,()->new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,escape,MOVE));
        var data=temp.resolve("mismatch");marker(data,"creator-item-budgets.format-1.backup.json");Files.write(data.resolve("creator-item-budgets.format-1.backup.json"),bytes(new CanvasTimeBudgetStore.Catalog(2,List.of(initial()))));
        var mismatch=data;assertThrows(IOException.class,()->new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,mismatch,MOVE));
        data=temp.resolve("conflict");var s=initial();legacy(data,List.of(s),2);var original=Files.readAllBytes(data.resolve(MANIFEST));var backup=data.resolve("creator-item-budgets.format-2.backup.json");Files.writeString(backup,"foreign bytes");
        var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,data,MOVE);assertThrows(IOException.class,()->store.save(spend(s)));assertEquals("foreign bytes",Files.readString(backup));assertArrayEquals(original,Files.readAllBytes(data.resolve(MANIFEST)));
    }

    @Test void existingGenerationCannotReplaceConfigurationOrActivation()throws Exception{
        var s=initial();var store=new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,temp,MOVE);store.save(s);
        var wrong=new CanvasTimeBudgetRuntime.Snapshot(2,s.source(),s.generation(),1,s.budget(),s.actions(),List.of(),List.of(),List.of());
        assertThrows(IllegalArgumentException.class,()->store.save(wrong));assertEquals(s,store.find(s.source(),s.generation()));
        var data=temp.resolve("legacy");legacy(data,List.of(s),2);new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,data,MOVE).save(spend(s));Files.write(record(data,s),bytes(wrong));assertThrows(IOException.class,()->new CanvasTimeBudgetRecordStore(CanvasTimeBudgetStore.Kind.ITEM,data,MOVE));
    }
}
