package com.reality.core.variable;

import com.reality.core.holder.HolderType;

/** Ownership is independent from the subject reading the value in a rule. */
public enum VariableDomain {
    LEGACY("旧版待分类"), PLAYER("玩家"), ITEM("物品"), BLOCK("方块"), ENTITY("生物"), WORLD("世界");

    private final String label;
    VariableDomain(String label) { this.label = label; }
    public String label() { return label; }
    public boolean accepts(HolderType type) {
        return this == LEGACY || switch (this) {
            case PLAYER -> type == HolderType.PLAYER;
            case ITEM -> type == HolderType.ITEM;
            case BLOCK -> type == HolderType.REALITY_OBJECT;
            case ENTITY -> type == HolderType.ENTITY;
            case WORLD -> type == HolderType.WORLD;
            default -> false;
        };
    }
    public void require(HolderType type) {
        if (!accepts(type)) throw new IllegalArgumentException(label + "数值不能赋予 " + type);
    }
}
