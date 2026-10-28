package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalBlockEventTest;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.common.creator.authoring.ExternalItemTimeBudgetTest;
import com.reality.common.creator.authoring.ExternalRuleTimeBudgetTest;
import com.reality.common.creator.authoring.ExternalTimeBudgetCompilerTest;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BudgetDisplayContractTest {
    @Test void entityLibraryOverridesAndSourceRequireDisclosureAwareVersions(){
        var doc=ExternalEntityCompilerTest.eventDocument("interact","{\"mode\":\"user\"}","self","add");
        var nodes=ExternalEntityCompilerTest.board(doc).getAsJsonArray("nodes");
        var trigger=nodes.asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals("event")).findFirst().orElseThrow();
        var mounts=ExternalItemTimeBudgetTest.node(ExternalItemTimeBudgetTest.document(),"t").getAsJsonObject("mounts").deepCopy();mounts.getAsJsonObject("budget").addProperty("display",true);trigger.add("mounts",mounts);
        var entity=ExternalContentCompiler.compile(doc,"entity-content").entity();
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(11,List.of(entity)));
        assertDoesNotThrow(()->new EntityBlueprintStore.Catalog(12,List.of(entity)));
        var locator=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());
        assertThrows(IllegalArgumentException.class,()->new EntityInstanceOverrideStore.Entry(6,locator,1,entity));
        assertDoesNotThrow(()->new EntityInstanceOverrideStore.Entry(7,locator,1,entity));
        var source=EntityAuthoringSourceStore.create(entity.id(),doc,"entity-content",entity,Map.of());
        assertThrows(IllegalArgumentException.class,()->new EntityAuthoringSourceStore.Source(6,source.template(),source.hash(),source.board(),source.document(),source.textures()));
    }
    @Test void itemAuthorOptInRoundTripsButNeverLeaksInTheDefinitionProjection(){
        var doc=ExternalItemTimeBudgetTest.document();var binding=ExternalItemTimeBudgetTest.node(doc,"t").getAsJsonObject("mounts").getAsJsonObject("budget");
        var old=ExternalItemTimeBudgetTest.compile(doc);String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(old);
        assertNull(old.budgets().values().iterator().next().display());assertFalse(original.contains("\"display\""));
        assertEquals(original,com.reality.common.creator.schema.CreatorJson.JSON.toJson(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(original,ItemBlueprint.class)));
        binding.addProperty("display",true);var before=doc.deepCopy();var item=ExternalItemTimeBudgetTest.compile(doc);
        assertEquals(before,doc);assertTrue(item.budgets().values().iterator().next().playerVisible());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(ItemDefinitionProjection.create(item)).contains("test:charge"));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(32,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));
        String hash=ItemDefinitionSnapshotStore.fingerprint(item);assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(10,hash,item.id(),item));
        var source=ItemAuthoringSourceStore.create(item.id(),doc,"item-budget",item);assertEquals(ItemAuthoringSourceStore.FORMAT,source.format());
        assertThrows(IllegalArgumentException.class,()->new ItemAuthoringSourceStore.Source(10,source.template(),source.definitionHash(),source.board(),source.document(),source.textures()));
    }
    @Test void displayCannotBeSmuggledAsStringOrUnknownField(){
        for(var value:List.of(new JsonPrimitive("true"),new JsonPrimitive(1),JsonNull.INSTANCE)){
            var doc=ExternalItemTimeBudgetTest.document();var binding=ExternalItemTimeBudgetTest.node(doc,"t").getAsJsonObject("mounts").getAsJsonObject("budget");binding.add("display",value);
            assertThrows(RuntimeException.class,()->ExternalItemTimeBudgetTest.compile(doc));
            assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(binding,CanvasTimeBudgetBinding.class));
        }
    }
    @Test void nestedPlacedBudgetAlsoRequiresNewItemAndBlockFormats(){
        var doc=ExternalTimeBudgetCompilerTest.document();ExternalBlockEventTest.node(doc,"change").getAsJsonObject("mounts").getAsJsonObject("budget").addProperty("display",true);
        var item=ExternalContentCompiler.compile(doc,"place-test").item();var block=item.placements().values().iterator().next();
        assertTrue(block.events().getFirst().budget().playerVisible());assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(32,List.of(item)));
        var locator=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,item.id(),block.id());
        assertThrows(IllegalArgumentException.class,()->new BlockInstanceOverrideStore.Entry(6,locator,1,block));
        assertDoesNotThrow(()->new BlockInstanceOverrideStore.Entry(7,locator,1,block));
        var source=BlockAuthoringSourceStore.create(item.id(),doc,"place-test",block,Map.of());
        assertThrows(IllegalArgumentException.class,()->new BlockAuthoringSourceStore.Source(7,source.item(),source.flow(),source.hash(),source.board(),source.document(),source.textures()));
    }
    @Test void ruleVersionGuardsExplicitOptOutAsWellAsOptIn(){
        var doc=ExternalRuleTimeBudgetTest.document();var budget=ExternalRuleTimeBudgetTest.node(doc,"input").getAsJsonObject("mounts").getAsJsonObject("budget");
        for(boolean visible:List.of(false,true)){
            budget.addProperty("display",visible);var rule=ExternalRuleTimeBudgetTest.rule(doc);assertEquals(visible,rule.budget().playerVisible());
            assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(16,0,List.of(rule)));
            assertDoesNotThrow(()->new ExternalRuleStore.Catalog(17,0,List.of(rule)));
        }
    }
}
