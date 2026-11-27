package com.reality.neoforge.network.creator;

import com.reality.neoforge.compat.voice.ClientVoiceState;
import com.reality.core.creator.media.AudioEffectChain;
import com.reality.common.creator.schema.CreatorJson;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record VoicePolicyPayload(ClientVoiceState.State state) implements CustomPacketPayload {
    public static final Type<VoicePolicyPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("reality","voice_policy"));
    public static final StreamCodec<FriendlyByteBuf,VoicePolicyPayload> CODEC = StreamCodec.of(
            (b,p) -> {b.writeBoolean(p.state.send());b.writeBoolean(p.state.receive());b.writeDouble(p.state.inputGain());b.writeDouble(p.state.outputGain());b.writeDouble(p.state.inputPitch());b.writeDouble(p.state.outputPitch());writeEffects(b,p.state.inputEffects());writeEffects(b,p.state.outputEffects());},
            b -> new VoicePolicyPayload(new ClientVoiceState.State(b.readBoolean(),b.readBoolean(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble(),readEffects(b),readEffects(b))));
    // Empty chains cost one byte flag each; nonempty policies remain bounded before JSON parsing.
    private static void writeEffects(FriendlyByteBuf b,AudioEffectChain chain){
        b.writeBoolean(!chain.effects().isEmpty());
        if(!chain.effects().isEmpty())b.writeUtf(CreatorJson.JSON.toJson(chain),131072);
    }
    private static AudioEffectChain readEffects(FriendlyByteBuf b){
        return b.readBoolean()?java.util.Objects.requireNonNull(CreatorJson.JSON.fromJson(b.readUtf(131072),AudioEffectChain.class)):AudioEffectChain.EMPTY;
    }
    public static void handle(VoicePolicyPayload p,IPayloadContext context) { context.enqueueWork(() -> ClientVoiceState.set(p.state)); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
