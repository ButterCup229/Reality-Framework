package com.reality.neoforge.compat.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Ad Astra 1.16.26 reserves the full configured limit even for a tiny sealed room.
 * Change allocation hints only: collection growth and the traversal limit stay native. */
@Pseudo
@Mixin(targets="earth.terrarium.adastra.common.utils.floodfill.FloodFill3D",remap=false)
public abstract class AdAstraFloodFillAllocationMixin {
    @ModifyArg(method="run",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;<init>(I)V"),index=0,require=1)
    private static int reality$setCapacity(int maximum){return Math.min(maximum,4096);}
    @ModifyArg(method="run",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongLinkedOpenHashSet;<init>(I)V"),index=0,require=1)
    private static int reality$orderedCapacity(int maximum){return Math.min(maximum,4096);}
    @ModifyArg(method="run",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongArrayFIFOQueue;<init>(I)V"),index=0,require=1)
    private static int reality$queueCapacity(int maximum){return Math.min(maximum,4096);}
}
