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
