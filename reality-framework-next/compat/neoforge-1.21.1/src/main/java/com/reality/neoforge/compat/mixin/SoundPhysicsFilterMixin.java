package com.reality.neoforge.compat.mixin;

import com.reality.neoforge.client.media.GameSoundFilter;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Uses the original mod's computed result; leaves propagation, occlusion, reverb
 * calculations and auxiliary sends under its ownership. */
@Pseudo
@Mixin(targets="com.sonicether.soundphysics.SoundPhysics",remap=false)
public abstract class SoundPhysicsFilterMixin {
    @Inject(method="setEnvironment(IFFFFFFFFFF)V",at=@At(value="INVOKE",target="Lorg/lwjgl/openal/AL11;alSourcei(III)V",ordinal=0,shift=At.Shift.AFTER),remap=false)
    private static void reality$compose(int source,float send0,float send1,float send2,float send3,
            float hf0,float hf1,float hf2,float hf3,float directHF,float directGain,CallbackInfo ci){
        GameSoundFilter.environment(source,directGain,directHF);
    }
}
