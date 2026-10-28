package com.reality.core.creator.player;

import com.reality.core.creator.graph.StudioDataInput;

import java.util.UUID;

/** An exact player identity, never a command selector or a display-name match. */
public final class PlayerIdentity {
    public static final String INPUT_PREFIX="reality_player_id:";
    public static boolean input(StudioDataInput ref){return ref.kind()==StudioDataInput.Kind.BUILTIN&&ref.source()==com.reality.core.variable.VariableDomain.PLAYER&&ref.key().startsWith(INPUT_PREFIX);}
    public static java.util.OptionalDouble read(String key,UUID id,String name){if(!key.startsWith(INPUT_PREFIX)||id==null)return java.util.OptionalDouble.empty();return java.util.OptionalDouble.of(matches(normalize(key.substring(INPUT_PREFIX.length())),id,name)?1:0);}
    public static String normalize(String value) {
        if (value == null || value.isEmpty()) return "";
        int len = value.length();
        if (len == 32 && isHex(value)) {
            value = value.substring(0,8)+"-"+value.substring(8,12)+"-"+value.substring(12,16)+"-"+value.substring(16,20)+"-"+value.substring(20);
            return UUID.fromString(value).toString();
        }
        if (len == 36 && isUuidString(value)) {
            return UUID.fromString(value).toString();
        }
        if (len >= 1 && len <= 16 && isUsername(value)) {
            return value;
        }
        throw new IllegalArgumentException("玩家 ID 请填写游戏用户名或完整 UUID，不是显示名称、选择器或皮肤网址");
    }
    public static boolean matches(String selector, UUID id, String name) {
        if (selector == null || selector.isEmpty()) {
            return true;
        }
        if (id == null) {
            return false;
        }
        if (name != null && selector.equalsIgnoreCase(name)) {
            return true;
        }
        if (selector.length() == 36 && selector.equalsIgnoreCase(id.toString())) {
            return true;
        }
        return false;
    }
    private static boolean isHex(String s) {
        for (int i = 0; i < 32; i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return true;
    }
    private static boolean isUuidString(String s) {
        if (s.charAt(8) != '-' || s.charAt(13) != '-' || s.charAt(18) != '-' || s.charAt(23) != '-') {
            return false;
        }
        for (int i = 0; i < 36; i++) {
            if (i == 8 || i == 13 || i == 18 || i == 23) continue;
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return true;
    }
    private static boolean isUsername(String s) {
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_')) {
                return false;
            }
        }
        return true;
    }
    private PlayerIdentity() {}
}
