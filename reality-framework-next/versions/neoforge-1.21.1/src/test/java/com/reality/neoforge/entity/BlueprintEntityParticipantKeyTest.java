package com.reality.neoforge.entity;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Pure adapter identity checks; no entity registry, server or game window is created. */
class BlueprintEntityParticipantKeyTest {
    @Test void oneRecipientDoesNotCollapseDifferentParticipantsOrDifferentActualInputs(){
        var entity=UUID.randomUUID();var program=UUID.randomUUID();var target=UUID.randomUUID();
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var keys=new HashSet<BlueprintEntityEvents.ExecutionKey>();
        assertTrue(keys.add(new BlueprintEntityEvents.ExecutionKey(entity,program,target,a,EventType.ON_INTERACT)));
        assertTrue(keys.add(new BlueprintEntityEvents.ExecutionKey(entity,program,target,b,EventType.ON_INTERACT)),"A and B may affect the same recipient independently");
        assertTrue(keys.add(new BlueprintEntityEvents.ExecutionKey(entity,program,target,a,EventType.ON_DAMAGED)),"a different real member of a combination is not recursion of the first input");
        assertFalse(keys.add(new BlueprintEntityEvents.ExecutionKey(entity,program,target,a,EventType.ON_INTERACT)),"repeated same source and actual input retains the recursion guard");
    }

    @Test void automaticSourceIsNotTheAudienceAndBodyIdentityStillSeparatesObjects(){
        var entity=UUID.randomUUID();var program=UUID.randomUUID();var audience=UUID.randomUUID();
        var automatic=new BlueprintEntityEvents.ExecutionKey(entity,program,audience,null,EventType.ON_ENTER_RANGE);
        var personal=new BlueprintEntityEvents.ExecutionKey(entity,program,audience,audience,EventType.ON_ENTER_RANGE);
        assertNotEquals(automatic,personal,"a range recipient is not an invented interaction participant");
        assertNotEquals(automatic,new BlueprintEntityEvents.ExecutionKey(UUID.randomUUID(),program,audience,null,EventType.ON_ENTER_RANGE));
        assertEquals(automatic,new BlueprintEntityEvents.ExecutionKey(entity,program,audience,null,EventType.ON_ENTER_RANGE));
    }
}
