package com.reality.core.creator.appearance;

/** References an installed YSM model, never a file path, URL or bundled encrypted asset. */
public record YsmSkin(String model, String texture) {
    public YsmSkin {
        validate(model, "YSM 模型 ID");
        validate(texture, "YSM 贴图名称");
    }

    private static void validate(String value, String label) {
        if (value == null || value.isBlank() || value.length() > 128
                || !value.equals(value.strip()) || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException(label + "需要 1–128 字符的已安装名称");
    }
}
