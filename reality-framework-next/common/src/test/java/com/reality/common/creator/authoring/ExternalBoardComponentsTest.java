package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRulePublication;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalBoardComponentsTest {
    @Test void authoredPlayerBuffAndItemUseRegression()throws Exception{
        try(var input=getClass().getResourceAsStream("/creator/independent-player-item.json")){
            var state=JsonParser.parseString(new String(Objects.requireNonNull(input).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            String board="f2396313-4f51-41d4-8a25-0b7f6ce9edff";
            var player=ExternalBoardComponents.select(state,board,"d54faed3-a1ce-4c87-90a4-8311c9d0981c");
            assertNotNull(ExternalPlayerRuleCompiler.compile(player.state(),player.boardId()).rule());
            var item=ExternalBoardComponents.select(state,board,"de459897-6c1c-433f-b03b-c78be352ebb8");
            assertNotNull(ExternalContentCompiler.compile(item.state(),item.boardId()).item());
        }
    }
    static final String BOARD="42f1384f-c085-448f-9000-000000000001";
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"qa:count","domain":"world","initial":0}],"canvas":{"boards":[{
        "id":"42f1384f-c085-448f-9000-000000000001","primaryEntryId":"p","name":"独立规则","enabled":true,"values":{},"nodes":[
        {"id":"p","type":"object","kind":"player","name":"玩家","props":{}},
        {"id":"join","type":"trigger","event":"join"},{"id":"p-out","type":"effect","effect":"add","target":"world","ref":"qa:count","value":1},
        {"id":"i","type":"object","kind":"item","name":"物品","props":{"appearance":"minecraft:stick"}},
        {"id":"use","type":"function","ability":"use","parentId":"i","enabled":true,"params":{}},
        {"id":"i-out","type":"effect","effect":"add","target":"world","ref":"qa:count","value":2}],
        "edges":[{"from":"p","to":"join","port":"next"},{"from":"join","to":"p-out","port":"next"},
        {"from":"i","to":"use","port":"next","mount":true},{"from":"use","to":"i-out","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    static JsonObject board(JsonObject state){return ExternalBoardComponents.boards(state).get(0).getAsJsonObject();}
    @Test void compilesMixedIndependentRulesWithOriginalIdentityAndNoAuthorMutation(){
        var state=document();var before=state.deepCopy();var p=ExternalBoardComponents.select(state,BOARD,"p");var i=ExternalBoardComponents.select(state,BOARD,"i");
        assertEquals(BOARD,p.boardId());assertNotEquals(BOARD,i.boardId());assertNotNull(UUID.fromString(i.boardId()));
        assertNotNull(ExternalRuleCompiler.compile(p.state(),p.boardId()).rule());assertNotNull(ExternalContentCompiler.compile(i.state(),i.boardId()).item());assertEquals(before,state);
        assertEquals(3,board(p.state()).getAsJsonArray("nodes").size());assertEquals(3,board(i.state()).getAsJsonArray("nodes").size());
    }
    @Test void sameTypeComponentsCompileIndependently(){
        var state=document();var b=board(state);b.getAsJsonArray("nodes").asList().removeIf(n->Set.of("i","use","i-out").contains(n.getAsJsonObject().get("id").getAsString()));b.getAsJsonArray("edges").asList().removeIf(e->Set.of("i","use").contains(e.getAsJsonObject().get("from").getAsString()));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"q\",\"type\":\"object\",\"kind\":\"player\",\"props\":{}}"));b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"q-event\",\"type\":\"trigger\",\"event\":\"jump\"}"));b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"q-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"qa:count\",\"value\":3}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"q\",\"to\":\"q-event\",\"port\":\"next\"}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"q-event\",\"to\":\"q-out\",\"port\":\"next\"}"));
        var p=ExternalBoardComponents.select(state,BOARD,"p");var q=ExternalBoardComponents.select(state,BOARD,"q");assertNotEquals(ExternalRuleCompiler.compile(p.state(),p.boardId()).rule().id(),ExternalRuleCompiler.compile(q.state(),q.boardId()).rule().id());
    }
    @Test void stableAcrossReorderUnrelatedEditsAndPrimaryDeletion(){
        var state=document();String id=ExternalBoardComponents.select(state,BOARD,"i").boardId();Collections.reverse(board(state).getAsJsonArray("nodes").asList());assertEquals(id,ExternalBoardComponents.select(state,BOARD,"i").boardId());
        board(state).getAsJsonArray("nodes").asList().removeIf(n->Set.of("p","join","p-out").contains(n.getAsJsonObject().get("id").getAsString()));board(state).getAsJsonArray("edges").asList().removeIf(e->Set.of("p","join").contains(e.getAsJsonObject().get("from").getAsString()));assertEquals(id,ExternalBoardComponents.select(state,BOARD,"i").boardId());
    }
    @Test void noSilentChoiceAndConnectedMultipleRootsStillRejected(){
        var state=document();assertThrows(IllegalArgumentException.class,()->ExternalBoardComponents.select(state,BOARD,null));assertThrows(IllegalArgumentException.class,()->ExternalBoardComponents.select(state,BOARD,"join"));
        board(state).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"p\",\"to\":\"i-out\",\"port\":\"next\"}"));assertThrows(IllegalArgumentException.class,()->ExternalBoardComponents.select(state,BOARD,"p"));
    }
    @Test void mapsBothStoredIdentitiesToAuthoredBoardAndEntry(){
        var state=document();var catalog=new JsonObject();var rows=new JsonArray();catalog.add("rules",rows);
        for(String entry:List.of("p","i")){String id=ExternalBoardComponents.select(state,BOARD,entry).boardId();var row=new JsonObject();row.addProperty("id",entry.equals("p")?"external:"+ExternalRulePublication.identity(id):"content:"+UUID.nameUUIDFromBytes(("reality:external-content:"+id).getBytes(java.nio.charset.StandardCharsets.UTF_8)));rows.add(row);}
        ExternalRulePublication.attachBoardIds(catalog,state);for(int index=0;index<2;index++){assertEquals(BOARD,rows.get(index).getAsJsonObject().get("boardId").getAsString());assertEquals(index==0?"p":"i",rows.get(index).getAsJsonObject().get("entryId").getAsString());}
    }

    @Test void selectedStateCanBeEditedWithoutMutatingOtherBoardsOrDraftMetadata() {
        var state = document();
        var otherBoard = board(state).deepCopy();
        otherBoard.addProperty("id", "other");
        ExternalBoardComponents.boards(state).add(otherBoard);
        state.add("metadata", JsonParser.parseString("{\"labels\":[1]}"));
        var before = state.deepCopy();

        var selected = ExternalBoardComponents.select(state, BOARD, "i").state();
        selected.getAsJsonObject("metadata").getAsJsonArray("labels").add(2);
        var studio = selected.getAsJsonObject("privateContent").getAsJsonObject("studio");
        studio.getAsJsonArray("variables").get(0).getAsJsonObject().addProperty("initial", 5);
        board(selected).getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("name", "renamed");
        ExternalBoardComponents.boards(selected).get(1).getAsJsonObject().getAsJsonArray("nodes").remove(0);
        assertEquals(before, state);
    }

    @Test void selectingOneRuleStillValidatesLinksOnTheOtherRule() {
        var state = document();
        board(state).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"i\",\"to\":\"missing\"}"));
        var error = assertThrowsExactly(IllegalArgumentException.class,
                () -> ExternalBoardComponents.select(state, BOARD, "p"));
        assertEquals("连线或挂载指向不存在的卡片", error.getMessage());
    }
}
