package com.reality.common.realityitem;

import com.reality.core.realityitem.*;
import com.reality.core.rule.model.TargetKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class ItemStorageSafetyTest {
    @TempDir Path dir;
    private RealityItemDefinition item(String id) {
        return RealityItemDefinition.builder(RealityItemId.parse(id),TargetKey.parse("minecraft:stick")).build();
    }
    @Test void samePathInDifferentNamespacesNeverOverwrites() throws Exception {
        var store = new JsonRealityItemStore(dir);
        store.save(item("first:shared")); store.save(item("second:shared"));
        assertEquals(2,store.loadAllStrict().size());
        store.save(item("first:shared"));
        assertEquals(2,store.loadAllStrict().size());
    }
    @Test void corruptFileRejectsWholeStrictReloadAndRemainsUnchanged() throws Exception {
        var store = new JsonRealityItemStore(dir); store.save(item("first:shared"));
        var broken = dir.resolve("broken.json"); Files.writeString(broken,"{broken");
        assertThrows(IOException.class,store::loadAllStrict);
        assertEquals("{broken",Files.readString(broken));
    }
    @Test void unknownBehaviorDoesNotBecomeNone() {
        var json = JsonRealityItemStore.serialize(item("first:shared"));
        json.getAsJsonObject("behavior").addProperty("useType","FUTURE_UNKNOWN");
        assertThrows(IllegalArgumentException.class,() -> JsonRealityItemStore.deserialize(json));
    }
}
