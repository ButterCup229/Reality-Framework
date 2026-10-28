package com.reality.neoforge.client.refresh;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class ProgressiveRenderResourcesTest {
    @Test void clientMixinRegistrationHasNoInstantRenderHooksAndEveryEntryExists() throws Exception {
        var loader = getClass().getClassLoader();
        try (var stream = loader.getResourceAsStream("reality.client.mixins.json")) {
            assertNotNull(stream);
            var manifest = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var prefix = manifest.get("package").getAsString().replace('.', '/') + "/";
            for (var entry : manifest.getAsJsonArray("client")) {
                var name = entry.getAsString();
                assertFalse(name.startsWith("Instant"), name);
                assertNotNull(loader.getResource(prefix + name.replace('.', '/') + ".class"), name);
            }
        }
    }

    @Test void translatedSettingsDoNotAdvertiseRemovedPresentationModes() throws Exception {
        for (var language : new String[]{"zh_cn", "en_us"}) {
            try (var stream = getClass().getClassLoader().getResourceAsStream("assets/reality/lang/" + language + ".json")) {
                assertNotNull(stream);
                var labels = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                assertFalse(labels.has("reality.configuration.buildingSwitchMode"));
                assertFalse(labels.has("reality.configuration.switch.instant"));
                assertFalse(labels.has("reality.configuration.buildingInstantMaxWaitMillis"));
                assertTrue(labels.has("reality.configuration.buildingRefreshSectionsPerTick"));
            }
        }
    }
}
