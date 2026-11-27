package com.reality.common.creator.building;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingInventoryModeTest {
    @TempDir Path directory;
    @Test void legacyDefaultsAndInvalidValues(){
        var p=new BuildingScene.Pos(0,64,0);var config=new BuildingScene.Config(UUID.randomUUID().toString(),"legacy","minecraft:overworld",new BuildingScene.Box(p,p),0,List.of());
        assertFalse(config.isolatedInventory("base"));var json=new Gson().toJsonTree(config).getAsJsonObject();json.remove("inventoryMode");
        assertFalse(new Gson().fromJson(json,BuildingScene.Config.class).isolatedInventory("base"));
        json.addProperty("inventoryMode","player");assertThrows(RuntimeException.class,()->new Gson().fromJson(json,BuildingScene.Config.class));
    }
    @Test void persistedModesAndCardDeletionPreserveIndependentRoot()throws Exception{
        var p=new BuildingScene.Pos(0,64,0);var box=new BuildingScene.Box(p,p);String phase=UUID.randomUUID().toString();
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"private","minecraft:overworld",box,0,List.of(new BuildingScene.Phase(phase,"shared",1,"all",List.of(),box,true,"view","shared")),new BuildingScene.Flow(List.of(),List.of()),true,false,"view","card");
        var data=BuildingScene.Recording.empty(config).edit("base",p,"minecraft:air","minecraft:chest");
        try(var store=new BuildingSceneStore(directory)){store.record(data,0);store.flush();}
        try(var store=new BuildingSceneStore(directory)){var saved=store.get(config.id()).draft();assertTrue(saved.config().isolatedInventory("base"));assertFalse(saved.config().isolatedInventory(phase));assertTrue(saved.removeCards(Set.of(phase)).config().isolatedInventory("base"));}
    }
}
