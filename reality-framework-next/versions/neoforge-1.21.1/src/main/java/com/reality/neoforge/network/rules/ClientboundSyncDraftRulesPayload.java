package com.reality.neoforge.network.rules;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.reality.common.rule.store.JsonRuleStore;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientDraftRulesCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Objects;

public record ClientboundSyncDraftRulesPayload(
        long baseVersion,
        long modifiedTimestamp,
        String description,
        List<RuleDefinition> rules
) implements CustomPacketPayload {

    public static final int MAX_PAYLOAD_BYTES = 1048576; // 1MB buffer

    public static final Type<ClientboundSyncDraftRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "sync_draft_rules"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundSyncDraftRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundSyncDraftRulesPayload::write,
                    ClientboundSyncDraftRulesPayload::read
            );

    public ClientboundSyncDraftRulesPayload {
        Objects.requireNonNull(rules, "rules must not be null");
        rules = List.copyOf(rules);
    }

    public static void write(FriendlyByteBuf buf, ClientboundSyncDraftRulesPayload payload) {
        buf.writeVarLong(payload.baseVersion());
        buf.writeVarLong(payload.modifiedTimestamp());
        buf.writeUtf(payload.description() != null ? payload.description() : "", 512);

        JsonArray arr = JsonRuleStore.serializeRules(payload.rules());
        buf.writeUtf(arr.toString(), MAX_PAYLOAD_BYTES);
    }

    public static ClientboundSyncDraftRulesPayload read(FriendlyByteBuf buf) {
        long baseVersion = buf.readVarLong();
        long modifiedTimestamp = buf.readVarLong();
        String description = buf.readUtf(512);

        String json = buf.readUtf(MAX_PAYLOAD_BYTES);
        JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
        List<RuleDefinition> rules = JsonRuleStore.deserializeRules(arr);

        return new ClientboundSyncDraftRulesPayload(baseVersion, modifiedTimestamp, description, rules);
    }

    public static void handle(ClientboundSyncDraftRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            ClientDraftRulesCache.getInstance().setDraft(
                    payload.baseVersion(),
                    payload.modifiedTimestamp(),
                    payload.description(),
                    payload.rules()
            );
            RealityMod.LOGGER.debug("[RealityFramework] Synced {} draft rules from server", payload.rules().size());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
