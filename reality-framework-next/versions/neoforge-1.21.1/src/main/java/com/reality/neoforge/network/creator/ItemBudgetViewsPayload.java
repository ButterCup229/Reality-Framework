package com.reality.neoforge.network.creator;

import com.reality.core.creator.content.ItemBudgetView;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.List;

public record ItemBudgetViewsPayload(String dimension,List<ItemBudgetView> views) implements CustomPacketPayload {
    public static final int MAX_ENTRIES=128;
    public ItemBudgetViewsPayload {ResourceLocation.parse(dimension);views=List.copyOf(views);if(views.size()>MAX_ENTRIES)throw new IllegalArgumentException("物品视图增量超出容量");}
    public static final Type<ItemBudgetViewsPayload> TYPE=new Type<>(ResourceLocation.parse("reality:item_budget_views"));
    public static final StreamCodec<FriendlyByteBuf,ItemBudgetViewsPayload> CODEC=StreamCodec.of(
            (b,p)->b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),96_000),b->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(96_000),ItemBudgetViewsPayload.class));
    public static void handle(ItemBudgetViewsPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.state.ClientItemBudgetViews.accept(p));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
