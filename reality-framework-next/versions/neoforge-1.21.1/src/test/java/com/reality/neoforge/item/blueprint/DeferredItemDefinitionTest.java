package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasTriggerMounts;

import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.function.BiFunction;
import static org.junit.jupiter.api.Assertions.*;

class DeferredItemDefinitionTest {
    private static final String FIRST="a".repeat(64),SECOND="b".repeat(64);
    private static final UUID TEMPLATE=UUID.randomUUID(),OWNER=UUID.randomUUID(),PROGRAM=UUID.randomUUID();
    private ItemBlueprint item(String name,double amount){
        var output=new CanvasEventProgram.Effect("add",VariableDomain.WORLD,"wait:world",amount,0);
        var entry=new CanvasEventProgram.Node(List.of(),true,0,null,List.of(new CanvasItemProgram.Edge(1,true)),null,true);
        var end=new CanvasEventProgram.Node(List.of(),true,0,output,List.of());
        var delay=new CanvasTriggerMounts(null,new CanvasTriggerMounts.Timer(true,"delay","tick",20,"continue"));
        var event=new CanvasEventProgram(OWNER,EventType.ON_USE_AIR,List.of(entry,end),PROGRAM,null,null,delay);
        return new ItemBlueprint(TEMPLATE,name,"minecraft:stick","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),null,List.of(event));
    }
    private CanvasDeferredStore.Task task(){
        return new CanvasDeferredStore.Task(UUID.randomUUID(),TEMPLATE,PROGRAM,UUID.randomUUID(),UUID.randomUUID(),"minecraft:overworld",1,21,0,"signature",false,null,"PENDING","").withItemReference(FIRST);
    }
    @Test void liveReferenceTakesPrecedenceAndRestoringInheritanceIsNotMissingSource(){
        var old=item("原覆盖",1);var revised=item("新覆盖",2);var inherited=item("公共模板",3);
        var rows=Map.of(FIRST,old,SECOND,revised,"",inherited);
        BiFunction<UUID,String,Optional<ItemBlueprint>> lookup=(template,ref)->{assertEquals(TEMPLATE,template);return Optional.ofNullable(rows.get(ref));};
        assertSame(revised,BlueprintDeferredRuntime.itemDefinition(task(),SECOND,lookup).orElseThrow());
        assertSame(inherited,BlueprintDeferredRuntime.itemDefinition(task(),"",lookup).orElseThrow());
        assertSame(old,BlueprintDeferredRuntime.itemDefinition(task(),null,lookup).orElseThrow());
    }
    @Test void destroyedSourceRetainsAcceptedSnapshotAndOriginalActor(){
        var row=task();var removed=row.withoutItem();var accepted=item("已接受",1);
        assertSame(accepted,BlueprintDeferredRuntime.itemDefinition(removed,null,(template,ref)->{
            assertEquals(FIRST,ref);assertEquals(TEMPLATE,template);return Optional.of(accepted);
        }).orElseThrow());
        assertEquals(row.actor(),removed.actor());assertEquals(row.item(),removed.item());
    }
    @Test void missingPrivateDefinitionNeverFallsBackToSavedOrPublicDefinition(){
        var requests=new ArrayList<String>();
        BiFunction<UUID,String,Optional<ItemBlueprint>> unavailable=(template,ref)->{requests.add(ref);return Optional.empty();};
        assertTrue(BlueprintDeferredRuntime.itemDefinition(task(),SECOND,unavailable).isEmpty());assertEquals(List.of(SECOND),requests);
        requests.clear();assertTrue(BlueprintDeferredRuntime.itemDefinition(task(),null,unavailable).isEmpty());assertEquals(List.of(FIRST),requests);
    }
    @Test void legacyWaitStillUsesPublicTemplateWhenNoLiveSourceIsAvailable(){
        var inherited=item("模板",1);var old=task().withItemReference("");
        assertSame(inherited,BlueprintDeferredRuntime.itemDefinition(old,null,(template,ref)->{assertEquals("",ref);return Optional.of(inherited);}).orElseThrow());
    }
    @Test void signatureSurvivesSnapshotRoundTripAndCosmeticOnlyEdits(){
        var original=item("旧名字",1);var restored=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(original),ItemBlueprint.class);
        String accepted=BlueprintDeferredRuntime.signature(original,original.events().getFirst());
        assertEquals(accepted,BlueprintDeferredRuntime.signature(restored,restored.events().getFirst()));
        var renamed=item("新名字",1);assertEquals(accepted,BlueprintDeferredRuntime.signature(renamed,renamed.events().getFirst()));
        var changed=item("旧名字",2);assertNotEquals(accepted,BlueprintDeferredRuntime.signature(changed,changed.events().getFirst()));
        assertEquals(accepted,BlueprintDeferredRuntime.signature(original,original.events().getFirst()),"another instance of the same template does not poison its signature");
    }
}
