package com.reality.neoforge.network.creator;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.neoforge.client.state.ClientItemBlueprintCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.reality.common.creator.content.ItemDefinitionProjection;

/** Public appearance/capability definitions only; never contains player values or local file paths. */
public record ItemBlueprintsPayload(ItemBlueprintStore.Catalog catalog,Hints hints) implements CustomPacketPayload {
    public record Hints(Set<UUID> individual,Map<UUID,Map<UUID,Set<UUID>>> interactions,Map<UUID,String> revisions,Set<UUID> inactive){
        public Hints(Set<UUID> individual,Map<UUID,Map<UUID,Set<UUID>>> interactions,Map<UUID,String> revisions){this(individual,interactions,revisions,Set.of());}
        public Hints{
            inactive=inactive==null?Set.of():Set.copyOf(inactive);if(inactive.size()>512)throw new IllegalArgumentException("停用内容提示超过容量");
            individual=Set.copyOf(individual);if(individual.size()>128||interactions.size()>128)throw new IllegalArgumentException("物品操作预测超过容量");
            revisions=Map.copyOf(revisions);if(revisions.size()>128||revisions.values().stream().anyMatch(s->!s.matches("[a-f0-9]{64}")))throw new IllegalArgumentException("物品配置版本无效");
            var safe=new LinkedHashMap<UUID,Map<UUID,Set<UUID>>>();interactions.forEach((item,flows)->{var copy=new LinkedHashMap<UUID,Set<UUID>>();flows.forEach((flow,owners)->copy.put(flow,Set.copyOf(owners)));safe.put(item,Map.copyOf(copy));});interactions=Map.copyOf(safe);
        }
    }
    public ItemBlueprintsPayload(ItemBlueprintStore.Catalog catalog){this(catalog,hints(catalog));}
    public ItemBlueprintsPayload(ItemBlueprintStore.Catalog catalog,Set<UUID> inactive){this(catalog,hints(catalog,inactive));}
    private static Hints hints(ItemBlueprintStore.Catalog catalog,Set<UUID> inactive){var hints=hints(catalog);return new Hints(hints.individual(),hints.interactions(),hints.revisions(),inactive);}
    private static Hints hints(ItemBlueprintStore.Catalog catalog){
        var individual=new HashSet<UUID>();var interactions=new LinkedHashMap<UUID,Map<UUID,Set<UUID>>>();
        for(var item:catalog.items()){if(item.requiresIndividual())individual.add(item.id());var flows=ItemDefinitionProjection.interactions(item);if(!flows.isEmpty())interactions.put(item.id(),flows);}
        var revisions=new LinkedHashMap<UUID,String>();for(var item:catalog.items())revisions.put(item.id(),com.reality.common.creator.content.ItemDefinitionSnapshotStore.fingerprint(item));
        return new Hints(individual,interactions,revisions);
    }
    public Set<UUID> individual(){return hints.individual();}
    public static final Type<ItemBlueprintsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("reality", "item_blueprints"));
    public static final StreamCodec<FriendlyByteBuf, ItemBlueprintsPayload> STREAM_CODEC = StreamCodec.of(
            (b,p) -> {
                byte[] bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.catalog).getBytes(StandardCharsets.UTF_8);
                if(bytes.length>256_000)throw new IllegalArgumentException("物品目录过大");
                b.writeByteArray(bytes);
                byte[] hints=com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.hints).getBytes(StandardCharsets.UTF_8);if(hints.length>256_000)throw new IllegalArgumentException("物品预测提示过大");b.writeByteArray(hints);
            },
            b -> {
                var catalog=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(new String(b.readByteArray(256_000), StandardCharsets.UTF_8), ItemBlueprintStore.Catalog.class);
                var hints=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(new String(b.readByteArray(256_000),StandardCharsets.UTF_8),Hints.class);
                return new ItemBlueprintsPayload(catalog,hints);
            });
    public ItemBlueprintsPayload {
        Objects.requireNonNull(catalog);Objects.requireNonNull(hints);
        var ids=catalog.items().stream().map(com.reality.core.creator.content.ItemBlueprint::id).collect(java.util.stream.Collectors.toSet());
        if(!ids.containsAll(hints.individual())||!ids.containsAll(hints.interactions().keySet())||!ids.equals(hints.revisions().keySet()))throw new IllegalArgumentException("物品操作预测没有对应模板");
        for(var item:catalog.items())for(var row:hints.interactions().getOrDefault(item.id(),Map.of()).entrySet()){
            var flow=item.placements().values().stream().filter(b->b.id().equals(row.getKey())).findFirst().orElseThrow(()->new IllegalArgumentException("互动提示没有对应放置流程"));
            var owners=flow.canvas().nodes().stream().filter(com.reality.core.creator.trigger.CanvasItemProgram.Node::object).map(com.reality.core.creator.trigger.CanvasItemProgram.Node::id).collect(java.util.stream.Collectors.toSet());
            if(!owners.containsAll(row.getValue()))throw new IllegalArgumentException("互动提示没有对应方块对象");
        }
        catalog=new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,catalog.items().stream().map(ItemDefinitionProjection::create).toList());
    }
    public static void handle(ItemBlueprintsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {ClientItemBlueprintCache.setInactive(payload.hints.inactive());ClientItemBlueprintCache.replace(payload.catalog.items(),payload.hints.individual(),payload.hints.interactions(),payload.hints.revisions());});
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
