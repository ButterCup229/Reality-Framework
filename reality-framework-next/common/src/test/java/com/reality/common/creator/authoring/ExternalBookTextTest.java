package com.reality.common.creator.authoring;

import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.BookContent;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalBookTextTest {
    static JsonObject document(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"book-test","name":"默认内容名","nodes":[
      {"id":"root","type":"object","name":"给编辑者的用途说明","kind":"item","props":{"appearance":"minecraft:paper"}},
      {"id":"name","type":"function","ability":"name","parentId":"root","enabled":true,"params":{"displayName":"探索日志","description":"第一行\\n第二行"}},
      {"id":"book","type":"function","ability":"book","parentId":"root","enabled":true,"params":{"editable":false},"pages":["第一页","第二页"]}],
      "edges":[{"from":"root","to":"name","port":"next","mount":true},{"from":"root","to":"book","port":"next","mount":true}]}]}}}}
      """).getAsJsonObject();}
    static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    @Test void mountedTextDoesNotRenameAuthorCardOrGrantEvents(){
        var d=document();var before=d.toString();var item=ExternalContentCompiler.compile(d,"book-test").item();
        var view=item.resolve(new ExternalCanvasCompilerTest.Context());
        assertEquals("给编辑者的用途说明",view.stateName());assertEquals("探索日志",view.name());assertEquals("第一行\n第二行",view.description());
        assertEquals(List.of("第一页","第二页"),view.capabilities().book().pages());assertFalse(view.capabilities().book().editable());
        assertEquals(0,item.events().size());assertFalse(item.requiresIndividual());assertEquals(before,d.toString());
        var copy=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class);
        assertEquals(item,copy);assertEquals(view,copy.resolve(new ExternalCanvasCompilerTest.Context()));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(42,List.of(item)));
        assertEquals(List.of(item),new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)).items());
        assertEquals(view.name(),CanvasBudgetView.selected(item.canvas(),view.stateId(),item.name(),"").name());
    }
    @Test void editableBooksRequireIndividualItemsAndNamesArePresentOrAbsent(){
        var d=document();var nodes=board(d).getAsJsonArray("nodes");nodes.get(1).getAsJsonObject().addProperty("enabled",false);nodes.get(2).getAsJsonObject().getAsJsonObject("params").addProperty("editable",true);
        var item=ExternalContentCompiler.compile(d,"book-test").item();assertTrue(item.requiresIndividual());
        nodes.get(1).getAsJsonObject().addProperty("enabled",true);assertEquals(item,ExternalContentCompiler.compile(d,"book-test").item());nodes.remove(1);board(d).getAsJsonArray("edges").remove(0);assertEquals("默认内容名",ExternalContentCompiler.compile(d,"book-test").item().resolve(new ExternalCanvasCompilerTest.Context()).name());
    }
    @Test void rejectedContentsNeverSilentlyTruncateOrDiscardBranches(){
        assertThrows(IllegalArgumentException.class,()->new BookContent(List.of(),false));
        assertThrows(IllegalArgumentException.class,()->new BookContent(List.of("字".repeat(1025)),false));
        assertThrows(IllegalArgumentException.class,()->new BookContent(Collections.nCopies(101,""),false));
        assertThrows(IllegalArgumentException.class,()->new BookContent(Collections.nCopies(20,"字".repeat(1024)),true));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprint.Capabilities(new ItemBlueprint.Food(1,0,1,true,true),null,null,Set.of(),null,null,null,new BookContent(List.of(""),false)));
        var d=document();board(d).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"name\",\"to\":\"book\",\"port\":\"next\"}"));assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"book-test"));
    }
    @Test void entityNameMountIsIndependentFromCardLabel(){
        var d=document();var b=board(d);b.getAsJsonArray("nodes").remove(2);b.getAsJsonArray("edges").remove(1);
        var root=b.getAsJsonArray("nodes").get(0).getAsJsonObject();root.addProperty("kind","entity");root.getAsJsonObject("props").addProperty("appearance","minecraft:pig");
        var entity=ExternalContentCompiler.compile(d,"book-test").entity();var selected=entity.canvas().resolve(entity.name(),"",new ExternalCanvasCompilerTest.Context());
        assertEquals("探索日志",selected.name());assertEquals("给编辑者的用途说明",selected.stateName());assertEquals("第一行\n第二行",selected.description());
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(20,List.of(entity)));
        assertEquals(List.of(entity),new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(entity)).entities());
    }
}
