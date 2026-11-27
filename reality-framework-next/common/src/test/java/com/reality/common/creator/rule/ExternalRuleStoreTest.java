package com.reality.common.creator.rule;

import com.reality.common.creator.authoring.ExternalJavaScriptCompilerTest;
import com.reality.common.creator.authoring.ExternalPlayerViewCompiler;
import com.reality.common.creator.authoring.ExternalPlayerViewCompilerTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRuleStoreTest {
    @TempDir Path temp;
    @Test void batchSwitchPersistsAllPartsAndKeepsUnrelatedRules()throws Exception{
        var mixed=com.reality.common.creator.authoring.ExternalPlayerRuleCompiler.compile(com.reality.common.creator.player.PlayerBehaviorTimeTest.draft(),"behavior");
        var other=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();
        var store=new ExternalRuleStore(temp);store.save(mixed.rule(),mixed.view(),mixed.behavior());store.save(other);
        var before=store.catalog();var id=mixed.rule().id();
        store.setEnabled(java.util.Map.of(id,false));var restored=new ExternalRuleStore(temp).catalog();
        assertEquals(before.revision()+1,restored.revision());assertTrue(restored.rules().stream().filter(r->r.id().equals(id)).noneMatch(r->r.enabled()));
        assertTrue(restored.views().stream().filter(r->r.id().equals(id)).noneMatch(r->r.enabled()));assertTrue(restored.behaviors().stream().filter(r->r.id().equals(id)).noneMatch(r->r.enabled()));
        assertEquals(before.rules().stream().filter(r->r.id().equals(other.id())).toList(),restored.rules().stream().filter(r->r.id().equals(other.id())).toList());
        store.setEnabled(java.util.Map.of(id,false));assertEquals(restored,store.catalog());
        assertThrows(IllegalArgumentException.class,()->store.setEnabled(java.util.Map.of(id,true,java.util.UUID.randomUUID(),false)));assertEquals(restored,store.catalog());
        var locked=new ExternalRuleStore(temp,(source,target,options)->{throw new AccessDeniedException(target.toString());});
        assertThrows(AccessDeniedException.class,()->locked.setEnabled(java.util.Map.of(id,true,other.id(),false)));assertEquals(restored,locked.catalog());assertEquals(restored,new ExternalRuleStore(temp).catalog());
    }
    @Test void realtimeDisplayWindowRequiresV14AndUpgradeBacksUpUnchangedV13()throws Exception{
        var view=ExternalPlayerViewCompiler.compile(ExternalPlayerViewCompilerTest.windowDocument(),"sight").view();
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(13,0,java.util.List.of(),java.util.List.of(view)));
        var oldView=ExternalPlayerViewCompiler.compile(ExternalPlayerViewCompilerTest.document(),"sight").view();
        var file=temp.resolve("external-rules.json");String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ExternalRuleStore.Catalog(13,3,java.util.List.of(),java.util.List.of(oldView)));Files.writeString(file,original);
        var store=new ExternalRuleStore(temp);assertEquals(original,Files.readString(file));store.save(view);
        assertEquals(ExternalRuleStore.FORMAT,new ExternalRuleStore(temp).catalog().format());assertEquals(view,new ExternalRuleStore(temp).catalog().views().getFirst());
        try(var files=Files.list(temp)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
    @Test void transientLockRetriesSamePreparedFileWithoutNewGeneration() throws Exception {
        var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();
        new ExternalRuleStore(temp).save(rule);
        var original=Files.readString(temp.resolve("external-rules.json"));
        var attempts=new java.util.ArrayList<Path>();var content=new java.util.ArrayList<String>();
        var store=new ExternalRuleStore(temp,(source,target,options)->{
            attempts.add(source);content.add(Files.readString(source));
            assertTrue(java.util.List.of(options).contains(StandardCopyOption.ATOMIC_MOVE));
            assertEquals(original,Files.readString(target));
            if(attempts.size()<4)throw new AccessDeniedException(target.toString());
            Files.move(source,target,options);
        });
        store.save(rule.enabled(false));
        assertEquals(4,attempts.size());assertEquals(1,attempts.stream().distinct().count());assertEquals(1,content.stream().distinct().count());
        assertEquals(2,store.catalog().revision());assertEquals(2,store.catalog().rules().getFirst().generation());
        assertFalse(new ExternalRuleStore(temp).catalog().rules().getFirst().enabled());
        try(var files=Files.list(temp)){assertEquals(1,files.count());}
    }
    @Test void persistentLockDoesNotFallBackOrChangeDiskOrMemory() throws Exception {
        var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();new ExternalRuleStore(temp).save(rule);
        var original=Files.readString(temp.resolve("external-rules.json"));var attempts=new java.util.concurrent.atomic.AtomicInteger();
        var store=new ExternalRuleStore(temp,(source,target,options)->{
            attempts.incrementAndGet();assertTrue(java.util.List.of(options).contains(StandardCopyOption.ATOMIC_MOVE));
            throw new AccessDeniedException(target.toString());
        });
        var before=store.catalog();assertThrows(AccessDeniedException.class,()->store.save(rule.enabled(false)));
        assertEquals(4,attempts.get());assertSame(before,store.catalog());assertEquals(original,Files.readString(temp.resolve("external-rules.json")));
        try(var files=Files.list(temp)){assertEquals(1,files.count());}
    }
    @Test void onlyUnsupportedAtomicMoveUsesCompatibilityFallback() throws Exception {
        var attempts=new java.util.ArrayList<Boolean>();
        var store=new ExternalRuleStore(temp,(source,target,options)->{
            boolean atomic=java.util.List.of(options).contains(StandardCopyOption.ATOMIC_MOVE);attempts.add(atomic);
            if(atomic)throw new AtomicMoveNotSupportedException(source.toString(),target.toString(),"test filesystem");
            Files.move(source,target,options);
        });
        store.save(ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule());
        assertEquals(java.util.List.of(true,false),attempts);assertEquals(store.catalog(),new ExternalRuleStore(temp).catalog());
    }
    @Test void unrelatedIoFailureIsNotRetried() throws Exception {
        var attempts=new java.util.concurrent.atomic.AtomicInteger();var expected=new java.io.IOException("disk unavailable");
        var store=new ExternalRuleStore(temp,(source,target,options)->{attempts.incrementAndGet();throw expected;});
        var before=store.catalog();var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();
        assertSame(expected,assertThrows(java.io.IOException.class,()->store.save(rule)));assertEquals(1,attempts.get());assertSame(before,store.catalog());
        try(var files=Files.list(temp)){assertEquals(0,files.count());}
    }
    @Test void interruptedLockRetryStopsWithoutClearingInterrupt() throws Exception {
        var attempts=new java.util.concurrent.atomic.AtomicInteger();
        var store=new ExternalRuleStore(temp,(source,target,options)->{attempts.incrementAndGet();throw new AccessDeniedException(target.toString());});
        var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();
        Thread.currentThread().interrupt();
        try{assertInstanceOf(AccessDeniedException.class,assertThrows(java.io.InterruptedIOException.class,()->store.save(rule)).getCause());assertTrue(Thread.currentThread().isInterrupted());assertEquals(1,attempts.get());}
        finally{Thread.interrupted();}
        assertEquals(0,store.catalog().revision());try(var files=Files.list(temp)){assertEquals(0,files.count());}
    }
    @Test void oldFileReadIsPureAndFirstUpgradePreservesExactBackup() throws Exception {
        var file=temp.resolve("external-rules.json");String original="{\n  \"format\":1, \"revision\":7, \"rules\":[]\n}\n";Files.writeString(file,original);
        var store=new ExternalRuleStore(temp);assertEquals(1,store.catalog().format());assertEquals(original,Files.readString(file));
        try(var files=Files.list(temp)){assertEquals(1,files.count());}
        var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();store.save(rule);
        assertEquals(ExternalRuleStore.FORMAT,store.catalog().format());assertEquals(8,store.catalog().revision());assertEquals(8,store.catalog().rules().getFirst().generation());
        try(var files=Files.list(temp)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
        store.save(rule.enabled(false));assertFalse(new ExternalRuleStore(temp).catalog().rules().getFirst().enabled());
        try(var files=Files.list(temp)){assertEquals(1,files.filter(p->p.toString().endsWith(".backup")).count());}
    }
    @Test void futureSchemaIsNotSilentlyLoadedOrRewritten() throws Exception {
        var file=temp.resolve("external-rules.json");String original="{\"format\":999,\"revision\":1,\"rules\":[]}";Files.writeString(file,original);
        assertThrows(java.io.IOException.class,()->new ExternalRuleStore(temp));assertEquals(original,Files.readString(file));
    }
    @Test void v6MigrationPreservesRulesAndExactBackupWhileAddingView() throws Exception {
        var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();
        var old=new ExternalRuleStore.Catalog(6,12,java.util.List.of(rule));var original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(old);var file=temp.resolve("external-rules.json");Files.writeString(file,original);
        var store=new ExternalRuleStore(temp);assertTrue(store.catalog().views().isEmpty());assertEquals(original,Files.readString(file));
        var view=ExternalPlayerViewCompiler.compile(ExternalPlayerViewCompilerTest.document(),"sight").view();store.save(view);
        var loaded=new ExternalRuleStore(temp).catalog();assertEquals(ExternalRuleStore.FORMAT,loaded.format());assertEquals(13,loaded.revision());assertEquals(java.util.List.of(rule),loaded.rules());assertEquals(java.util.List.of(view),loaded.views());
        try(var files=Files.list(temp)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
    @Test void sameBoardCanReplaceRuleTypeWithoutLeavingOldRuleRunning() throws Exception {
        var store=new ExternalRuleStore(temp);var rule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();store.save(rule);
        var d=ExternalPlayerViewCompilerTest.document();ExternalPlayerViewCompilerTest.board(d).addProperty("id","daily");var view=ExternalPlayerViewCompiler.compile(d,"daily").view();assertEquals(rule.id(),view.id());store.save(view);assertTrue(store.catalog().rules().isEmpty());
        store.save(view.enabled(false));assertFalse(new ExternalRuleStore(temp).catalog().views().getFirst().enabled());
        store.save(rule);assertTrue(store.catalog().views().isEmpty());assertEquals(1,store.catalog().rules().size());
    }
    @Test void malformedSavedPlayerViewIsNotOverwritten() throws Exception {
        var view=ExternalPlayerViewCompiler.compile(ExternalPlayerViewCompilerTest.document(),"sight").view();String invalid=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ExternalRuleStore.Catalog(7,1,java.util.List.of(),java.util.List.of(view))).replace("OBSERVER","ACTOR");
        var file=temp.resolve("external-rules.json");Files.writeString(file,invalid);assertThrows(java.io.IOException.class,()->new ExternalRuleStore(temp));assertEquals(invalid,Files.readString(file));
    }
    @Test void v7ProjectionUpgradePreservesExactSourceBeforeSavingSkin() throws Exception {
        var d=ExternalPlayerViewCompilerTest.document();var view=ExternalPlayerViewCompiler.compile(d,"sight").view();
        String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ExternalRuleStore.Catalog(7,2,java.util.List.of(),java.util.List.of(view)));var file=temp.resolve("external-rules.json");Files.writeString(file,original);
        var store=new ExternalRuleStore(temp);assertEquals(original,Files.readString(file));
        ExternalPlayerViewCompilerTest.node(d,"root").getAsJsonObject("props").addProperty("skinSource","online_random");var skin=ExternalPlayerViewCompiler.compile(d,"sight").view();
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(7,3,java.util.List.of(),java.util.List.of(skin)));
        store.save(skin);assertEquals(skin,new ExternalRuleStore(temp).catalog().views().getFirst());
        try(var files=Files.list(temp)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
    @Test void v8UpgradeKeepsOriginalRulesAndViewsUntilFirstScriptSave() throws Exception {
        var oldRule=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule().generation(17);
        var view=ExternalPlayerViewCompiler.compile(ExternalPlayerViewCompilerTest.document(),"sight").view();
        String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ExternalRuleStore.Catalog(8,17,java.util.List.of(oldRule),java.util.List.of(view)));
        var file=temp.resolve("external-rules.json");Files.writeString(file,original);
        var store=new ExternalRuleStore(temp);
        assertEquals(8,store.catalog().format());assertEquals(original,Files.readString(file));
        assertEquals(oldRule,store.catalog().rules().getFirst());assertEquals(view,store.catalog().views().getFirst());
        try(var files=Files.list(temp)){assertEquals(1,files.count());}
        var scripted=ExternalJavaScriptCompilerTest.rule(ExternalJavaScriptCompilerTest.document());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(8,18,java.util.List.of(scripted)));
        store.save(scripted);
        var loaded=new ExternalRuleStore(temp).catalog();assertEquals(ExternalRuleStore.FORMAT,loaded.format());assertEquals(18,loaded.revision());
        assertEquals(scripted.generation(18),loaded.rules().getFirst());assertEquals(java.util.List.of(view),loaded.views());
        store.save(scripted.enabled(false));
        assertFalse(new ExternalRuleStore(temp).catalog().rules().getFirst().enabled());
        try(var files=Files.list(temp)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
    @Test void oldVersionCannotSmuggleScriptOrOverwriteSourceOnReadFailure() throws Exception {
        var scripted=ExternalJavaScriptCompilerTest.rule(ExternalJavaScriptCompilerTest.document());
        var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new ExternalRuleStore.Catalog(9,1,java.util.List.of(scripted))).getAsJsonObject();
        json.addProperty("format",8);String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(json);
        var file=temp.resolve("external-rules.json");Files.writeString(file,original);
        assertThrows(java.io.IOException.class,()->new ExternalRuleStore(temp));assertEquals(original,Files.readString(file));
        try(var files=Files.list(temp)){assertEquals(1,files.count());}
    }
}
