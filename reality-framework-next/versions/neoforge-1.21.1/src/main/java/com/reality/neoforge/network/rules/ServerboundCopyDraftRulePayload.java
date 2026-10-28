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

public record ServerboundCopyDraftRulePayload(
        RuleId sourceId,
        RuleId targetId,
        String newDisplayName
) implements CustomPacketPayload {

    public static final Type<ServerboundCopyDraftRulePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "copy_draft_rule"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundCopyDraftRulePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeUtf(payload.sourceId().asString(), 128);
                        buf.writeUtf(payload.targetId().asString(), 128);
                        buf.writeUtf(payload.newDisplayName() != null ? payload.newDisplayName() : "", 128);
                    },
                    buf -> new ServerboundCopyDraftRulePayload(
                            RuleId.parse(buf.readUtf(128)),
                            RuleId.parse(buf.readUtf(128)),
                            buf.readUtf(128)
                    )
            );

    public ServerboundCopyDraftRulePayload {
        Objects.requireNonNull(sourceId, "sourceId must not be null");
        Objects.requireNonNull(targetId, "targetId must not be null");
    }

    public static void handle(ServerboundCopyDraftRulePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerRuleEditorHandler.handleCopyDraftRule(serverPlayer, payload.sourceId(), payload.targetId(), payload.newDisplayName());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
