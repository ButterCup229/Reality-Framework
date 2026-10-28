package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTriggerMounts;

import com.reality.core.event.EventType;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasObjectRangeStateTest {
    private final UUID owner=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();
    private CanvasEventProgram program(boolean enter){return new CanvasEventProgram(owner,enter?EventType.ON_ENTER_RANGE:EventType.ON_LEAVE_RANGE,List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,true)),UUID.randomUUID(),null,null,null,new CanvasTriggerMounts.Range(true,enter?"enter":"leave",new CanvasRegion("target","sphere","self","*",0,0,0,0,0,0,0,0,0,5)));}
    @Test void departureUsesPreviousAudienceAndPeopleDoNotShareHistory(){
        var s=new CanvasObjectRangeState();var p=program(false);s.begin(1);assertFalse(s.sample(p,a,owner,true,true));assertFalse(s.sample(p,b,owner,false,false));s.finish();
        assertTrue(s.begin(2));assertTrue(s.sample(p,a,owner,false,false));assertFalse(s.sample(p,b,owner,true,true));assertFalse(s.sample(p,a,owner,false,false));s.finish();assertFalse(s.begin(2));
        s.begin(3);assertTrue(s.sample(p,b,owner,false,false));s.finish();assertEquals(1,s.size());
    }
    @Test void gapsMissingOwnerAndUnavailablePositionNeverFabricateCrossing(){
        var s=new CanvasObjectRangeState();var p=program(true);s.begin(1);s.sample(p,a,owner,false,false);s.finish();s.begin(3);assertFalse(s.sample(p,a,owner,true,true));s.finish();
        s.begin(4);s.sample(p,a,null,false,true);s.finish();s.begin(5);assertFalse(s.sample(p,a,owner,true,true));s.finish();s.begin(6);s.sample(p,a,owner,null,true);s.finish();s.begin(7);assertFalse(s.sample(p,a,owner,false,true));s.finish();s.begin(8);assertTrue(s.sample(p,a,owner,true,true));s.finish();
        s.begin(9);s.finish();assertEquals(0,s.size());
    }
}
