package com.reality.common.creator.graph;

import com.google.gson.JsonObject;

/** Shared field reading for authored graphs and their source snapshots. */
public final class DraftFields {
    private DraftFields() {}

    public static String text(JsonObject object, String key, String fallback) {
        return object.has(key) ? object.get(key).getAsString() : fallback;
    }
}
