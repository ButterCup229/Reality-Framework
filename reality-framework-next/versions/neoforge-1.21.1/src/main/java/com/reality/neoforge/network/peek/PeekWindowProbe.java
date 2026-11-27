package com.reality.neoforge.network.peek;

import com.reality.neoforge.peek.PeekProjectionService;
import com.reality.neoforge.peek.PeekSubscriptions;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.List;

/** Query one looked-at native block. A negative reply never takes over an active window. */
public record PeekWindowProbe(ResourceLocation dimension,BlockPos pos) implements CustomPacketPayload {
    public static final Type<PeekWindowProbe> TYPE=new Type<>(ResourceLocation.parse("reality:peek_window_probe"));
    public static final StreamCodec<FriendlyByteBuf,PeekWindowProbe> CODEC=StreamCodec.of(
            (b,p)->{b.writeResourceLocation(p.dimension);b.writeBlockPos(p.pos);},b->new PeekWindowProbe(b.readResourceLocation(),b.readBlockPos()));
    @Override public Type<PeekWindowProbe> type(){return TYPE;}
    static void handle(PeekWindowProbe query,IPayloadContext ctx){
        if(!(ctx.player() instanceof ServerPlayer player))return;
        var release=PeekSubscriptions.admit(player);if(release==null)return;
        try{ctx.enqueueWork(()->{
            if(!player.level().dimension().location().equals(query.dimension)||!player.connection.hasChannel(Reply.TYPE))return;
            boolean bound=PeekProjectionService.source(player,new PeekRequestPayload(0,2,query.pos,List.of(),List.of()))!=null;
            PacketDistributor.sendToPlayer(player,new Reply(query,bound));
        }).whenComplete((v,f)->release.run());}catch(RuntimeException failure){release.run();throw failure;}
    }
    public record Reply(PeekWindowProbe query,boolean bound) implements CustomPacketPayload {
        public static final Type<Reply> TYPE=new Type<>(ResourceLocation.parse("reality:peek_window_answer"));
        public static final StreamCodec<FriendlyByteBuf,Reply> CODEC=StreamCodec.of(
                (b,p)->{PeekWindowProbe.CODEC.encode(b,p.query);b.writeBoolean(p.bound);},b->new Reply(PeekWindowProbe.CODEC.decode(b),b.readBoolean()));
        @Override public Type<Reply> type(){return TYPE;}
    }
}
