package com.reality.neoforge.creator.player;

import com.reality.neoforge.network.entity.PlayerFeedbackPayload;
import java.util.function.Supplier;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;

/** Carries the owner across vanilla calls which otherwise discard it and retain only XYZ. */
public final class PlayerFeedbackOrigin {
    private static final ThreadLocal<ServerPlayer> CURRENT=new ThreadLocal<>();
    private PlayerFeedbackOrigin(){}
    public static <T> T emit(Entity owner,Supplier<T> send){
        var previous=CURRENT.get();
        if(owner instanceof ServerPlayer player)CURRENT.set(player);else CURRENT.remove();
        try{return send.get();}finally{if(previous==null)CURRENT.remove();else CURRENT.set(previous);}
    }
    public static boolean relay(ServerPlayer observer,Packet<?> packet){
        var owner=CURRENT.get();
        if(owner==null||owner==observer||owner.level()!=observer.level()||
                !(packet instanceof ClientboundSoundPacket||packet instanceof ClientboundLevelParticlesPacket)||
                !PlayerViewTracker.hasHideEntry(observer,owner)||!observer.connection.hasChannel(PlayerFeedbackPayload.TYPE))return false;
        PacketDistributor.sendToPlayer(observer,new PlayerFeedbackPayload(owner.level().dimension().location(),owner.getId(),owner.getUUID(),packet));
        return true;
    }
}
