package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleDelayRuntime;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.rule.ExternalRule;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRuleBudgetDelayTest {
    static JsonObject document(){var doc=ExternalRuleTimeBudgetTest.document();ExternalRuleTimeBudgetTest.node(doc,"input").getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}"));return doc;}
    @Test void compilesPreservingPrivateReferencesAndDoesNotEnterTheOrdinaryDelayQueue(){
        var doc=document();var before=doc.deepCopy();var rule=ExternalRuleTimeBudgetTest.rule(doc);assertEquals(before,doc);
        assertNotNull(rule.budget());assertTrue(rule.mounts().delayed());assertFalse(ExternalRuleDelayRuntime.supports(rule));
        assertNull(rule.program().events().getFirst().delay());assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
        assertThrows(IllegalArgumentException.class,rule.program()::validatePhysicalItem);
    }
    @Test void explicitCombinationAndDailyInputGateRemainIndependentFromAcceptedDelay(){
        var doc=document();var trigger=ExternalRuleTimeBudgetTest.node(doc,"input");trigger.add("events",JsonParser.parseString("[\"interact\",\"attack\"]"));trigger.addProperty("eventMode","all");
        trigger.getAsJsonObject("mounts").add("window",JsonParser.parseString("{\"enabled\":true,\"startTick\":0,\"endTick\":1000}"));
        var r=ExternalRuleTimeBudgetTest.rule(doc);assertEquals("all",r.combination().mode());assertTrue(r.mounts().acceptsTime(0));assertFalse(r.mounts().acceptsTime(12000));
        trigger.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("mode","interval");assertThrows(RuntimeException.class,()->ExternalRuleTimeBudgetTest.rule(doc));
    }
    @Test void olderCatalogCannotClaimToUnderstandTheNewConsumptionBoundary(){
        var rule=ExternalRuleTimeBudgetTest.rule(document());assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(17,0,List.of(rule)));
        assertDoesNotThrow(()->new ExternalRuleStore.Catalog(18,0,List.of(rule)));
        assertDoesNotThrow(()->new ExternalRuleStore.Catalog(17,0,List.of(ExternalRuleTimeBudgetTest.rule(ExternalRuleTimeBudgetTest.document()))));
    }
}
