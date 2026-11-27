package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.creator.player.PlayerFeedbackOrigin;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Player.class)
abstract class PlayerFeedbackEmitterMixin {
    @WrapMethod(method="playSound(Lnet/minecraft/sounds/SoundEvent;FF)V")
    private void reality$ownedSound(SoundEvent sound,float volume,float pitch,Operation<Void> nativeCall){
        if((Object)this instanceof ServerPlayer player)PlayerFeedbackOrigin.emit(player,()->nativeCall.call(sound,volume,pitch));
        else nativeCall.call(sound,volume,pitch);
    }
    @WrapMethod(method="sweepAttack")
    private void reality$ownedSweep(Operation<Void> nativeCall){
        if((Object)this instanceof ServerPlayer player)PlayerFeedbackOrigin.emit(player,()->nativeCall.call());
        else nativeCall.call();
    }
}
