package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;

import com.google.gson.*;
import com.reality.core.creator.content.EntityBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntitySharedBodyTest {
    @TempDir Path directory;
    private static JsonObject node(JsonObject doc,int index){return ExternalEntityCompilerTest.board(doc).getAsJsonArray("nodes").get(index).getAsJsonObject();}
    private static EntityBlueprint compile(JsonObject doc){return ExternalContentCompiler.compile(doc,"entity-content").entity();}
    private static void body(JsonObject doc,int index,String json){node(doc,index).add("sharedBody",JsonParser.parseString(json));}
    @Test void onePhysicalBodyIsInheritedAcrossObserverFormsWithoutMutatingSource(){
        var doc=ExternalEntityCompilerTest.document();body(doc,0,"{\"mode\":\"custom\",\"width\":2,\"height\":3}");var source=doc.deepCopy();var entity=compile(doc);
        assertEquals(new EntityBlueprint.SharedBody("custom",2,3),entity.sharedBody());assertEquals(source,doc);
        var a=entity.canvas().resolve("","",ExternalEntityCompilerTest.context(50,true));var b=entity.canvas().resolve("","",ExternalEntityCompilerTest.context(10,true));
        assertEquals(1,entity.properties(a).visual().scale());assertEquals(1.5,entity.properties(b).visual().scale());
        body(doc,3,"{\"mode\":\"custom\",\"width\":2,\"height\":3}");assertEquals(entity.sharedBody(),compile(doc).sharedBody());
        body(doc,3,"{\"mode\":\"custom\",\"width\":4,\"height\":3}");assertThrows(IllegalArgumentException.class,()->compile(doc));
        body(doc,3,"{\"mode\":\"inherit\"}");assertThrows(IllegalArgumentException.class,()->compile(doc));
    }
    @Test void budgetIsExplicitAndNeverLimitsVisualScaling(){
        var doc=ExternalEntityCompilerTest.document();node(doc,0).getAsJsonObject("props").addProperty("visualScale",100);assertEquals(100,compile(doc).properties().values().stream().mapToDouble(p->p.visual().scale()).max().orElseThrow());
        for(String json:List.of("{\"mode\":\"custom\",\"width\":0,\"height\":1}","{\"mode\":\"custom\",\"width\":1}","{\"mode\":\"other\"}","{\"mode\":\"inherit\",\"speed\":4}","{\"mode\":\"custom\",\"width\":1e300,\"height\":1}")){
            body(doc,0,json);assertThrows(IllegalArgumentException.class,()->compile(doc));
        }
        body(doc,0,"{\"mode\":\"custom\",\"width\":65,\"height\":1}");assertTrue(assertThrows(IllegalArgumentException.class,()->compile(doc)).getMessage().contains("未发布、未截断"));
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-1,0,Double.MIN_VALUE})assertThrows(IllegalArgumentException.class,()->new EntityBlueprint.SharedBody("custom",invalid,1));
        assertEquals(64,new EntityBlueprint.SharedBody("custom",64,64).width());
    }
    @Test void oldLibraryReadIsNonMutatingAndUpgradeBacksUpExactSource()throws Exception{
        var old=compile(ExternalEntityCompilerTest.document());var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new EntityBlueprintStore.Catalog(4,List.of(old))).getAsJsonObject();json.getAsJsonArray("entities").get(0).getAsJsonObject().remove("sharedBody");
        String source=json.toString();var file=directory.resolve("creator-entities.json");Files.writeString(file,source);var store=new EntityBlueprintStore(directory);
        assertEquals(EntityBlueprint.SharedBody.inherit(),store.find(old.id()).orElseThrow().sharedBody());assertEquals(source,Files.readString(file));
        var doc=ExternalEntityCompilerTest.document();body(doc,0,"{\"mode\":\"custom\",\"width\":2,\"height\":3}");var next=compile(doc);store.save(next,old);
        assertEquals(next,new EntityBlueprintStore(directory).find(next.id()).orElseThrow());assertEquals(EntityBlueprintStore.FORMAT,new EntityBlueprintStore(directory).catalog().format());
        try(var files=Files.list(directory)){var backup=files.filter(p->p.getFileName().toString().startsWith("creator-entities-v4-")).findFirst().orElseThrow();assertEquals(source,Files.readString(backup));}
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(4,List.of(next)));
    }
}
