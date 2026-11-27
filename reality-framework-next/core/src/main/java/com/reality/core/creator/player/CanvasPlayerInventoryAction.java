package com.reality.core.creator.player;

import java.util.Objects;
import java.util.UUID;

/** Event-selected inventory bank. Native stacks are moved only at the player's next safe boundary. */
public record CanvasPlayerInventoryAction(UUID source,String card,CanvasPlayerInventory.Selection selection) {
    public CanvasPlayerInventoryAction {
        Objects.requireNonNull(source);Objects.requireNonNull(selection);
        if(card==null||card.isBlank()||card.length()>256)throw new IllegalArgumentException("背包事件需要原子卡身份");
    }
}
