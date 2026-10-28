package com.reality.common.creator.authoring;

import com.reality.common.creator.trigger.CanvasObjectRangeState;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSequence;
import com.reality.core.creator.trigger.CanvasEventSource;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static com.reality.common.creator.authoring.ExternalSequenceTriggerTest.*;

class ExternalSequenceSourceTest {
    static JsonObject clocks(){var doc=sequence();var b=board(doc);for(String id:List.of("trigger","attack")){var n=node(b,id);n.addProperty("event","tick");n.addProperty("ticks",id.equals("trigger")?5:7);}return doc;}
    static JsonObject ranges(){var doc=sequence();var b=board(doc);for(String id:List.of("trigger","attack")){var n=node(b,id);n.addProperty("event","enter_range");var m=rangeMount();m.getAsJsonObject("range").addProperty("mode","enter");m.getAsJsonObject("range").getAsJsonObject("region").addProperty("minX",id.equals("trigger")?0:20);m.getAsJsonObject("range").getAsJsonObject("region").addProperty("maxX",id.equals("trigger")?10:30);n.add("mounts",m);}return doc;}
    static StudioDataInput.Context input(CanvasEventProgram p,int stage){return CanvasEventSource.routed(new ExternalCanvasCompilerTest.Context(),Set.of(p.sequence().stages().get(stage).source().id()));}
    @Test void independentClocksCannotSupplyEachOthersSteps(){
        var p=flow(clocks());assertEquals(List.of(5L,7L),p.eventSources().stream().map(s->s.clock().interval()).toList());
        var first=p.advanceCombination(EventType.INTERVAL,5,5,"5",null,input(p,0));assertEquals(1,first.next().cursor());assertFalse(first.fire());
        var again=p.advanceCombination(EventType.INTERVAL,10,10,"10",first.next(),input(p,0));assertFalse(again.fire());assertEquals(1,again.next().cursor());
        assertTrue(p.advanceCombination(EventType.INTERVAL,14,14,"14",again.next(),input(p,1)).fire());
        var both=CanvasEventSource.routed(new ExternalCanvasCompilerTest.Context(),new HashSet<>(p.eventSources().stream().map(CanvasEventSource::id).toList()));
        var once=p.advanceCombination(EventType.INTERVAL,35,35,"35",null,both);assertFalse(once.fire());assertEquals(once.next(),p.advanceCombination(EventType.INTERVAL,35,35,"35",once.next(),both).next());
        assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));
    }
    @Test void eachCrossingCarriesItsOwnRangeIdentity(){
        var p=flow(ranges());assertEquals(2,p.eventSources().size());
        var first=p.advanceCombination(EventType.ON_ENTER_RANGE,1,1,"a",null,input(p,0));assertEquals(1,first.next().cursor());
        assertFalse(p.advanceCombination(EventType.ON_ENTER_RANGE,2,2,"a-again",first.next(),input(p,0)).fire());
        assertTrue(p.advanceCombination(EventType.ON_ENTER_RANGE,3,3,"b",first.next(),input(p,1)).fire());
        var none=CanvasEventSource.routed(new ExternalCanvasCompilerTest.Context(),Set.of());assertEquals(first.next(),p.advanceCombination(EventType.ON_ENTER_RANGE,4,4,"unknown",first.next(),none).next());
        var state=new CanvasObjectRangeState();var target=UUID.randomUUID();state.begin(1);
        for(var source:p.eventSources())assertNull(state.sampleEvent(p,source.id(),target,p.owner(),false,true));state.finish();state.begin(2);
        assertEquals(EventType.ON_ENTER_RANGE,state.sampleEvent(p,p.eventSources().getFirst().id(),target,p.owner(),true,true));
        assertNull(state.sampleEvent(p,p.eventSources().getLast().id(),target,p.owner(),false,true));state.finish();assertEquals(2,state.size());
    }
    @Test void laterRangeRolesAndSourceMismatchesCannotHideInTheEnvelope(){
        var doc=ranges();node(board(doc),"attack").getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("subject","target");
        assertThrows(IllegalArgumentException.class,()->item(doc));
        var p=flow(clocks());var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(p).getAsJsonObject();var stages=json.getAsJsonObject("sequence").getAsJsonArray("stages");stages.get(1).getAsJsonObject().remove("source");
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,CanvasEventProgram.class));
        var source=p.eventSources().getFirst();assertThrows(IllegalArgumentException.class,()->new CanvasEventSequence.Stage(1,null,null,new CanvasEventCombination("any",List.of(EventType.ON_DAMAGE),0),null,null,source));
    }
    @Test void functionOnceAndDownstreamIntervalKeepDifferentIdentities(){
        var doc=clocks();var b=board(doc);var first=node(b,"trigger");first.addProperty("type","function");first.addProperty("ability","tick");first.addProperty("parentId","root");first.addProperty("enabled",true);first.add("params",JsonParser.parseString("{\"timerMode\":\"once\",\"delay\":3,\"repeat\":1}"));
        first.remove("event");b.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("from","root");b.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("port","next");b.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("mount",true);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"source-tick\",\"type\":\"trigger\",\"event\":\"tick\"}"));b.getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("to","source-tick");edge(b,"source-tick","post","next");
        var p=flow(doc);assertEquals(List.of("once","interval"),p.eventSources().stream().map(s->s.clock().timerMode()).toList());assertNotEquals(p.eventSources().getFirst().id(),p.eventSources().getLast().id());
        assertEquals(p.functionSource(),p.eventSources().getFirst().id());assertFalse(p.clockInputDue(p.eventSources().getFirst(),7,7,1,3L,null));assertTrue(p.clockInputDue(p.eventSources().getLast(),7,7,0,null,null));
    }
    @Test void everyGroundStepMustBeIndependentOfAPlayer(){
        var doc=ExternalGroundCompilerTest.document();var b=ExternalGroundCompilerTest.ground(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"later\",\"type\":\"trigger\",\"event\":\"enter_range\"}"));b.getAsJsonArray("edges").get(3).getAsJsonObject().addProperty("to","later");edge(b,"later","effect","next");
        var mounts=rangeMount();mounts.getAsJsonObject("range").addProperty("mode","enter");node(b,"later").add("mounts",mounts);
        var definition=item(doc);var p=definition.events().stream().filter(e->e.sequence()!=null).findFirst().orElseThrow();
        assertFalse(definition.automaticAllowed(p,ItemBlueprint.Form.GROUND),"a later actor range cannot borrow the old thrower");
        mounts.getAsJsonObject("range").getAsJsonObject("region").addProperty("subject","self");definition=item(doc);p=definition.events().stream().filter(e->e.sequence()!=null).findFirst().orElseThrow();assertTrue(definition.automaticAllowed(p,ItemBlueprint.Form.GROUND));
    }
}
