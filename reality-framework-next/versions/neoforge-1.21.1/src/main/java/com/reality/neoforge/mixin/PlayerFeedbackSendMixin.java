package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerFeedbackOrigin;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class PlayerFeedbackSendMixin {
    @Inject(method="send(Lnet/minecraft/network/protocol/Packet;)V",at=@At("HEAD"),cancellable=true)
    private void reality$deliverOwnedFeedback(Packet<?> packet,CallbackInfo info){
        if((packet instanceof ClientboundSoundPacket||packet instanceof ClientboundLevelParticlesPacket)
                &&(Object)this instanceof ServerGamePacketListenerImpl listener&&PlayerFeedbackOrigin.relay(listener.player,packet))info.cancel();
    }
}
