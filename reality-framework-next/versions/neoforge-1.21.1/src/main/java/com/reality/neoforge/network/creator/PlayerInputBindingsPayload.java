package com.reality.neoforge.network.creator;
import com.reality.core.creator.trigger.CanvasInputKeys;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

public record PlayerInputBindingsPayload(Set<Integer> keys) implements CustomPacketPayload {
    public PlayerInputBindingsPayload{keys=Set.copyOf(keys);if(keys.size()>160||keys.stream().anyMatch(k->!CanvasInputKeys.valid(k)))throw new IllegalArgumentException("Invalid input bindings");}
    public static final Type<PlayerInputBindingsPayload> TYPE=new Type<>(ResourceLocation.parse("reality:player_input_bindings"));
    public static final StreamCodec<FriendlyByteBuf,PlayerInputBindingsPayload> CODEC=StreamCodec.of((b,p)->{b.writeVarInt(p.keys.size());for(int key:new TreeSet<>(p.keys))b.writeVarInt(key);},b->{int size=b.readVarInt();if(size<0||size>160)throw new IllegalArgumentException("Invalid input binding count");var keys=new HashSet<Integer>();for(int i=0;i<size;i++)keys.add(b.readVarInt());return new PlayerInputBindingsPayload(keys);});
    public static void handle(PlayerInputBindingsPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.PlayerTriggerInput.bindings(p.keys));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
