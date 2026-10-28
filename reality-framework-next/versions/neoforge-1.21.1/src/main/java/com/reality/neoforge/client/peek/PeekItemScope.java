package com.reality.neoforge.client.peek;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.neoforge.network.peek.PeekProjectionPayload;
import net.minecraft.world.item.ItemStack;

/** Exact stack identity of an unspawned visual copy; never leaks into ordinary rendering. */
public final class PeekItemScope implements AutoCloseable {
    private static PeekItemScope current;
    private final PeekItemScope previous;
    private final ItemStack stack;
    private final ItemBlueprint.Resolved visual;
    public PeekItemScope(ItemStack stack,PeekProjectionPayload.ItemVisual visual){previous=current;this.stack=stack;this.visual=visual.resolved();current=this;}
    public static ItemBlueprint.Resolved get(ItemStack stack){for(var scope=current;scope!=null;scope=scope.previous)if(scope.stack==stack)return scope.visual;return null;}
    @Override public void close(){current=previous;}
}
