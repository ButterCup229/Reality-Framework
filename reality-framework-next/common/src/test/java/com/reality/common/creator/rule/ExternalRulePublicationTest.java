package com.reality.common.creator.rule;

import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;
import com.reality.common.creator.player.PlayerBehaviorTimeTest;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRulePublicationTest {
    @Test void uploadDefaultsOffAndPreservesLiveSwitchNeverTheDraftSwitch(){
        var draft=PlayerBehaviorTimeTest.draft();var before=draft.deepCopy();var empty=new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,0,List.of());
        assertFalse(PlayerBehaviorTimeTest.board(ExternalRulePublication.prepareUpload(draft,"behavior",empty)).get("enabled").getAsBoolean());
        var rule=ExternalPlayerRuleCompiler.compile(draft,"behavior").rule();assertEquals(rule.id(),ExternalRulePublication.identity("behavior"));
        for(boolean live:List.of(false,true))for(boolean authored:List.of(false,true)){
            PlayerBehaviorTimeTest.board(draft).addProperty("enabled",authored);
            var uploaded=ExternalRulePublication.prepareUpload(draft,"behavior",new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,0,List.of(rule.enabled(live))));
            assertEquals(live,PlayerBehaviorTimeTest.board(uploaded).get("enabled").getAsBoolean());assertEquals(authored,PlayerBehaviorTimeTest.board(draft).get("enabled").getAsBoolean());
        }
        PlayerBehaviorTimeTest.board(draft).addProperty("enabled",true);assertEquals(before,draft);
    }
    @Test void liveMappingUsesIdNotEditableNames(){
        var draft=PlayerBehaviorTimeTest.draft();var catalog=JsonParser.parseString("{\"rules\":[{\"id\":\"external:"+ExternalRulePublication.identity("behavior")+"\",\"name\":\"Old name\"},{\"id\":\"external:"+UUID.randomUUID()+"\",\"name\":\"玩家行为\"}]}").getAsJsonObject();
        ExternalRulePublication.attachBoardIds(catalog,draft);var rows=catalog.getAsJsonArray("rules");assertEquals("behavior",rows.get(0).getAsJsonObject().get("boardId").getAsString());assertFalse(rows.get(1).getAsJsonObject().has("boardId"));
    }
}
