package com.reality.neoforge.network.eventrules;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.reality.common.event.store.EventRuleStore;
import com.reality.core.event.EventActionRule;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientDraftEventRulesCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Objects;

public record ClientboundSyncDraftEventRulesPayload(
        long baseVersion,
        long modifiedTimestamp,
        String description,
        List<EventActionRule> rules
) implements CustomPacketPayload {

    public static final int MAX_PAYLOAD_BYTES = 1048576; // 1MB

    public static final Type<ClientboundSyncDraftEventRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "sync_draft_event_rules"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundSyncDraftEventRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundSyncDraftEventRulesPayload::write,
                    ClientboundSyncDraftEventRulesPayload::read
            );

    public ClientboundSyncDraftEventRulesPayload {
        Objects.requireNonNull(rules, "rules must not be null");
        rules = List.copyOf(rules);
    }

    public static void write(FriendlyByteBuf buf, ClientboundSyncDraftEventRulesPayload payload) {
        buf.writeVarLong(payload.baseVersion());
        buf.writeVarLong(payload.modifiedTimestamp());
        buf.writeUtf(payload.description() != null ? payload.description() : "", 512);

        JsonArray arr = EventRuleStore.serializeRulesArray(payload.rules());
        buf.writeUtf(arr.toString(), MAX_PAYLOAD_BYTES);
    }

    public static ClientboundSyncDraftEventRulesPayload read(FriendlyByteBuf buf) {
        long baseVersion = buf.readVarLong();
        long modifiedTimestamp = buf.readVarLong();
        String description = buf.readUtf(512);

        String json = buf.readUtf(MAX_PAYLOAD_BYTES);
        JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
        List<EventActionRule> rules = EventRuleStore.deserializeRulesArray(arr);

        return new ClientboundSyncDraftEventRulesPayload(baseVersion, modifiedTimestamp, description, rules);
    }

    public static void handle(ClientboundSyncDraftEventRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            ClientDraftEventRulesCache.getInstance().setDraft(
                    payload.baseVersion(),
                    payload.modifiedTimestamp(),
                    payload.description(),
                    payload.rules()
            );
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
