package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.common.creator.player.PlayerBehaviorTimeTest;
import com.reality.common.creator.rule.ExternalRuleStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ContentApplicationStoreTest {
    @TempDir Path data;
    @Test void boardSwitchWritesOnceAndInvalidBatchChangesNothing()throws Exception{
        var store=new ContentApplicationStore(data);var a=UUID.randomUUID();var b=UUID.randomUUID();
        var first=new ContentApplicationStore.Entry(a,UUID.randomUUID().toString(),"item","太空餐",true,true);
        var second=new ContentApplicationStore.Entry(b,UUID.randomUUID().toString(),"item","太空餐2",true,true);
        store.putAll(List.of(first,second));assertEquals(1,store.revision());
        var offA=new ContentApplicationStore.Entry(a,first.board(),"item",first.name(),true,false);
        var offB=new ContentApplicationStore.Entry(b,second.board(),"item",second.name(),true,false);
        store.putAll(List.of(offA,offB));assertEquals(2,store.revision());
        var saved=new ContentApplicationStore(data);assertEquals(Set.of(a,b),saved.inactive());assertEquals(1,saved.find(a).orElseThrow().generation());assertEquals(1,saved.find(b).orElseThrow().generation());
        String original=java.nio.file.Files.readString(data.resolve("content-applications.json"));
        assertThrows(IllegalArgumentException.class,()->store.putAll(List.of(first,new ContentApplicationStore.Entry(b,first.board(),"item","冲突",true,true))));
        assertEquals(2,store.revision());assertEquals(Set.of(a,b),store.inactive());assertEquals(original,java.nio.file.Files.readString(data.resolve("content-applications.json")));
        store.putAll(List.of(first,second));assertEquals(1,store.find(a).orElseThrow().generation());assertTrue(new ContentApplicationStore(data).inactive().isEmpty());
    }
    @Test void disablingAndWithdrawalPersistWithoutTouchingContentData()throws Exception{
        var id=UUID.randomUUID();String board=UUID.randomUUID().toString();var store=new ContentApplicationStore(data);
        assertTrue(store.active(id));store.put(new ContentApplicationStore.Entry(id,board,"item","物品",true,true));assertTrue(store.active(id));
        store.put(new ContentApplicationStore.Entry(id,board,"item","物品",true,false));assertFalse(store.active(id));assertTrue(store.find(id).orElseThrow().applied());
        store.put(new ContentApplicationStore.Entry(id,board,"item","物品",false,false));var restored=new ContentApplicationStore(data);assertFalse(restored.active(id));assertFalse(restored.find(id).orElseThrow().applied());assertEquals(Set.of(id),restored.inactive());assertEquals(3,restored.revision());
        assertThrows(IllegalArgumentException.class,()->new ContentApplicationStore.Entry(id,board,"item","物品",false,true));
    }
    @Test void withdrawalRemovesAllCompiledBranchesOnlyForThatRule()throws Exception{
        var compiled=ExternalPlayerRuleCompiler.compile(PlayerBehaviorTimeTest.draft(),"behavior");var store=new ExternalRuleStore(data);store.save(compiled.rule(),compiled.view(),compiled.behavior());
        var other=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();store.save(other);store.remove(compiled.rule().id());
        var restored=new ExternalRuleStore(data);assertEquals(List.of(other.id()),restored.catalog().rules().stream().map(r->r.id()).toList());assertTrue(restored.catalog().views().isEmpty());assertTrue(restored.catalog().behaviors().isEmpty());
    }
}
