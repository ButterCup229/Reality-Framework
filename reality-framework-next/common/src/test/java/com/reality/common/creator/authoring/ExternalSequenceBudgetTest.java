package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasSequenceBudget;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

class ExternalSequenceBudgetTest {
    static JsonObject document(){
        var doc=ExternalSequenceTriggerTest.sequence();var b=board(doc);
        for(String id:List.of("trigger","attack")){
            var binding=ExternalItemTimeBudgetTest.node(ExternalItemTimeBudgetTest.document(),"t").getAsJsonObject("mounts").deepCopy();
            binding.getAsJsonObject("budget").addProperty("id","test:"+id);
            node(b,id).add("mounts",binding);
        }return doc;
    }
    @Test void publishingKeepsEverySourceAndReloadsWithoutChangingDraft(){
        var doc=document();var original=doc.deepCopy();var item=item(doc);var p=item.events().stream().filter(e->e.sequence()!=null).findFirst().orElseThrow();
        assertEquals(2,item.budgets().size());assertEquals(2,CanvasBudgetSources.entries(item.events(),item.budgets()).size());
        assertEquals(List.of("test:trigger","test:attack"),p.sequence().stages().stream().map(s->s.budget().binding().id()).toList());
        assertEquals(original,doc);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertTrue(ItemDefinitionProjection.isPublic(ItemDefinitionProjection.create(item)));
    }
    @Test void branchFanOutRetainsOneClockAndFinalEffectsUsePlannedBalances(){
        var doc=document();var b=board(doc);var extra=node(b,"effect").deepCopy();extra.addProperty("id","immediate");b.getAsJsonArray("nodes").add(extra);edge(b,"trigger","immediate","next");
        var item=item(doc);var sources=CanvasBudgetSources.entries(item.events(),item.budgets());assertEquals(2,sources.size());
        var flow=item.events().stream().filter(e->e.sequence()!=null).findFirst().orElseThrow();var first=item.events().stream().filter(e->e.sequence()==null).findFirst().orElseThrow();assertTrue(sources.get(first.id()).sequential());
        var clocks=new HashMap<UUID,CanvasTimeBudgetRuntime>();sources.forEach((id,e)->clocks.put(id,new CanvasTimeBudgetRuntime(UUID.randomUUID(),id.toString(),e.binding().value(),e.program().combination(),0,null,s->{})));
        var actor=UUID.randomUUID();var ctx=new ExternalCanvasCompilerTest.Context();var funding=new CanvasSequenceBudgetPlanner(10,clocks::get);
        var a=funding.advance(flow,EventType.ON_EAT_COMPLETE,10,"same",null,ctx,actor);assertTrue(a.accepted());
        assertTrue(funding.single(first,new CanvasSequenceBudget(first.id(),sources.get(first.id()).binding()),EventType.ON_EAT_COMPLETE,10,"same",null,ctx,actor).step().fire());
        assertEquals(1,funding.writes(List.of(),s->null,VariableDomain.ITEM,actor,null,id->Optional.empty()).size());
    }
    @Test void automaticBudgetOnTheSameCardStillFailsAndOrdinaryPlannerCannotBypassSteps(){
        var doc=document();node(board(doc),"trigger").addProperty("event","tick");assertThrows(IllegalArgumentException.class,()->item(doc));
        var item=item(document());var p=item.events().stream().filter(e->e.sequence()!=null).findFirst().orElseThrow();
        assertThrows(IllegalStateException.class,()->new CanvasEffectEngine().planForSubjects(item,p.owner(),p.event(),new ExternalCanvasCompilerTest.Context(),s->null,id->Optional.empty(),v->true));
    }
}
