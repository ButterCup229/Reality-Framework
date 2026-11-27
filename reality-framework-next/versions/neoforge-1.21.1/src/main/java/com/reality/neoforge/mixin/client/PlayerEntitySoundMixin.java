package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.player.ClientPlayerViewRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class PlayerEntitySoundMixin {
    @Inject(method="playSeededSound(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",at=@At("HEAD"),cancellable=true)
    private void reality$entitySound(Player listener,Entity owner,Holder<SoundEvent> sound,SoundSource source,float volume,float pitch,long seed,CallbackInfo info){
        if(ClientPlayerViewRenderer.hiddenFeedback(owner))info.cancel();
    }
}
