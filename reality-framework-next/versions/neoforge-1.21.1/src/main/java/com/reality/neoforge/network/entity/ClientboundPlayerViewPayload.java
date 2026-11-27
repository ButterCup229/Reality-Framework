package com.reality.neoforge.network.entity;

import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientPlayerViewCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Only authorized, resolved display facts. Never carries rule predicates or private input snapshots. */
public record ClientboundPlayerViewPayload(ResourceLocation dimension, UUID target, boolean removed,
                                           List<Entry> entries) implements CustomPacketPayload {
    public static final int MAX_ENTRIES = 64;
    public static final int MAX_KEY_LENGTH = 262;
    public static final int MAX_LABEL_LENGTH = 128;
    public static final Type<ClientboundPlayerViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "player_view"));

    public record Entry(String key, String kind, String label, double value, boolean enabled,
                        int color, int priority, String range, double distance, boolean requireSight, UUID skinSource,
                        com.reality.core.creator.appearance.VisualAssetReference skinAsset,String skinModel,com.reality.core.creator.appearance.YsmSkin ysm,String skinPlayer) {
        public Entry(String key,String kind,String label,double value,boolean enabled,int color,int priority,String range,double distance,boolean requireSight,UUID skinSource,com.reality.core.creator.appearance.VisualAssetReference skinAsset,String skinModel,com.reality.core.creator.appearance.YsmSkin ysm){this(key,kind,label,value,enabled,color,priority,range,distance,requireSight,skinSource,skinAsset,skinModel,ysm,"");}
        public Entry(String key,String kind,String label,double value,boolean enabled,int color,int priority,String range,double distance,boolean requireSight,UUID skinSource,com.reality.core.creator.appearance.VisualAssetReference skinAsset,String skinModel){
            this(key,kind,label,value,enabled,color,priority,range,distance,requireSight,skinSource,skinAsset,skinModel,null);
        }
        public Entry(String key,String kind,String label,double value,boolean enabled,int color,int priority,String range,double distance,boolean requireSight,UUID skinSource){
            this(key,kind,label,value,enabled,color,priority,range,distance,requireSight,skinSource,null,null);
        }
        public Entry(String key, String kind, String label, double value, boolean enabled,
                     int color, int priority, String range, double distance, boolean requireSight) {
            this(key,kind,label,value,enabled,color,priority,range,distance,requireSight,null);
        }
        public Entry {
            skinPlayer=com.reality.core.creator.player.PlayerIdentity.normalize(skinPlayer);
            if(!skinPlayer.isEmpty()&&(skinSource!=null||skinAsset!=null||ysm!=null))throw new IllegalArgumentException("Conflicting fixed player skin source");
            if(ysm!=null&&(skinSource!=null||skinAsset!=null||skinModel!=null&&!skinModel.isEmpty()))throw new IllegalArgumentException("Conflicting YSM skin source");
            if(skinAsset==null&&"".equals(skinModel))skinModel=null;
            if(skinAsset!=null&&(!skinAsset.category().equals(com.reality.core.creator.appearance.VisualAssetReference.PLAYER_SKIN)||!Set.of("wide","slim").contains(skinModel)||skinSource!=null)||skinAsset==null&&skinModel!=null)throw new IllegalArgumentException("Invalid custom skin");
            if (key == null || key.isEmpty() || key.length() > MAX_KEY_LENGTH
                    || kind == null || !Set.of("glow", "value", "skin", "hide").contains(kind)
                    || label == null || label.length() > MAX_LABEL_LENGTH
                    || !Double.isFinite(value) || color < 0 || color > 0xffffff
                    || range == null || !Set.of("view", "loaded", "distance").contains(range)
                    || !Double.isFinite(distance) || distance < 0)
                throw new IllegalArgumentException("Invalid player display entry");
            if (kind.equals("skin")) {
                if (!key.equals("skin") || enabled != (skinSource != null||skinAsset!=null||ysm!=null||!skinPlayer.isEmpty()) || !range.equals("loaded") || requireSight)
                    throw new IllegalArgumentException("Invalid player skin entry");
            } else if (kind.equals("glow") || kind.equals("hide")) {
                if (!key.equals(kind)) throw new IllegalArgumentException("Invalid player display key");
            } else {
                if (!key.startsWith("value:")) throw new IllegalArgumentException("Invalid value display key");
                String variable = key.substring("value:".length());
                if (!VariableId.parse(variable).asString().equals(variable))
                    throw new IllegalArgumentException("Player display key must contain a canonical variable ID");
            }
            if (!kind.equals("skin") && (skinSource != null||skinAsset!=null||ysm!=null||!skinPlayer.isEmpty())) throw new IllegalArgumentException("Unexpected skin source");
        }
    }

    public ClientboundPlayerViewPayload {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(target, "target");
        entries = List.copyOf(entries);
        if (entries.size() > MAX_ENTRIES || removed && !entries.isEmpty())
            throw new IllegalArgumentException("Invalid player display entry count");
    }

    public static final StreamCodec<FriendlyByteBuf, ClientboundPlayerViewPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeResourceLocation(payload.dimension());
                buffer.writeUUID(payload.target());
                buffer.writeBoolean(payload.removed());
                buffer.writeVarInt(payload.entries().size());
                for (var entry : payload.entries()) {
                    buffer.writeUtf(entry.key(), MAX_KEY_LENGTH);
                    buffer.writeUtf(entry.kind(), 5);
                    buffer.writeUtf(entry.label(), MAX_LABEL_LENGTH);
                    buffer.writeDouble(entry.value());
                    buffer.writeBoolean(entry.enabled());
                    buffer.writeInt(entry.color());
                    buffer.writeInt(entry.priority());
                    buffer.writeUtf(entry.range(), 8);
                    buffer.writeDouble(entry.distance());
                    buffer.writeBoolean(entry.requireSight());
                    buffer.writeBoolean(entry.skinSource() != null);
                    if (entry.skinSource() != null) buffer.writeUUID(entry.skinSource());
                    buffer.writeUtf(entry.skinAsset()==null?"":com.reality.common.creator.schema.CreatorJson.JSON.toJson(entry.skinAsset()),1024);
                    buffer.writeUtf(entry.skinModel()==null?"":entry.skinModel(),4);
                    buffer.writeBoolean(entry.ysm()!=null);
                    if(entry.ysm()!=null){buffer.writeUtf(entry.ysm().model(),128);buffer.writeUtf(entry.ysm().texture(),128);}
                    buffer.writeUtf(entry.skinPlayer(),36);
                }
            }, buffer -> {
                var dimension = buffer.readResourceLocation();
                var target = buffer.readUUID();
                boolean removed = buffer.readBoolean();
                int count = buffer.readVarInt();
                if (count < 0 || count > MAX_ENTRIES || removed && count != 0)
                    throw new IllegalArgumentException("Invalid player display entry count");
                var entries = new ArrayList<Entry>(count);
                for (int i = 0; i < count; i++) entries.add(new Entry(
                        buffer.readUtf(MAX_KEY_LENGTH), buffer.readUtf(5), buffer.readUtf(MAX_LABEL_LENGTH),
                        buffer.readDouble(), buffer.readBoolean(), buffer.readInt(), buffer.readInt(),
                        buffer.readUtf(8), buffer.readDouble(), buffer.readBoolean(), buffer.readBoolean() ? buffer.readUUID() : null,readAsset(buffer),buffer.readUtf(4),buffer.readBoolean()?new com.reality.core.creator.appearance.YsmSkin(buffer.readUtf(128),buffer.readUtf(128)):null,buffer.readUtf(36)));
                return new ClientboundPlayerViewPayload(dimension, target, removed, entries);
            });

    public static void handle(ClientboundPlayerViewPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientPlayerViewCache.accept(payload));
    }
    private static com.reality.core.creator.appearance.VisualAssetReference readAsset(FriendlyByteBuf buffer){String json=buffer.readUtf(1024);return json.isEmpty()?null:com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,com.reality.core.creator.appearance.VisualAssetReference.class);}

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
