package com.reality.neoforge.network.rules;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.reality.common.rule.store.JsonRuleStore;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RuleSet;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientPublishedRuleCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Objects;

public record ClientboundSyncPublishedRulesPayload(
        long version,
        long publishedTimestamp,
        String description,
        List<RuleDefinition> rules
) implements CustomPacketPayload {

    public static final int MAX_PAYLOAD_BYTES = 1048576; // 1MB buffer

    public static final Type<ClientboundSyncPublishedRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "sync_published_rules"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundSyncPublishedRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundSyncPublishedRulesPayload::write,
                    ClientboundSyncPublishedRulesPayload::read
            );

    public ClientboundSyncPublishedRulesPayload {
        Objects.requireNonNull(rules, "rules must not be null");
        rules = List.copyOf(rules);
    }

    public static ClientboundSyncPublishedRulesPayload of(RuleSet ruleSet) {
        Objects.requireNonNull(ruleSet, "ruleSet must not be null");
        return new ClientboundSyncPublishedRulesPayload(
                ruleSet.version(),
                ruleSet.publishedTimestamp(),
                ruleSet.description(),
                ruleSet.rules()
        );
    }

    public static void write(FriendlyByteBuf buf, ClientboundSyncPublishedRulesPayload payload) {
        buf.writeVarLong(payload.version());
        buf.writeVarLong(payload.publishedTimestamp());
        buf.writeUtf(payload.description() != null ? payload.description() : "", 512);

        JsonArray arr = JsonRuleStore.serializeRules(payload.rules());
        buf.writeUtf(arr.toString(), MAX_PAYLOAD_BYTES);
    }

    public static ClientboundSyncPublishedRulesPayload read(FriendlyByteBuf buf) {
        long version = buf.readVarLong();
        long publishedTimestamp = buf.readVarLong();
        String description = buf.readUtf(512);

        String json = buf.readUtf(MAX_PAYLOAD_BYTES);
        JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
        List<RuleDefinition> rules = JsonRuleStore.deserializeRules(arr);

        return new ClientboundSyncPublishedRulesPayload(version, publishedTimestamp, description, rules);
    }

    public static void handle(ClientboundSyncPublishedRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            RuleSet ruleSet = new RuleSet(payload.version(), payload.publishedTimestamp(), payload.description(), payload.rules());
            ClientPublishedRuleCache.getInstance().setPublishedRules(ruleSet);
            RealityMod.LOGGER.debug("[RealityFramework] Synced {} published rules (v{}) from server",
                    payload.rules().size(), payload.version());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
