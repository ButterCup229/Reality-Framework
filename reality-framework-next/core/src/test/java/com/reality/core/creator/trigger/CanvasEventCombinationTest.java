package com.reality.core.creator.trigger;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CanvasEventCombinationTest {
    private static final EventType EAT=EventType.ON_EAT_COMPLETE,ATTACK=EventType.ON_DAMAGE,DROP=EventType.ON_DROP;
    @Test void anyFiresForEachRealAcceptedEvent(){var c=new CanvasEventCombination("any",List.of(EAT,ATTACK),0);assertTrue(c.step(EAT,1,"a",null).fire());assertTrue(c.step(ATTACK,2,"b",null).fire());assertFalse(c.step(DROP,3,"c",null).fire());}
    @Test void allAcceptsEveryOrderingAndNeverCountsDuplicatesTwice(){
        for(var order:List.of(List.of(EAT,ATTACK,DROP),List.of(DROP,EAT,ATTACK),List.of(ATTACK,DROP,EAT))){
            var c=new CanvasEventCombination("all",List.of(EAT,ATTACK,DROP),0);var s=c.step(order.get(0),1,"a",null);assertFalse(s.fire());
            s=c.step(order.get(0),2,"a2",s.next());assertFalse(s.fire());s=c.step(order.get(1),3,"b",s.next());assertFalse(s.fire());
            s=c.step(order.get(2),4,"c",s.next());assertTrue(s.fire());assertFalse(c.step(order.get(2),4,"c",s.next()).fire());
            assertFalse(c.step(order.get(2),5,"d",s.next()).fire(),"new cycle needs all events again");
        }
    }
    @Test void orderedIgnoresUnrelatedEventsButRestartsOnWrongRelevantEvent(){
        var c=new CanvasEventCombination("ordered",List.of(EAT,ATTACK),0);var s=c.step(ATTACK,1,"a",null);assertFalse(s.fire());
        s=c.step(EAT,2,"b",s.next());s=c.step(DROP,3,"c",s.next());assertTrue(c.step(ATTACK,4,"d",s.next()).fire());
        s=c.step(EAT,5,"e",null);s=c.step(EAT,6,"f",s.next());assertEquals(1,s.next().cursor());assertTrue(c.step(ATTACK,7,"g",s.next()).fire());
    }
    @Test void repeatedStepsAreAllowedOnlyWhenOrderIsExplicit(){var c=new CanvasEventCombination("ordered",List.of(EAT,EAT),0);var first=c.step(EAT,1,"a",null);assertFalse(first.fire());assertFalse(c.step(EAT,1,"a",first.next()).fire());assertTrue(c.step(EAT,2,"b",first.next()).fire());assertThrows(IllegalArgumentException.class,()->new CanvasEventCombination("all",List.of(EAT,EAT),0));}
    @Test void expirationAndTimeRollbackClearOldProgress(){var c=new CanvasEventCombination("all",List.of(EAT,ATTACK),10);var s=c.step(EAT,20,"a",null);assertTrue(c.step(ATTACK,30,"b",s.next()).fire());assertFalse(c.step(ATTACK,31,"c",s.next()).fire());assertFalse(c.step(ATTACK,10,"d",s.next()).fire());}
    @Test void neutralClockSaturatesOneRequirementButExpiresNormally(){
        var c=new CanvasEventCombination("all",List.of(EAT,EventType.INTERVAL),100);
        assertTrue(c.requiresParticipant());var first=c.stepClock(20,"clock20",null);assertFalse(first.fire());
        assertSame(first.next(),c.stepClock(40,"clock40",first.next()).next());
        assertTrue(c.step(EAT,41,"click",first.next()).fire());
        var expired=c.stepClock(121,"clock121",first.next());assertEquals(121,expired.next().started());
        assertFalse(new CanvasEventCombination("ordered",List.of(EventType.INTERVAL,EventType.INTERVAL),0).requiresParticipant());
    }
    @Test void emptyUnboundedOrUnknownConfigurationIsRejected(){assertThrows(IllegalArgumentException.class,()->new CanvasEventCombination("bad",List.of(EAT),0));assertThrows(IllegalArgumentException.class,()->new CanvasEventCombination("all",List.of(),0));assertThrows(IllegalArgumentException.class,()->new CanvasEventCombination("all",List.of(EAT),-1));}
}
