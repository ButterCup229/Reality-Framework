package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Validate at the packet boundary, in addition to normal client's input prediction. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PlayerActionPacketMixin {
    @Shadow public ServerPlayer player;
    @Shadow private Vec3 awaitingPositionFromClient;
    @WrapMethod(method="handleSetCreativeModeSlot")
    private void reality$creativeDrop(net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket packet,Operation<Void> original){
        PacketUtils.ensureRunningOnSameThread(packet,(ServerGamePacketListenerImpl)(Object)this,player.serverLevel());
        if(packet.slotNum()<0&&!PlayerActions.canDrop(player,packet.itemStack())){player.inventoryMenu.sendAllDataToRemote();return;}
        original.call(packet);
    }
    @WrapMethod(method="handleMovePlayer")
    private void reality$movement(ServerboundMovePlayerPacket packet,Operation<Void> original){
        var connection=(ServerGamePacketListenerImpl)(Object)this;
        PacketUtils.ensureRunningOnSameThread(packet,connection,player.serverLevel());
        double x=packet.getX(player.getX()),y=packet.getY(player.getY()),z=packet.getZ(player.getZ());
        float yaw=packet.getYRot(player.getYRot()),pitch=packet.getXRot(player.getXRot());
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||!Float.isFinite(yaw)||!Float.isFinite(pitch)
                ||awaitingPositionFromClient!=null||player.isPassenger()||player.isChangingDimension()||player.wonGame){original.call(packet);return;}
        boolean lock=!PlayerActions.canMove(player),jump=PlayerActions.groundJump(player,y,packet.isOnGround())&&!PlayerActions.canJump(player);
        boolean corrected=lock&&(Math.abs(x-player.getX())>1.0E-6||Math.abs(z-player.getZ())>1.0E-6)||jump;
        if(!corrected){
            boolean groundJump=PlayerActions.groundJump(player,y,packet.isOnGround());double beforeY=player.getY();
            original.call(packet);
            if(groundJump&&awaitingPositionFromClient==null&&!player.onGround()&&player.getY()>beforeY+1.0E-6)
                com.reality.neoforge.creator.player.PlayerInputEvents.jumped(player);
            return;
        }
        original.call(new ServerboundMovePlayerPacket.PosRot(lock?player.getX():x,jump?player.getY():y,lock?player.getZ():z,yaw,pitch,jump||packet.isOnGround()));
        // Only a rejected displacement needs correction; no standing/tick teleport loop.
        if(awaitingPositionFromClient==null)connection.teleport(player.getX(),player.getY(),player.getZ(),player.getYRot(),player.getXRot());
    }
}
