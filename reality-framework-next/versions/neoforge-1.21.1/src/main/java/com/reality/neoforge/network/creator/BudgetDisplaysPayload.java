package com.reality.neoforge.network.creator;

import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.List;

/** Complete authorized snapshot; omissions remove rows rather than leaving stale balances. */
public record BudgetDisplaysPayload(String dimension,List<CanvasBudgetDisplay> entries,int omitted) implements CustomPacketPayload {
    public BudgetDisplaysPayload {
        ResourceLocation.parse(dimension);if(dimension.length()>160||omitted<0||omitted>4096)throw new IllegalArgumentException("储量展示快照无效");
        entries=CanvasBudgetDisplay.validate(entries);
    }
    public static final Type<BudgetDisplaysPayload> TYPE=new Type<>(ResourceLocation.parse("reality:budget_displays"));
    public static final StreamCodec<FriendlyByteBuf,BudgetDisplaysPayload> CODEC=StreamCodec.of(
            (b,p)->b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),262_144),
            b->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(262_144),BudgetDisplaysPayload.class));
    public static void handle(BudgetDisplaysPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.state.ClientBudgetDisplays.accept(p));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
