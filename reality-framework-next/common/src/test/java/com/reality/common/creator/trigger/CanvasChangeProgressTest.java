package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSequence;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CanvasChangeProgressTest {
    private final EventType A=EventType.ON_USE_AIR,B=EventType.ON_DAMAGE,C=EventType.ON_EAT_COMPLETE;
    private CanvasChangeOrigins.Trace trace(){return new CanvasChangeOrigins.Trace(Set.of(UUID.randomUUID()));}
    private CanvasEventProgram program(CanvasEventCombination input){
        return new CanvasEventProgram(UUID.randomUUID(),input.events().getFirst(),List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true)),UUID.randomUUID(),null,input);
    }
    private CanvasChangeProgress.Result step(CanvasEventProgram p,EventType event,long now,CanvasEventCombination.State old,CanvasChangeOrigins.Trace trace){
        return CanvasChangeProgress.advance(p,event,now,old,p.advanceAcceptedCombination(event,now,"token:"+now,old),null,()->trace);
    }
    @Test void allKeepsOneSourcePerMemberAndConsumesWholeRound(){
        var p=program(new CanvasEventCombination("all",List.of(A,B),0));var a=trace();var ignored=trace();
        var first=step(p,A,1,null,a);var repeat=step(p,A,2,first.step().next(),ignored);
        assertEquals(a,CanvasChangeProgress.trace(repeat.step().next()));
        var finish=step(p,B,3,repeat.step().next(),null);
        assertTrue(finish.step().fire());assertEquals(a,finish.completed());assertNull(finish.step().next().origins());
        assertEquals(ignored,CanvasChangeProgress.trace(step(p,A,4,finish.step().next(),ignored).step().next()));
    }
    @Test void timeoutAndWrongOrderDiscardOnlyObsoleteInputs(){
        var p=program(new CanvasEventCombination("ordered",List.of(A,B,C),5));var old=step(p,A,1,null,trace()).step().next();var fresh=trace();
        var restart=step(p,A,2,old,fresh);assertEquals(fresh,CanvasChangeProgress.trace(restart.step().next()));
        var expired=step(p,B,20,restart.step().next(),trace());assertNull(CanvasChangeProgress.trace(expired.step().next()));
        var wrong=step(p,C,3,restart.step().next(),trace());assertNull(CanvasChangeProgress.trace(wrong.step().next()));
    }
    @Test void rejectedGuardDoesNotCaptureAndLegacyStateRoundTrips(){
        var p=program(new CanvasEventCombination("all",List.of(A,B),0));var old=step(p,A,1,null,trace()).step().next();var count=new AtomicInteger();
        var result=CanvasChangeProgress.advance(p,B,2,old,new CanvasEventCombination.Step(false,old),null,()->{count.incrementAndGet();return trace();});
        assertEquals(old,result.step().next());assertEquals(0,count.get());
        assertEquals(old,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(old),CanvasEventCombination.State.class));
        assertNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson("{\"mask\":1,\"cursor\":0,\"time\":1}",CanvasEventCombination.State.class).origins());
    }
    @Test void stagedExpiryKeepsCompletedStagesNotExpiredInnerMembers(){
        var input=new CanvasEventCombination("all",List.of(B,C),5);var sequence=new CanvasEventSequence(List.of(
                new CanvasEventSequence.Stage(0,null,null,new CanvasEventCombination("any",List.of(A),0)),new CanvasEventSequence.Stage(1,null,null,input)));
        var nodes=List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(new CanvasItemProgram.Edge(1,true)),null,true),new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true));
        var p=new CanvasEventProgram(UUID.randomUUID(),A,nodes,UUID.randomUUID(),null,new CanvasEventCombination("staged",List.of(A,B,C),0),null,null,null,null,null,null,sequence);
        var a=trace();var state=step(p,A,1,null,a).step().next();state=step(p,B,2,state,trace()).step().next();
        var c=trace();state=step(p,C,20,state,c).step().next();assertEquals(Set.of(a.roots().iterator().next(),c.roots().iterator().next()),state.origins().roots());
        var finish=step(p,B,21,state,null);assertTrue(finish.step().fire());assertEquals(state.origins().roots(),finish.completed().roots());
    }
}
