package com.reality.neoforge.mixin;
import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class BuildingScenePacketMixin {
    @Inject(method="send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",at=@At("HEAD"),cancellable=true)
    private void reality$hideNative(Packet<?> packet,net.minecraft.network.PacketSendListener listener,CallbackInfo ci){if((Object)this instanceof ServerGamePacketListenerImpl connection&&connection.player.getServer().isSameThread()&&BuildingSceneService.suppressNativePacket(connection.player,packet))ci.cancel();}
    @ModifyVariable(method="send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",at=@At("HEAD"),argsOnly=true)
    private Packet<?> reality$building(Packet<?> packet){return (Object)this instanceof ServerGamePacketListenerImpl connection&&connection.player.getServer().isSameThread()?BuildingSceneService.project(connection.player,packet):packet;}
}
