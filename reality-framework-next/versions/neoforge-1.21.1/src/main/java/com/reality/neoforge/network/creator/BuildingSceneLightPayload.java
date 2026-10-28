package com.reality.neoforge.network.creator;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Light ownership only; visible states use vanilla packets. Never sends other viewers' data. */
public record BuildingSceneLightPayload(ResourceLocation dimension,Map<BlockPos,Boolean> positions) implements CustomPacketPayload {
    public static final int MAX_BATCH=8192;
    public static final Type<BuildingSceneLightPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_light"));
    public BuildingSceneLightPayload {Objects.requireNonNull(dimension);if(positions.size()>MAX_BATCH)throw new IllegalArgumentException("Building batch too large");positions.forEach((pos,active)->{Objects.requireNonNull(pos);Objects.requireNonNull(active);});positions=Collections.unmodifiableMap(new LinkedHashMap<>(positions));}
    public static final StreamCodec<FriendlyByteBuf,BuildingSceneLightPayload> STREAM_CODEC=StreamCodec.of(
        (b,p)->{b.writeResourceLocation(p.dimension);var sections=new LinkedHashMap<net.minecraft.core.SectionPos,List<Integer>>();p.positions.forEach((pos,active)->sections.computeIfAbsent(net.minecraft.core.SectionPos.of(pos),k->new ArrayList<>()).add((net.minecraft.core.SectionPos.sectionRelativePos(pos)&4095)|(active?4096:0)));b.writeVarInt(sections.size());sections.forEach((section,values)->{b.writeLong(section.asLong());b.writeVarInt(values.size());values.forEach(b::writeShort);});},
        b->{var dimension=b.readResourceLocation();int count=b.readVarInt();if(count<0||count>MAX_BATCH)throw new IllegalArgumentException("Invalid building light sections");var positions=new LinkedHashMap<BlockPos,Boolean>();for(int i=0;i<count;i++){var section=net.minecraft.core.SectionPos.of(b.readLong());int n=b.readVarInt();if(n<1||n>4096||positions.size()+n>MAX_BATCH)throw new IllegalArgumentException("Invalid building light batch");for(int j=0;j<n;j++){int bits=b.readUnsignedShort();if((bits&~8191)!=0||positions.put(section.relativeToBlockPos((short)(bits&4095)),(bits&4096)!=0)!=null)throw new IllegalArgumentException("Duplicate or invalid building position");}}return new BuildingSceneLightPayload(dimension,positions);});
    public static void handle(BuildingSceneLightPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.render.block.ClientBuildingScenes.apply(p));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
