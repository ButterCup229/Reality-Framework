package com.reality.neoforge.network.creator;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

public record BlockBudgetViewPayload(String dimension,long position,UUID source,UUID flow,UUID node) implements CustomPacketPayload {
    public BlockBudgetViewPayload{ResourceLocation.parse(dimension);Objects.requireNonNull(source);Objects.requireNonNull(flow);}
    public static final Type<BlockBudgetViewPayload> TYPE=new Type<>(ResourceLocation.parse("reality:block_budget_view"));
    public static final StreamCodec<FriendlyByteBuf,BlockBudgetViewPayload> CODEC=StreamCodec.of((b,p)->b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),1024),b->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(1024),BlockBudgetViewPayload.class));
    public static void handle(BlockBudgetViewPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.render.block.ClientBlueprintBlocks.budgetView(p));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
