package com.reality.neoforge.client.state;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class StatusDisplayInterestTest {
    @Test void visibleHudSubscribesOnceWithoutOpeningDetails(){
        var policy=new StatusDisplayInterest();var connection=new Object();var level=new Object();
        assertEquals(List.of(true),policy.update(connection,level,true,true,false).requests());
        for(int i=0;i<500;i++){
            var next=policy.update(connection,level,true,true,false);assertTrue(next.requests().isEmpty());assertFalse(next.clearSnapshot());
        }
        assertTrue(policy.activeFor(connection,level));
    }
    @Test void f1StopsHudInterestButOpenDetailsKeepItAlive(){
        var policy=new StatusDisplayInterest();var connection=new Object();var level=new Object();
        policy.update(connection,level,true,true,false);
        assertTrue(policy.update(connection,level,true,false,true).requests().isEmpty());
        assertEquals(List.of(false),policy.update(connection,level,true,false,false).requests());
        assertFalse(policy.activeFor(connection,level));
        assertTrue(policy.update(connection,level,true,false,false).requests().isEmpty());
        assertEquals(List.of(true),policy.update(connection,level,true,false,true).requests());
        assertTrue(policy.update(connection,level,true,true,false).requests().isEmpty());
    }
    @Test void everyWorldIdentityChangeResetsTheServerDedupeBaseline(){
        var policy=new StatusDisplayInterest();var connection=new Object();var a=new Object();var b=new Object();
        policy.update(connection,a,true,true,false);
        var toB=policy.update(connection,b,true,true,false);assertTrue(toB.clearSnapshot());assertEquals(List.of(false,true),toB.requests());
        assertFalse(policy.activeFor(connection,a));assertTrue(policy.activeFor(connection,b));
        // A fast return (including an empty result) must not wait for the server
        // to sample B before it sends A again. The false edge clears its cache.
        assertEquals(List.of(false,true),policy.update(connection,a,true,true,false).requests());
        assertEquals(List.of(false,true),policy.update(connection,new Object(),true,true,false).requests());
    }
    @Test void temporaryPlayerOrLevelLossUnsubscribesAndThenRestores(){
        var policy=new StatusDisplayInterest();var connection=new Object();var level=new Object();
        policy.update(connection,level,true,true,false);
        assertEquals(List.of(false),policy.update(connection,level,false,true,false).requests());
        assertEquals(List.of(true),policy.update(connection,level,true,true,false).requests());
        assertEquals(List.of(false),policy.update(connection,null,true,true,false).requests());
        assertEquals(List.of(true),policy.update(connection,level,true,true,false).requests());
        assertTrue(policy.update(null,null,false,false,false).requests().isEmpty());
        assertFalse(policy.activeFor(connection,level));
        assertEquals(List.of(false,true),policy.update(connection,level,true,true,false).requests());
    }
    @Test void logoutClearsAllLocalIdentityAndNeverRequestsWithoutAConnection(){
        var policy=new StatusDisplayInterest();var connection=new Object();var level=new Object();
        policy.update(connection,level,true,true,false);policy.clear();
        assertFalse(policy.activeFor(connection,level));
        assertTrue(policy.update(null,null,false,true,true).requests().isEmpty());
        assertEquals(List.of(true),policy.update(new Object(),new Object(),true,true,false).requests());
    }
}
