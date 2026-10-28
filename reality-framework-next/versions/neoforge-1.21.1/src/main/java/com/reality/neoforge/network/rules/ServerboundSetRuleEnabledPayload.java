package com.reality.neoforge.network.rules;

import com.reality.core.rule.id.RuleId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.rule.ServerRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;

public record ServerboundSetRuleEnabledPayload(RuleId ruleId, boolean enabled) implements CustomPacketPayload {

    public static final Type<ServerboundSetRuleEnabledPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "set_rule_enabled"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundSetRuleEnabledPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeUtf(payload.ruleId().asString(), 128);
                        buf.writeBoolean(payload.enabled());
                    },
                    buf -> new ServerboundSetRuleEnabledPayload(RuleId.parse(buf.readUtf(128)), buf.readBoolean())
            );

    public ServerboundSetRuleEnabledPayload {
        Objects.requireNonNull(ruleId, "ruleId must not be null");
    }

    public static void handle(ServerboundSetRuleEnabledPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerRuleEditorHandler.handleSetRuleEnabled(serverPlayer, payload.ruleId(), payload.enabled());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
