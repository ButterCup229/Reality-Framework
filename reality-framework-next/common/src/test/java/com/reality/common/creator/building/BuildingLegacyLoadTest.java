package com.reality.common.creator.building;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingLegacyLoadTest {
    @TempDir Path data;
    private final Gson json = new Gson();
    private final BuildingScene.Pos pos = new BuildingScene.Pos(-1,64,2);

    private BuildingScene.Recording seed() {
        var config = new BuildingScene.Config(UUID.randomUUID().toString(),"旧建筑","minecraft:overworld",new BuildingScene.Box(pos,pos),0,List.of());
        return BuildingScene.Recording.empty(config).edit("base",pos,"minecraft:stone","minecraft:glass");
    }
    private Path write(BuildingScene.Recording r, JsonObject object)throws IOException {
        var root = data.resolve("building-scenes"); Files.createDirectories(root);
        var file = root.resolve(r.config().id()+".json");Files.writeString(file,object.toString());return file;
    }
    @Test void streamsAnyFieldOrderAndSharesEqualSlicesWithoutLinkingEdits()throws Exception {
        var r = seed();var old = new BuildingSceneStore.Entry(9,r,r,true);
        var tree = json.toJsonTree(old).getAsJsonObject();var reordered = new JsonObject();
        reordered.add("published",tree.remove("published"));tree.entrySet().forEach(e->reordered.add(e.getKey(),e.getValue()));
        var file = write(r,reordered);byte[] before = Files.readAllBytes(file);
        try(var store = new BuildingSceneStore(data)) {
            var entry = store.get(r.config().id());assertEquals(old,entry);assertSame(entry.draft(),entry.published());
            assertArrayEquals(before,Files.readAllBytes(file),"read does not rewrite the old file");
            var next = store.record(entry.draft().edit("base",pos,"minecraft:stone","minecraft:dirt"),9);
            assertEquals("minecraft:glass",next.published().base().get(pos.key()).block());
            store.flush();assertTrue(Files.readString(file).contains("\"storageFormat\":3"));
            try(var restored = new BuildingSceneStore(data)){assertEquals(next,restored.get(r.config().id()));}
        }
    }
    @Test void malformedNullMissingOriginalDuplicateAndTrailingDataNeverRewriteInput()throws Exception {
        var r = seed();var tree = json.toJsonTree(new BuildingSceneStore.Entry(1,r,null,false)).getAsJsonObject();
        String valid = tree.toString();var file = write(r,tree);
        var missing = tree.deepCopy();missing.getAsJsonObject("draft").add("original",new JsonObject());
        var nullMap = tree.deepCopy();nullMap.getAsJsonObject("draft").add("base",JsonNull.INSTANCE);
        var invalidCell = tree.deepCopy();invalidCell.getAsJsonObject("draft").getAsJsonObject("base").getAsJsonObject(pos.key()).addProperty("block","NOT:A BLOCK");
        String duplicated = valid.replace("\"base\":{", "\"base\":{\""+pos.key()+"\":{\"block\":\"minecraft:air\"},");
        for(String broken:List.of(valid.substring(0,valid.length()-20),missing.toString(),nullMap.toString(),invalidCell.toString(),duplicated,valid+"{}")) {
            Files.writeString(file,broken);var error=assertThrows(IOException.class,()->new BuildingSceneStore(data));
            assertTrue(error.getMessage().contains(file.getFileName().toString()));assertEquals(broken,Files.readString(file));
        }
    }
    @Test void manifestFormatCanBeLastAndSliceReferencesStillRoundTrip()throws Exception {
        var r = seed();BuildingSceneStore.Entry expected;
        try(var store = new BuildingSceneStore(data)){expected=store.publish(r,0);}
        var file=data.resolve("building-scenes").resolve(r.config().id()+".json");var manifest=JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        var format=manifest.remove("storageFormat");manifest.add("storageFormat",format);Files.writeString(file,manifest.toString());
        try(var store = new BuildingSceneStore(data)){assertEquals(expected,store.get(r.config().id()));}
    }
}
