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

public record ServerboundDeleteDraftRulePayload(RuleId ruleId) implements CustomPacketPayload {

    public static final Type<ServerboundDeleteDraftRulePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "delete_draft_rule"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundDeleteDraftRulePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeUtf(payload.ruleId().asString(), 128),
                    buf -> new ServerboundDeleteDraftRulePayload(RuleId.parse(buf.readUtf(128)))
            );

    public ServerboundDeleteDraftRulePayload {
        Objects.requireNonNull(ruleId, "ruleId must not be null");
    }

    public static void handle(ServerboundDeleteDraftRulePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerRuleEditorHandler.handleDeleteDraftRule(serverPlayer, payload.ruleId());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
