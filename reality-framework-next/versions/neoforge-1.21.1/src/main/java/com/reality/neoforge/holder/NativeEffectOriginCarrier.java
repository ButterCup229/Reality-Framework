package com.reality.neoforge.holder;

import com.reality.common.script.javascript.JavaScriptOrigin;
import net.minecraft.world.effect.MobEffectInstance;

/** Server-only metadata; deliberately absent from the native network codec. */
public interface NativeEffectOriginCarrier {
    JavaScriptOrigin reality$origin();
    void reality$origin(JavaScriptOrigin origin);
    boolean reality$originNeedsRestore();
    void reality$originNeedsRestore(boolean value);
    MobEffectInstance reality$hiddenEffect();
}
