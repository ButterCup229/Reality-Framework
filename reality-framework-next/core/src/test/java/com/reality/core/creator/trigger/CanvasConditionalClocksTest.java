package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasConditionalClocksTest {
    static CanvasEventProgram program(boolean combined, boolean dynamic) {
        var base=CanvasConditionGatesTest.program(List.of(CanvasConditionGatesTest.test(CanvasConditionGatesTest.X,">",0)));
        var nodes=new ArrayList<>(base.nodes());
        if(dynamic){var n=nodes.get(1);nodes.set(1,new CanvasEventProgram.Node(n.tests(),n.all(),n.priority(),n.effect(),n.outputs(),new CanvasRegion("actor","dimension","fixed","minecraft:overworld",0,0,0,0,0,0,0,0,0,0),false));}
        return new CanvasEventProgram(base.owner(),EventType.INTERVAL,nodes,base.id(),new CanvasTimer("interval","tick",20,0,0,0,0,23999),combined?new CanvasEventCombination("all",List.of(EventType.INTERVAL,EventType.ON_JUMP),0):null);
    }
    static class Input extends CanvasConditionGatesTest.Input {
        String dimension="minecraft:overworld";
        Input(){values.put("test:x",1d);}
        public CanvasRegion.Position position(String role){return new CanvasRegion.Position(0,0,0,dimension);}
    }
    @Test void independentParticipantsAndTargetsAndNoDuplicateTick(){
        var p=program(true,false);var clocks=new CanvasConditionalClocks(List.of(p));var a=UUID.randomUUID();var b=UUID.randomUUID();var input=new Input();
        for(int t=0;t<=35;t++){
            assertTrue(clocks.begin(t));
            assertEquals(t==20,clocks.sample(p.id(),a,a,p.owner(),input));
            assertFalse(clocks.sample(p.id(),a,a,p.owner(),input));
            if(t>=7)assertEquals(t==27,clocks.sample(p.id(),b,a,p.owner(),input));
            if(t>=15)assertEquals(t==35,clocks.sample(p.id(),a,b,p.owner(),input));
            clocks.finish();assertFalse(clocks.begin(t));
        }
    }
    @Test void dynamicRangeFalseAndTrueChangesCancelOrPreserveCorrectly(){
        var p=program(false,true);var clocks=new CanvasConditionalClocks(List.of(p));var a=UUID.randomUUID();var input=new Input();
        assertFalse(CanvasConditionalClocks.plan(p).cachedPrefix());
        for(int t=0;t<=31;t++){
            clocks.begin(t);if(t==3)input.values.put("test:x",5d);if(t==10)input.dimension="minecraft:the_nether";if(t==11)input.dimension="minecraft:overworld";
            assertEquals(t==31,clocks.sample(p.id(),a,null,p.owner(),input));clocks.finish();
        }
    }
    @Test void disappearingAudienceAndSamplingGapDiscardOldStart(){
        var p=program(false,false);var clocks=new CanvasConditionalClocks(List.of(p));var a=UUID.randomUUID();var input=new Input();
        for(int t=0;t<=28;t++){clocks.begin(t);if(t!=7)assertEquals(t==28,clocks.sample(p.id(),a,null,p.owner(),input));clocks.finish();}
        clocks.begin(40);assertFalse(clocks.sample(p.id(),a,null,p.owner(),input));clocks.finish();
        clocks.begin(2);assertFalse(clocks.sample(p.id(),a,null,p.owner(),input));clocks.finish();
    }
    @Test void inactiveFormCannotCountAndOrdinaryClockIsNotReclassified(){
        var p=program(false,false);var clocks=new CanvasConditionalClocks(List.of(p));var input=new Input();var other=UUID.randomUUID();
        for(int t=0;t<=30;t++){clocks.begin(t);assertEquals(t==30,clocks.sample(p.id(),null,null,t<10?other:p.owner(),input));clocks.finish();}
        var nodes=new ArrayList<>(p.nodes());nodes.set(1,CanvasConditionGatesTest.node(List.of(),2,false));
        assertNull(CanvasConditionalClocks.plan(new CanvasEventProgram(p.owner(),p.event(),nodes,p.id(),p.schedule())));
        assertTrue(CanvasConditionalClocks.plan(p).cachedPrefix());
    }
}
