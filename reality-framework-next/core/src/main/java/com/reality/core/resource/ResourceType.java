package com.reality.core.resource;

import java.util.Locale;

/**
 * Types of custom resources distributed by the framework.
 */
public enum ResourceType {
    TEXTURE,
    MODEL,
    SOUND,
    DATA,
    OTHER;

    public static ResourceType fromPath(String path) {
        if (path == null) {
            return OTHER;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            return TEXTURE;
        }
        if (lower.endsWith(".json") || lower.endsWith(".bbmodel")) {
            return MODEL;
        }
        if (lower.endsWith(".ogg") || lower.endsWith(".wav")) {
            return SOUND;
        }
        if (lower.endsWith(".properties") || lower.endsWith(".lang") || lower.endsWith(".txt")) {
            return DATA;
        }
        return OTHER;
    }
}
