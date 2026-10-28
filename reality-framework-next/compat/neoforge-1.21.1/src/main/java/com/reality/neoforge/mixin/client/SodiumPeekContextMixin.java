package com.reality.neoforge.mixin.client;

import com.reality.neoforge.compat.sodium.*;
import java.util.Objects;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.world.cloned.ChunkRenderContext",remap=false)
public abstract class SodiumPeekContextMixin implements SodiumPeekCarrier {
    @Unique private volatile SodiumPeekSection reality$peek;
    @Shadow public abstract SectionPos getOrigin();
    @Override public SodiumPeekSection reality$peekSection() { return reality$peek; }
    @Override public synchronized void reality$attachPeekSection(SodiumPeekSection section) {
        if (reality$peek != null) throw new IllegalStateException("A peek task snapshot cannot be replaced");
        Objects.requireNonNull(section);
        if (!getOrigin().origin().equals(section.origin()))
            throw new IllegalArgumentException("Snapshot and build context origins differ");
        reality$peek = section;
    }
}
