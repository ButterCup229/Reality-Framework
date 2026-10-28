package com.reality.neoforge.network.peek;

import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Optional v1 channel. Revisions describe received visual data, NOT applied terrain or GPU completion. */
public record PeekDeltaPayload(UUID session,long revision,long base,PeekProjectionPayload changes,
        Set<Long> removedBlocks,Set<UUID> removedEntities,Set<UUID> removedItems,Set<UUID> removedPlayers) implements CustomPacketPayload {
    public static final Type<PeekDeltaPayload> TYPE=new Type<>(ResourceLocation.parse("reality:peek_delta_v1"));
    public static final StreamCodec<FriendlyByteBuf,PeekDeltaPayload> CODEC=StreamCodec.of(
            (b,p)->b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),196608),
            b->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(196608),PeekDeltaPayload.class));
    public PeekDeltaPayload {
        Objects.requireNonNull(session);Objects.requireNonNull(changes);
        if(revision<1||base<0||base>=revision)throw new IllegalArgumentException("Invalid peek revision");
        removedBlocks=Set.copyOf(removedBlocks);removedEntities=Set.copyOf(removedEntities);
        removedItems=Set.copyOf(removedItems);removedPlayers=Set.copyOf(removedPlayers);
        if(removedBlocks.size()>257||removedEntities.size()+removedItems.size()+removedPlayers.size()>64)throw new IllegalArgumentException("Oversized peek removals");
    }
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
    public static void handle(PeekDeltaPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.peek.PublishedPeek.acceptDelta(p));}
    public static PeekDeltaPayload between(UUID session,long revision,long previous,PeekProjectionPayload before,PeekProjectionPayload after) {
        if(before==null||before.token()!=after.token()||!before.dimension().equals(after.dimension())
                ||!before.identity().equals(after.identity())||!Objects.equals(before.profile(),after.profile()))
            return new PeekDeltaPayload(session,revision,0,after,Set.of(),Set.of(),Set.of(),Set.of());
        var blocks=changed(before.blocks(),after.blocks());
        // Texture deletion must travel with its block, even if that block state is unchanged.
        for(var key:after.blocks().keySet())if(!Objects.equals(before.textures().get(key),after.textures().get(key)))blocks.put(key,after.blocks().get(key));
        var textures=new HashMap<Long,com.reality.core.creator.appearance.VisualAssetReference>();
        for(var key:blocks.keySet())if(after.textures().containsKey(key))textures.put(key,after.textures().get(key));
        var body=new PeekProjectionPayload(after.token(),after.dimension(),after.identity(),after.profile(),blocks,
                changed(before.entities(),after.entities()),textures,changed(before.items(),after.items()),changed(before.players(),after.players()));
        return new PeekDeltaPayload(session,revision,previous,body,removed(before.blocks(),after.blocks()),
                removed(before.entities(),after.entities()),removed(before.items(),after.items()),removed(before.players(),after.players()));
    }
    public PeekProjectionPayload apply(PeekProjectionPayload before,long currentRevision) {
        if(base==0)return changes;
        if(before==null||base!=currentRevision||before.token()!=changes.token()||!before.dimension().equals(changes.dimension())
                ||!before.identity().equals(changes.identity())||!Objects.equals(before.profile(),changes.profile()))
            throw new IllegalArgumentException("Peek delta baseline mismatch");
        var textures=new HashMap<>(before.textures());removedBlocks.forEach(textures::remove);
        changes.blocks().keySet().forEach(textures::remove);textures.putAll(changes.textures());
        return new PeekProjectionPayload(changes.token(),changes.dimension(),changes.identity(),changes.profile(),
                merge(before.blocks(),changes.blocks(),removedBlocks),merge(before.entities(),changes.entities(),removedEntities),textures,
                merge(before.items(),changes.items(),removedItems),merge(before.players(),changes.players(),removedPlayers));
    }
    private static <K,V> Map<K,V> changed(Map<K,V> before,Map<K,V> after){var result=new HashMap<K,V>();after.forEach((k,v)->{if(!Objects.equals(before.get(k),v))result.put(k,v);});return result;}
    private static <K,V> Set<K> removed(Map<K,V> before,Map<K,V> after){var result=new HashSet<>(before.keySet());result.removeAll(after.keySet());return result;}
    private static <K,V> Map<K,V> merge(Map<K,V> before,Map<K,V> updates,Set<K> removed){var result=new HashMap<>(before);removed.forEach(result::remove);result.putAll(updates);return result;}
}
