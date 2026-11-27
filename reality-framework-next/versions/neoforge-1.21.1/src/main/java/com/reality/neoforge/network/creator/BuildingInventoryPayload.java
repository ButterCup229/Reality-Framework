package com.reality.neoforge.network.creator;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Only the authorized viewer receives the backing stack identity. SBP sends its
 * actual slots with its own menu protocol; no world-wide inventory broadcast. */
public record BuildingInventoryPayload(String token,ResourceLocation dimension,ItemStack stack) implements CustomPacketPayload {
    public static final Type<BuildingInventoryPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_inventory"));
    public BuildingInventoryPayload{UUID.fromString(token);Objects.requireNonNull(dimension);if(stack.isEmpty())throw new IllegalArgumentException("Empty backing stack");stack=stack.copy();}
    public static final StreamCodec<RegistryFriendlyByteBuf,BuildingInventoryPayload> CODEC=StreamCodec.of(
            (b,p)->{b.writeUUID(UUID.fromString(p.token));b.writeResourceLocation(p.dimension);ItemStack.STREAM_CODEC.encode(b,p.stack);},
            b->new BuildingInventoryPayload(b.readUUID().toString(),b.readResourceLocation(),ItemStack.STREAM_CODEC.decode(b)));
    public static void handle(BuildingInventoryPayload payload,IPayloadContext context){context.enqueueWork(()->com.reality.neoforge.creator.building.BuildingCardInventories.receive(payload));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
