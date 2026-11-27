package com.reality.common.creator.building;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingStartupStorageTest {
    @TempDir Path data;
    private String id;
    private Path manifest;

    private BuildingSceneStore.Entry fixture(boolean full) throws Exception {
        id=UUID.randomUUID().toString();
        var cfg=new BuildingScene.Config(id,"startup","minecraft:overworld",
                new BuildingScene.Box(new BuildingScene.Pos(-16,-16,-16),new BuildingScene.Pos(-1,-1,-1)),0,List.of());
        var original=new HashMap<String,BuildingScene.Cell>();var base=new HashMap<String,BuildingScene.Cell>();
        for(int x=-16;x<0;x++)for(int y=-16;y<0;y++)for(int z=-16;z<0;z++){
            if(!full&&(x+y+z)%3!=0)continue;
            String key=x+","+y+","+z;
            original.put(key,new BuildingScene.Cell("minecraft:air"));base.put(key,new BuildingScene.Cell("minecraft:stone"));
        }
        manifest=data.resolve("building-scenes").resolve(id+".json");
        try(var store=new BuildingSceneStore(data)){
            return store.publish(BuildingScene.Recording.empty(cfg).capture("base",original,base),0);
        }
    }
    private JsonObject json() throws Exception {return JsonParser.parseString(Files.readString(manifest)).getAsJsonObject();}
    private void write(JsonObject json) throws Exception {Files.writeString(manifest,json.toString());}

    @Test void fullAndSparseSlicesRoundTripWithBothSnapshots() throws Exception {
        for(boolean full:List.of(false,true)){
            var expected=fixture(full);
            try(var store=new BuildingSceneStore(data)){var actual=store.get(id);assertEquals(expected,actual);assertSame(actual.draft(),actual.published());}
        }
    }
    @Test void sparseOriginalMustContainEveryExactCoordinate() throws Exception {
        fixture(false);var root=json();var refs=root.getAsJsonObject("draft").getAsJsonObject("original");
        String ref=refs.entrySet().iterator().next().getValue().getAsString();
        var file=data.resolve("building-scenes").resolve(id+".slices").resolve(ref+".json");
        var part=JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        part.getAsJsonArray("positions").remove(0);Files.writeString(file,part.toString());
        var error=assertThrows(IOException.class,()->new BuildingSceneStore(data));
        assertTrue(error.getMessage().contains("建筑分片缺少原始坐标"));
    }
    @Test void completeTargetCannotHideAMissingOriginalCell() throws Exception {
        fixture(true);var refs=json().getAsJsonObject("draft").getAsJsonObject("original");
        var file=data.resolve("building-scenes").resolve(id+".slices").resolve(refs.get("-1,-1,-1").getAsString()+".json");
        var part=JsonParser.parseString(Files.readString(file)).getAsJsonObject();var positions=new JsonArray();
        for(int i=0;i<4095;i++)positions.add(i);part.add("positions",positions);Files.writeString(file,part.toString());
        var error=assertThrows(IOException.class,()->new BuildingSceneStore(data));
        assertTrue(error.getMessage().contains("建筑分片缺少原始坐标"));
    }
    @Test void reusedReferenceCannotClaimAnotherSection() throws Exception {
        fixture(true);var root=json();var base=root.getAsJsonObject("draft").getAsJsonObject("base");
        String ref=base.remove("-1,-1,-1").getAsString();base.addProperty("0,0,0",ref);write(root);
        assertThrows(IOException.class,()->new BuildingSceneStore(data));
    }
    @Test void publicationMetadataAndDistinctCellsAreNotReplacedByDraft() throws Exception {
        var expected=fixture(true);var root=json();
        root.getAsJsonObject("published").getAsJsonObject("config").addProperty("name","published distinct");
        var draft=root.getAsJsonObject("draft");draft.add("base",draft.get("original").deepCopy());write(root);
        try(var store=new BuildingSceneStore(data)){
            var actual=store.get(id);assertEquals("startup",actual.draft().config().name());
            assertEquals("published distinct",actual.published().config().name());
            assertEquals(expected.draft().original(),actual.draft().base());
            assertEquals(expected.published().base(),actual.published().base());
        }
    }
}
