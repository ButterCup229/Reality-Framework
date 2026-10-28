package com.reality.neoforge.network.creator;

import com.reality.core.id.VariableId;
import com.reality.neoforge.client.state.ClientBlueprintWorldValues;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

public record BlueprintWorldValuesPayload(Map<String,Double> values) implements CustomPacketPayload {
    public static final Type<BlueprintWorldValuesPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","blueprint_world_values"));
    public BlueprintWorldValuesPayload {
        values=Map.copyOf(values);if(values.size()>1024)throw new IllegalArgumentException("共享显示数值过多");
        values.forEach((key,value)->{VariableId.parse(key);if(!Double.isFinite(value))throw new IllegalArgumentException("共享数值非有限");});
    }
    public static final StreamCodec<FriendlyByteBuf,BlueprintWorldValuesPayload> STREAM_CODEC=StreamCodec.of(
            (b,p)->{b.writeVarInt(p.values.size());p.values.forEach((key,value)->{b.writeUtf(key,256);b.writeDouble(value);});},
            b->{int count=b.readVarInt();if(count<0||count>1024)throw new IllegalArgumentException("共享数值容量无效");var values=new LinkedHashMap<String,Double>();for(int i=0;i<count;i++)if(values.put(b.readUtf(256),b.readDouble())!=null)throw new IllegalArgumentException("共享数值重复");return new BlueprintWorldValuesPayload(values);});
    public static void handle(BlueprintWorldValuesPayload p,IPayloadContext context){context.enqueueWork(()->ClientBlueprintWorldValues.replace(p.values));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
