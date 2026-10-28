package com.reality.common.placedobject;

import com.reality.core.realityitem.RealityItemId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PlacedRealityObjectStore Tests")
class PlacedRealityObjectStoreTest {
    @Test void failedReloadPreservesLastGoodMap() throws Exception {
        var path = tempDir.resolve("placed.json");
        var store = new PlacedRealityObjectStore(path);
        var placed = new PlacedRealityObject("minecraft:overworld",1,2,3,RealityItemId.parse("test:item"),UUID.randomUUID(),0,"");
        store.putAndSave(placed);
        Files.writeString(path,"{\"version\":1,\"placed_objects\":[{}]}");
        assertThrows(IOException.class,store::load);
        assertEquals(placed,store.get("minecraft:overworld",1,2,3));
    }
    @Test void failedRemovalRollsBackMemory() throws Exception {
        var path = tempDir.resolve("placed.json");
        var failing=new boolean[1];var attempts=new int[1];
        var store = new PlacedRealityObjectStore(path,(temporary,target,options)->{if(failing[0]){attempts[0]++;throw new java.nio.file.AccessDeniedException(target.toString());}Files.move(temporary,target,options);});
        var placed = new PlacedRealityObject("minecraft:overworld",1,2,3,RealityItemId.parse("test:item"),UUID.randomUUID(),0,"");
        store.putAndSave(placed);
        var bytes=Files.readAllBytes(path);failing[0]=true;
        assertThrows(IOException.class,() -> store.removeAndSave("minecraft:overworld",1,2,3));
        assertEquals(placed,store.get("minecraft:overworld",1,2,3));
        assertArrayEquals(bytes,Files.readAllBytes(path));assertEquals(4,attempts[0]);
    }

    @Test void transientLockRetriesOnlyRenameAndIgnoresLegacyTemporaryName()throws Exception{
        var path=tempDir.resolve("placed.json");Files.createDirectory(tempDir.resolve("placed.json.tmp"));var attempts=new int[1];var sources=new java.util.HashSet<Path>();
        var store=new PlacedRealityObjectStore(path,(temporary,target,options)->{sources.add(temporary);if(++attempts[0]<3)throw new java.nio.file.AccessDeniedException(target.toString());Files.move(temporary,target,options);});
        var placed=new PlacedRealityObject("minecraft:overworld",1,2,3,RealityItemId.parse("test:item"),UUID.randomUUID(),0,"");store.putAndSave(placed);
        var reopened=new PlacedRealityObjectStore(path);reopened.load();assertEquals(placed,reopened.get("minecraft:overworld",1,2,3));assertEquals(3,attempts[0]);assertEquals(1,sources.size());assertTrue(Files.isDirectory(tempDir.resolve("placed.json.tmp")));
    }

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Should save and reload placed reality objects correctly")
    void testSaveAndLoad() throws IOException {
        Path storePath = tempDir.resolve("reality/data/placed_objects.json");
        PlacedRealityObjectStore store = new PlacedRealityObjectStore(storePath);

        RealityItemId itemId = RealityItemId.parse("reality:cursed_totem");
        UUID playerId = UUID.randomUUID();

        PlacedRealityObject obj1 = new PlacedRealityObject(
                "minecraft:overworld", 100, 64, -200, itemId, playerId, 12345L, "{}"
        );
        PlacedRealityObject obj2 = new PlacedRealityObject(
                "minecraft:the_nether", 50, 70, 50, itemId, playerId, 67890L, "{\"custom\":true}"
        );

        store.put(obj1);
        store.put(obj2);

        assertEquals(2, store.size());
        assertEquals(obj1, store.get("minecraft:overworld", 100, 64, -200));
        assertEquals(obj2, store.get("minecraft:the_nether", 50, 70, 50));

        // Save to disk
        store.save();
        assertTrue(Files.exists(storePath));

        // Load into new store instance
        PlacedRealityObjectStore loadedStore = new PlacedRealityObjectStore(storePath);
        loadedStore.load();

        assertEquals(2, loadedStore.size());
        PlacedRealityObject loadedObj1 = loadedStore.get("minecraft:overworld", 100, 64, -200);
        assertNotNull(loadedObj1);
        assertEquals("minecraft:overworld", loadedObj1.dimension());
        assertEquals(100, loadedObj1.x());
        assertEquals(64, loadedObj1.y());
        assertEquals(-200, loadedObj1.z());
        assertEquals(itemId, loadedObj1.itemId());
        assertEquals(playerId, loadedObj1.placedBy());
        assertEquals(12345L, loadedObj1.placedGameTime());
        assertEquals("{}", loadedObj1.instanceData());

        PlacedRealityObject loadedObj2 = loadedStore.get("minecraft:the_nether", 50, 70, 50);
        assertNotNull(loadedObj2);
        assertEquals("{\"custom\":true}", loadedObj2.instanceData());
    }

    @Test
    @DisplayName("Should support remove and return null when absent")
    void testRemove() {
        Path storePath = tempDir.resolve("placed_objects.json");
        PlacedRealityObjectStore store = new PlacedRealityObjectStore(storePath);

        RealityItemId itemId = RealityItemId.parse("reality:cursed_totem");
        UUID playerId = UUID.randomUUID();
        PlacedRealityObject obj = new PlacedRealityObject(
                "minecraft:overworld", 10, 20, 30, itemId, playerId, 100L, ""
        );

        store.put(obj);
        assertEquals(1, store.size());

        PlacedRealityObject removed = store.remove("minecraft:overworld", 10, 20, 30);
        assertEquals(obj, removed);
        assertEquals(0, store.size());
        assertNull(store.get("minecraft:overworld", 10, 20, 30));

        assertNull(store.remove("minecraft:overworld", 10, 20, 30));
    }

    @Test
    @DisplayName("Empty file or non-existent file loads gracefully")
    void testLoadEmptyOrNonExistent() throws IOException {
        Path storePath = tempDir.resolve("does_not_exist.json");
        PlacedRealityObjectStore store = new PlacedRealityObjectStore(storePath);
        store.load();
        assertEquals(0, store.size());
    }
}
