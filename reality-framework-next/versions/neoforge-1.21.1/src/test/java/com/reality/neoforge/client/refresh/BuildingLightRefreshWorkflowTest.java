package com.reality.neoforge.client.refresh;

import com.reality.neoforge.client.render.block.ClientLightScheduler;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingLightRefreshWorkflowTest {
    private final BlockVisualRefreshService service=BlockVisualRefreshService.getInstance();
    private final List<SectionPos> output=new ArrayList<>();
    private String smoke,workflow;
    @BeforeEach void begin(){
        smoke=System.getProperty("reality.buildingCacheSmoke");workflow=System.getProperty("reality.buildingWorkflow");
        System.setProperty("reality.buildingCacheSmoke","true");System.setProperty("reality.buildingWorkflow","true");
        service.clear();ClientLightScheduler.clear();
    }
    @AfterEach void end(){
        service.clear();ClientLightScheduler.clear();restore("reality.buildingCacheSmoke",smoke);restore("reality.buildingWorkflow",workflow);
    }
    private static void restore(String key,String value){if(value==null)System.clearProperty(key);else System.setProperty(key,value);}
    private void dispatch(){service.processScheduled(16,16,1000,null,s->true,s->true,s->false,output::add,()->0L);}

    @Test void localLightLeasesHoldMeshAndFinalPublicationReleasesIt(){
        var section=SectionPos.of(0,4,0);service.enqueueSection(section);
        ClientLightScheduler.retain(null,section);ClientLightScheduler.retain(null,section);
        dispatch();assertTrue(output.isEmpty());
        ClientLightScheduler.release(null,List.of(section));dispatch();assertTrue(output.isEmpty());
        ClientLightScheduler.release(null,List.of(section));dispatch();assertEquals(List.of(section),output);
    }
    @Test void continuousLightCannotStarvePresentationOrLoseFinalInvalidation(){
        var section=SectionPos.of(0,4,0);service.enqueueSection(section);ClientLightScheduler.retain(null,section);
        dispatch();for(int tick=0;tick<8;tick++){service.advanceSchedule();dispatch();}
        assertEquals(List.of(section),output);assertEquals(0,service.getQueueSize());
        ClientLightScheduler.beginBuildingPublication();
        try{assertTrue(service.captureBuildingDirty(0,4,0));}finally{ClientLightScheduler.endBuildingPublication();}
        ClientLightScheduler.release(null,List.of(section));dispatch();
        assertEquals(List.of(section,section),output);assertEquals(1,service.workflowDiagnostics().lightPublicationsCaptured());
    }
    @Test void airClearsOldMeshWithoutWaitingForLocalLight(){
        var section=SectionPos.of(0,4,0);service.enqueueSection(section);ClientLightScheduler.retain(null,section);
        service.processScheduled(1,1,1000,null,s->true,s->true,s->true,output::add,()->0L);
        assertEquals(List.of(section),output);
    }
    @Test void nativeDeferredMarkersDoNotConsumeAdditionalVisibleBuildSlots(){
        for(int x=0;x<20;x++)service.enqueueSection(SectionPos.of(x,4,0));
        service.processScheduled(2,2,1000,null,s->true,s->true,s->false,s->s.x()>=5,output::add,()->0L);
        assertEquals(17,output.size());assertEquals(2,output.stream().filter(s->s.x()<5).count());
        assertEquals(15,service.workflowDiagnostics().fastHiddenNotifications());assertEquals(3,service.getQueueSize());
    }
    @Test void hiddenFirstBuildAndUnknownVisibilityStayInTheNormalQueue(){
        for(int x=0;x<5;x++)service.enqueueSection(SectionPos.of(x,4,0));
        service.processScheduled(1,1,1000,null,s->true,s->s.x()!=2,s->false,s->s.x()==2,output::add,()->0L);
        assertEquals(List.of(SectionPos.of(0,4,0)),output);assertEquals(4,service.getQueueSize());
        assertEquals(0,service.workflowDiagnostics().fastHiddenNotifications());
    }
}
