package com.reality.core.creator.player;

import com.reality.core.creator.trigger.CanvasEventProgram;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasPlayerRecipientsTest {
    final UUID id=UUID.fromString("12345678-1234-1234-1234-123456789abc");
    @Test void namesAndUuidAliasesMatchButBlacklistWins(){
        var p=new CanvasPlayerRecipients("named",List.of(" Alice ","alice",id.toString().replace("-","")),List.of());
        assertEquals(2,p.players().size());assertTrue(p.accepts(UUID.randomUUID(),"ALICE"));assertTrue(p.accepts(id,"Bob"));
        assertFalse(p.accepts(UUID.randomUUID(),"Bob"));
        assertFalse(new CanvasPlayerRecipients("named",p.players(),List.of(id.toString())).accepts(id,"Alice"));
        assertFalse(new CanvasPlayerRecipients("all",List.of(),List.of("ALICE")).accepts(id,"Alice"));
    }
    @Test void invalidOrAmbiguousConfigurationNeverBecomesEveryone(){
        for(String name:List.of(""," ","@a","A B","玩家显示名","https://skin"))assertThrows(IllegalArgumentException.class,()->new CanvasPlayerRecipients("named",List.of(name),List.of()));
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerRecipients("named",List.of(),List.of()));
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerRecipients("all",List.of("Alice"),List.of()));
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerRecipients("random",List.of(),List.of()));
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerRecipients("all",List.of(),Collections.nCopies(129,"Alice")));
    }
    @Test void unchangedEventSelectionRetainsLegacyRepresentation(){
        var e=new CanvasEventProgram.Effect("heal",com.reality.core.variable.VariableDomain.PLAYER,null,2,0);
        assertEquals(e,e.withRecipients(new CanvasPlayerRecipients("event",List.of(),List.of())));
        assertFalse(e.toString().contains("recipients"));
        assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram.Effect("add",com.reality.core.variable.VariableDomain.WORLD,"test:x",1,0).withRecipients(new CanvasPlayerRecipients("all",List.of(),List.of())));
    }
}
