package com.reality.common.script.javascript;

import java.util.Locale;

public enum JavaScriptRole {
    ACTOR, TARGET, OBSERVER, WORLD, SELF;
    public String wireName() { return name().toLowerCase(Locale.ROOT); }
    public static JavaScriptRole fromWire(String value) {
        for (var role : values()) if (role.wireName().equals(value)) return role;
        throw new IllegalArgumentException("UNKNOWN_SCRIPT_ROLE");
    }
}
