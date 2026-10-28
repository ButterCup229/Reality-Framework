package com.reality.neoforge.network.peek;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Only loaded source/target locators. No client-authored alternate variable values. */
public record PeekRequestPayload(int token,int source,BlockPos position,List<BlockPos> blocks,List<UUID> entities) implements CustomPacketPayload {
    public static final Type<PeekRequestPayload> TYPE=new Type<>(ResourceLocation.parse("reality:peek_request"));
    public static final StreamCodec<FriendlyByteBuf,PeekRequestPayload> CODEC=StreamCodec.of((b,p)->{
        b.writeVarInt(p.token);b.writeByte(p.source);b.writeBlockPos(p.position);b.writeVarInt(p.blocks.size());for(var pos:p.blocks)b.writeBlockPos(pos);b.writeVarInt(p.entities.size());for(var id:p.entities)b.writeUUID(id);
    },b->{int token=b.readVarInt(),source=b.readUnsignedByte();var pos=b.readBlockPos();int count=b.readVarInt();if(count<0||count>256)throw new IllegalArgumentException("窥视方块请求过大");var blocks=new ArrayList<BlockPos>();for(int i=0;i<count;i++)blocks.add(b.readBlockPos());count=b.readVarInt();if(count<0||count>64)throw new IllegalArgumentException("窥视生物请求过大");var entities=new ArrayList<UUID>();for(int i=0;i<count;i++)entities.add(b.readUUID());return new PeekRequestPayload(token,source,pos,blocks,entities);});
    public PeekRequestPayload{if(token<0||source<0||source>2)throw new IllegalArgumentException("窥视来源无效");position=position.immutable();blocks=List.copyOf(blocks);entities=List.copyOf(entities);if(blocks.size()>256||entities.size()>64)throw new IllegalArgumentException("窥视请求过大");}
    public static void handle(PeekRequestPayload p,IPayloadContext c){c.enqueueWork(()->{if(c.player() instanceof net.minecraft.server.level.ServerPlayer player)com.reality.neoforge.peek.PeekProjectionService.request(player,p);});}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
