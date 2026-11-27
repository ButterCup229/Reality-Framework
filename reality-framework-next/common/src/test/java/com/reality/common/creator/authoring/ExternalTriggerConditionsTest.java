package com.reality.common.creator.authoring;

import com.reality.core.creator.trigger.CanvasConditionGates;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalTriggerConditionsTest {
    @Test void plainConditionalClockUsesRelativeIntervalAndPreservesOtherClockContracts(){
        var d=document();var trigger=ExternalRuleFlowTest.node(d,"use");trigger.addProperty("event","tick");trigger.addProperty("ticks",90);
        var rule=ExternalRuleFlowTest.rule(d);var p=rule.flow().programs().getFirst();assertEquals(90,new CanvasConditionGates(p).conditionalIntervalTicks());
        trigger.add("mounts",JsonParser.parseString("{\"window\":{\"enabled\":true,\"startTick\":0,\"endTick\":12000}}"));
        assertEquals(0,new CanvasConditionGates(ExternalRuleFlowTest.rule(d).flow().programs().getFirst()).conditionalIntervalTicks());
        assertEquals(0,new CanvasConditionGates(ExternalRuleFlowTest.rule(document()).flow().programs().getFirst()).conditionalIntervalTicks());
    }
    static JsonObject document(){var d=ExternalRuleFlowTest.document();var b=ExternalRuleFlowTest.board(d);b.getAsJsonArray("nodes").asList().removeIf(v->v.getAsJsonObject().get("id").getAsString().equals("attack"));b.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"check\",\"port\":\"next\"},{\"from\":\"check\",\"to\":\"use\",\"port\":\"yes\"},{\"from\":\"use\",\"to\":\"out\",\"port\":\"next\"}]"));return d;}
    @Test void explicitPrefixUsesReactiveFlowWithoutChangingDraft(){var d=document();var original=d.deepCopy();var r=ExternalRuleFlowTest.rule(d);assertEquals(original,d);assertNotNull(r.flow());var p=r.flow().programs().getFirst();assertTrue(new CanvasConditionGates(p).active());assertEquals(5,p.triggerPriority(new ExternalRuleFlowTest.Input()));}
    @Test void postconditionStaysAnOutputCheck(){var d=document();ExternalRuleFlowTest.board(d).add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"use\",\"port\":\"next\"},{\"from\":\"use\",\"to\":\"check\",\"port\":\"next\"},{\"from\":\"check\",\"to\":\"out\",\"port\":\"yes\"}]"));var rule=ExternalRuleFlowTest.rule(d);assertNull(rule.flow());assertFalse(new CanvasConditionGates(rule.program().events().getFirst()).active());}
    @Test void invalidReferenceAndRemovedMountAreRejected(){var invalid=document();ExternalRuleFlowTest.node(invalid,"check").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("ref","test:missing");assertThrows(IllegalArgumentException.class,()->ExternalRuleFlowTest.rule(invalid));var removed=document();ExternalRuleFlowTest.node(removed,"use").add("mounts",JsonParser.parseString("{\"condition\":{\"enabled\":true,\"mode\":\"all\",\"conditions\":[]}}"));assertThrows(IllegalArgumentException.class,()->ExternalRuleFlowTest.rule(removed));}
    @Test void prefixAndRangeBothSurviveCompilation(){var d=document();ExternalRuleFlowTest.node(d,"use").add("mounts",JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"actor\",\"shape\":\"dimension\",\"dimension\":\"minecraft:overworld\",\"origin\":\"fixed\"}}}"));var p=ExternalRuleFlowTest.rule(d).flow().programs().getFirst();assertTrue(new CanvasConditionGates(p).active());assertTrue(p.nodes().stream().anyMatch(n->n.trigger()&&n.region()!=null));}
}
