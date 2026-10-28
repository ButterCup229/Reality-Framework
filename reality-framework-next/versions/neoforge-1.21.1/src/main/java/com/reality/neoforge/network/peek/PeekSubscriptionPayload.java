package com.reality.neoforge.network.peek;

import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record PeekSubscriptionPayload(UUID session,int action,PeekRequestPayload query) implements CustomPacketPayload {
    public static final int UPDATE=0,RENEW=1,STOP=2,RESYNC=3;
    public static final Type<PeekSubscriptionPayload> TYPE=new Type<>(ResourceLocation.parse("reality:peek_subscribe_v1"));
    public static final StreamCodec<FriendlyByteBuf,PeekSubscriptionPayload> CODEC=StreamCodec.of((b,p)->{
        b.writeUUID(p.session);b.writeByte(p.action);if(p.action==UPDATE)PeekRequestPayload.CODEC.encode(b,p.query);
    },b->{var id=b.readUUID();int action=b.readUnsignedByte();return new PeekSubscriptionPayload(id,action,action==UPDATE?PeekRequestPayload.CODEC.decode(b):null);});
    public PeekSubscriptionPayload{Objects.requireNonNull(session);if(action<0||action>3||(action==UPDATE)!=(query!=null))throw new IllegalArgumentException("Invalid peek subscription");}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
    public static void handle(PeekSubscriptionPayload p,IPayloadContext c){
        if(c.player() instanceof net.minecraft.server.level.ServerPlayer player){
            var release=com.reality.neoforge.peek.PeekSubscriptions.admit(player);if(release==null)return;
            try{c.enqueueWork(()->{try{com.reality.neoforge.peek.PeekSubscriptions.receive(player,p);}finally{release.run();}}).whenComplete((v,e)->release.run());}
            catch(RuntimeException failure){release.run();throw failure;}
        }
    }
}
