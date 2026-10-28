package com.reality.common.resource.fallback;

import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceType;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Provides safe fallback assets when requested resources are missing or fail to download,
 * preventing client crashes.
 */
public class ResourceFallbackProvider {

    // 1x1 transparent PNG data
    private static final byte[] FALLBACK_PNG_1X1 = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4,
            (byte) 0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
            0x54, 0x78, (byte) 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, (byte) 0xB4, 0x00,
            0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, (byte) 0xAE,
            0x42, 0x60, (byte) 0x82
    };

    private static final String FALLBACK_CUBE_MODEL_JSON = """
            {
              "parent": "minecraft:block/cube_all",
              "textures": {
                "all": "minecraft:block/stone"
              }
            }
            """;

    public static byte[] getFallbackData(ResourceId id, ResourceType type) {
        Objects.requireNonNull(type, "type must not be null");
        return switch (type) {
            case TEXTURE -> FALLBACK_PNG_1X1;
            case MODEL -> FALLBACK_CUBE_MODEL_JSON.getBytes(StandardCharsets.UTF_8);
            case SOUND, DATA, OTHER -> new byte[0];
        };
    }
}
