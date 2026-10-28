package com.reality.neoforge.network.creator;

import com.reality.neoforge.item.blueprint.BlueprintPickBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Target hint only: no client-supplied item, definition, values or inventory contents. */
public record BlueprintPickBlockPayload(BlockPos pos) implements CustomPacketPayload {
    public BlueprintPickBlockPayload { pos=pos.immutable(); }
    public static final Type<BlueprintPickBlockPayload> TYPE=new Type<>(ResourceLocation.parse("reality:pick_blueprint_block"));
    public static final StreamCodec<FriendlyByteBuf,BlueprintPickBlockPayload> CODEC=StreamCodec.of(
            (buffer,payload)->buffer.writeBlockPos(payload.pos()),buffer->new BlueprintPickBlockPayload(buffer.readBlockPos()));
    public static void handle(BlueprintPickBlockPayload payload,IPayloadContext context){
        context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player)BlueprintPickBlock.pick(player,payload.pos());});
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
