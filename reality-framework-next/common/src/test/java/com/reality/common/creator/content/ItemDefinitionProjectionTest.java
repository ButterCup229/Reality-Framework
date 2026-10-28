package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalGroundCompilerTest;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.container.ContainerItem;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemDefinitionProjectionTest {
    @Test void itemAndGroundPrivateEventProgramsAreNotSent(){
        var item=ExternalContentCompiler.compile(ExternalGroundCompilerTest.document(),"direct").item();
        assertFalse(item.events().isEmpty());assertNotNull(item.ground());
        var view=ItemDefinitionProjection.create(item);assertTrue(view.events().isEmpty());assertSame(item.ground(),view.ground());assertSame(item.canvas(),view.canvas());
        assertEquals(item.placements().keySet(),view.placements().keySet());assertTrue(ItemDefinitionProjection.isPublic(view));
    }
    @Test void onlyClientSelectionAndPredictionRemain(){
        var owner=UUID.randomUUID();var canvas=new CanvasItemProgram(List.of(new CanvasItemProgram.Node(owner,"外观","minecraft:stone",null,true,List.of(),0,List.of())));
        var chest=new BlockBlueprint.Container(UUID.randomUUID(),List.of(new ContainerItem(0,"minecraft:diamond",2,null)));
        var block=new BlockBlueprint(UUID.randomUUID(),canvas,Map.of(owner,new BlockBlueprint.Properties(true,true,false,false,4d,"minecraft:diamond",chest)),Map.of("private:chest",9d));
        var source=new ItemBlueprint(UUID.randomUUID(),"物品","minecraft:stone","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of("private:item",7d),Map.of(owner,new ItemBlueprint.Position(30,20)),canvas,List.of(),Map.of(owner,block));
        var view=ItemDefinitionProjection.create(source);assertTrue(ItemDefinitionProjection.isPublic(view));assertFalse(ItemDefinitionProjection.isPublic(source));
        assertSame(canvas,view.canvas());assertEquals(source.id(),view.id());assertEquals(4d,view.placements().get(owner).properties().get(owner).hardness());
        assertEquals("inherit",view.placements().get(owner).properties().get(owner).drop());assertNull(view.placements().get(owner).properties().get(owner).container());
        assertEquals(7d,source.initialValues().get("private:item"));assertNotNull(source.placements().get(owner).properties().get(owner).container(),"projection cannot mutate source");
        assertNotEquals(ItemDefinitionSnapshotStore.fingerprint(source),ItemDefinitionSnapshotStore.fingerprint(view));
    }
    @Test void projectionIsIdempotentAndRoundTrips(){
        var source=new ItemBlueprint(UUID.randomUUID(),"物品","minecraft:apple","",ItemBlueprint.Capabilities.empty());
        var view=ItemDefinitionProjection.create(source);assertEquals(view,ItemDefinitionProjection.create(view));
        assertEquals(view,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(view),ItemBlueprint.class));
    }
}
