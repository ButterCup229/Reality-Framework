package com.reality.common.creator.authoring;

import com.google.gson.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEmptyTriggerDraftsTest {
    private JsonObject board(JsonObject state){return state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private void addEmptyBranch(JsonObject b){
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
            {"id":"empty","type":"trigger","event":"","draftChildren":[{"id":"blank"}]}
            """));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"empty\",\"port\":\"next\"}"));
    }
    @Test void emptyBranchDoesNotBypassTheRealEventOrChangeAuthoring(){
        var state=ExternalRuleCompilerTest.document();var b=board(state);addEmptyBranch(b);
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"empty\",\"to\":\"out\",\"port\":\"next\"}"));
        var original=state.deepCopy();var result=ExternalRuleCompiler.compile(state,"daily");
        assertEquals("day",result.rule().event());assertEquals(1,result.rule().program().events().size());assertEquals(original,state);
    }
    @Test void exclusiveDownstreamAndPrefixAreNotExecutedAndOtherOrphansRemain(){
        var state=ExternalRuleCompilerTest.document();var b=board(state);addEmptyBranch(b);
        var out=b.getAsJsonArray("nodes").get(3).deepCopy().getAsJsonObject();out.addProperty("id","inactive-out");b.getAsJsonArray("nodes").add(out);
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"empty\",\"to\":\"inactive-out\",\"port\":\"next\"}"));
        var orphan=out.deepCopy();orphan.addProperty("id","unrelated-orphan");b.getAsJsonArray("nodes").add(orphan);
        var lowered=board(ExternalDraftNormalizer.normalize(state));var ids=lowered.getAsJsonArray("nodes").asList().stream().map(v->v.getAsJsonObject().get("id").getAsString()).toList();
        assertFalse(ids.contains("empty"));assertFalse(ids.contains("inactive-out"));assertTrue(ids.contains("unrelated-orphan"));
        assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(state,"daily"));
    }
    @Test void missingOrUnknownEventIsNotSilentlyTreatedAsAnEmptyDraft(){
        var state=ExternalRuleCompilerTest.document();var trigger=board(state).getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.remove("event");
        assertEquals(4,board(ExternalDraftNormalizer.normalize(state)).getAsJsonArray("nodes").size());
        assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(state,"daily"));
        for(var event:List.of(JsonNull.INSTANCE,new JsonPrimitive("unknown"))){
            trigger.add("event",event);
            assertEquals(4,board(ExternalDraftNormalizer.normalize(state)).getAsJsonArray("nodes").size());
            assertThrows(RuntimeException.class,()->ExternalRuleCompiler.compile(state,"daily"));
        }
    }
    @Test void deletedLastEffectIsInertAndPreservesTheOriginalShell(){
        var state=ExternalRuleCompilerTest.document();var b=board(state);var output=b.getAsJsonArray("nodes").get(3).getAsJsonObject();
        var blank=output.deepCopy();blank.addProperty("id","empty-effect");blank.addProperty("emptyEffect",true);
        b.getAsJsonArray("nodes").add(blank);
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"empty-effect\",\"port\":\"next\"}"));
        var original=state.deepCopy();var result=ExternalRuleCompiler.compile(state,"daily");
        assertEquals("day",result.rule().event());assertEquals(original,state);
        assertEquals(4,board(ExternalDraftNormalizer.normalize(state)).getAsJsonArray("nodes").size());
        blank.addProperty("emptyEffect","true");
        assertEquals(5,board(ExternalDraftNormalizer.normalize(state)).getAsJsonArray("nodes").size(),"only explicit boolean true is an empty shell");
    }
}
