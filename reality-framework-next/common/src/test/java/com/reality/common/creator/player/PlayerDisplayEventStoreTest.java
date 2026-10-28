package com.reality.common.creator.player;

import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;
import com.reality.common.creator.rule.ExternalPlayerRuleCompilerTest;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.rule.ExternalRule;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlayerDisplayEventStoreTest {
    @TempDir Path root;
    private PlayerDisplayEventStore.Entry entry(UUID player,ExternalRule rule,long expires){return new PlayerDisplayEventStore.Entry(player,rule.id(),rule.generation(),"card",UUID.randomUUID(),expires,2,new CanvasPlayerView.Display("glow",null,"",true,0xff0000,"loaded",32,false));}
    @Test void indexedReadsReloadAndOptimisticRollbackKeepOtherPlayers()throws Exception{
        var s=new PlayerDisplayEventStore(root);assertFalse(Files.exists(root.resolve("player-display-events.json")));
        var rule=ExternalPlayerRuleCompiler.compile(ExternalPlayerRuleCompilerTest.mixed(),"sight").rule();var a=UUID.randomUUID();var b=UUID.randomUUID();var ea=entry(a,rule,10);var eb=entry(b,rule,0);
        s.replace(a,List.of(),List.of(ea));s.replace(b,List.of(),List.of(eb));var bytes=Files.readAllBytes(root.resolve("player-display-events.json"));
        for(int i=0;i<100;i++){assertEquals(List.of(ea),s.player(a));assertFalse(ea.active(10));assertTrue(eb.active(999));}
        assertArrayEquals(bytes,Files.readAllBytes(root.resolve("player-display-events.json")));
        s=new PlayerDisplayEventStore(root);assertEquals(List.of(eb),s.player(b));s.replace(a,List.of(ea),List.of());assertEquals(List.of(eb),s.player(b));
        var current=s;assertThrows(IllegalStateException.class,()->current.replace(b,List.of(),List.of()));assertThrows(IllegalStateException.class,()->current.replace(a,List.of(),List.of(eb)));
        s.retain(Map.of(rule.id(),rule),10);assertEquals(List.of(eb),s.player(b));s.retain(Map.of(rule.id(),rule.enabled(false)),11);assertTrue(s.player(b).isEmpty());
    }
    @Test void corruptOrWrongKindFileIsNotOverwritten()throws Exception{
        var path=root.resolve("player-display-events.json");Files.writeString(path,"{broken");assertThrows(java.io.IOException.class,()->new PlayerDisplayEventStore(root));assertEquals("{broken",Files.readString(path));
        var nested=root.resolve("directory");Files.createDirectories(nested.resolve("player-display-events.json"));assertThrows(java.io.IOException.class,()->new PlayerDisplayEventStore(nested));
    }
    @Test void expiryMaintenanceReclaimsOfflineRecordsAndDoesNotRewriteIdleFile()throws Exception{
        var store=new PlayerDisplayEventStore(root);var rule=ExternalPlayerRuleCompiler.compile(ExternalPlayerRuleCompilerTest.mixed(),"sight").rule();var id=UUID.randomUUID();store.replace(id,List.of(),List.of(entry(id,rule,20)));
        var file=root.resolve("player-display-events.json");var before=Files.getLastModifiedTime(file);store.discardExpired(19);assertEquals(before,Files.getLastModifiedTime(file));assertEquals(1,store.player(id).size());
        store.discardExpired(20);assertTrue(store.player(id).isEmpty());assertTrue(new PlayerDisplayEventStore(root).player(id).isEmpty());
    }
}
