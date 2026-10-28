package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasPeek;
import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalPeekCompilerTest {
    private static JsonObject peek(String parent){return JsonParser.parseString("""
        {"id":"peek","type":"function","ability":"peek","parentId":"PARENT","enabled":true,"params":{},"peekOverrides":[{"source":"observer","ref":"peek:san","value":20}]}
        """.replace("PARENT",parent)).getAsJsonObject();}
    private static void add(JsonObject doc,JsonObject board,String parent){doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"peek:san\",\"domain\":\"player\",\"name\":\"视角值\",\"initial\":100}"));board.getAsJsonArray("nodes").add(peek(parent));board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+parent+"\",\"to\":\"peek\",\"port\":\"next\",\"mount\":true}"));}
    @Test void heldAndPlacedProfilesCompileAndRegisterDependenciesWithoutEvents(){
        var doc=ExternalPlacementCompilerTest.document();var board=ExternalPlacementCompilerTest.board(doc);add(doc,board,"changed");
        var original=doc.deepCopy();var product=ExternalContentCompiler.compile(doc,"place-test");var block=product.item().placements().values().iterator().next();var selected=block.canvas().resolve("","",new ExternalPlacementCompilerTest.Context(10));
        assertNotNull(selected.capabilities().peek());assertEquals(20,selected.capabilities().peek().values().getFirst().value());assertTrue(block.events().isEmpty());assertTrue(product.definitions().stream().anyMatch(d->d.id().toString().equals("peek:san")));assertEquals(original,doc);
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(20,List.of(product.item())));
        assertEquals(product.item(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item()),ItemBlueprint.class));
        var plain=ExternalContentCompilerTest.document();var b=ExternalContentCompilerTest.board(plain);plain.getAsJsonObject("privateContent").getAsJsonObject("studio").add("variables",new JsonArray());add(plain,b,"root");assertNotNull(ExternalContentCompiler.compile(plain,"board").item().resolve(new ExternalCanvasCompilerTest.Context()).capabilities().peek());
    }
    @Test void customSurfaceDuplicateAndMissingDefinitionsRejectWithoutLoss(){
        var f=peek("root");f.add("peekSurface",JsonParser.parseString("{\"mode\":\"model\",\"modelAsset\":\"a\",\"parts\":[\"p\"]}"));assertThrows(IllegalArgumentException.class,()->ExternalFunctions.capabilities(List.of(f)));f.remove("peekSurface");
        f.getAsJsonArray("peekOverrides").get(0).getAsJsonObject().addProperty("source","self");assertThrows(IllegalArgumentException.class,()->ExternalFunctions.capabilities(List.of(f)));
        f.getAsJsonArray("peekOverrides").get(0).getAsJsonObject().addProperty("source","observer");f.getAsJsonArray("peekOverrides").add(f.getAsJsonArray("peekOverrides").get(0).deepCopy());assertThrows(IllegalArgumentException.class,()->ExternalFunctions.capabilities(List.of(f)));
        assertThrows(IllegalArgumentException.class,()->ExternalPeekCompiler.validate(peek("root"),Map.of(),new HashSet<>()));
    }
    @Test void previewOverridesObserverButNotTargetAndNeverWritesBase(){
        var peek=new CanvasPeek(List.of(new CanvasPeek.Value(VariableDomain.PLAYER,"peek:san",20)));
        var base=new StudioDataInput.Context(){public boolean available(VariableDomain d){return true;}public boolean available(StudioDataInput.Subject s){return true;}public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(100);}public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return OptionalDouble.of(s.role()==StudioDataInput.Role.TARGET?70:100);}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}};
        var view=peek.view(base);var id=VariableId.parse("peek:san");assertEquals(20,view.variable(VariableDomain.PLAYER,id).orElseThrow());assertEquals(70,view.variable(new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.TARGET),id).orElseThrow());assertEquals(100,base.variable(VariableDomain.PLAYER,id).orElseThrow());
    }
    @Test void observedObjectOverridesUseTheirOwnDomainsAndNeverModifyObjects(){
        var doc=ExternalPlacementCompilerTest.document();var board=ExternalPlacementCompilerTest.board(doc);add(doc,board,"changed");
        var variables=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables");
        variables.add(JsonParser.parseString("{\"id\":\"peek:block\",\"domain\":\"block\",\"name\":\"方块值\",\"initial\":50}"));
        variables.add(JsonParser.parseString("{\"id\":\"peek:entity\",\"domain\":\"entity\",\"name\":\"生物值\",\"initial\":80}"));
        var f=board.getAsJsonArray("nodes").get(board.getAsJsonArray("nodes").size()-1).getAsJsonObject();
        f.getAsJsonArray("peekOverrides").add(JsonParser.parseString("{\"source\":\"self\",\"ref\":\"peek:block\",\"value\":4}"));
        f.getAsJsonArray("peekOverrides").add(JsonParser.parseString("{\"source\":\"self\",\"ref\":\"peek:entity\",\"value\":7}"));
        var original=doc.deepCopy();var product=ExternalContentCompiler.compile(doc,"place-test");
        var block=product.item().placements().values().iterator().next();
        var peek=block.canvas().resolve("","",new ExternalPlacementCompilerTest.Context(10)).capabilities().peek();
        assertEquals(List.of(VariableDomain.PLAYER,VariableDomain.BLOCK,VariableDomain.ENTITY),peek.values().stream().map(CanvasPeek.Value::domain).toList());
        assertEquals(original,doc);assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(41,List.of(product.item())));
        assertEquals(product.item(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item()),ItemBlueprint.class));
        for(int realValue:List.of(50,100)){
            var base=new StudioDataInput.Context(){public boolean available(VariableDomain d){return d==VariableDomain.BLOCK;}public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(realValue);}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}};
            var view=peek.view(base);assertEquals(4,view.variable(VariableDomain.BLOCK,VariableId.parse("peek:block")).orElseThrow());
            assertEquals(realValue,base.variable(VariableDomain.BLOCK,VariableId.parse("peek:block")).orElseThrow());
            assertTrue(view.variable(VariableDomain.ENTITY,VariableId.parse("peek:entity")).isEmpty());
        }
        assertEquals(7,peek.overrides().get(com.reality.core.rule.model.VariableReference.target(VariableId.parse("peek:entity"))));
    }
}
