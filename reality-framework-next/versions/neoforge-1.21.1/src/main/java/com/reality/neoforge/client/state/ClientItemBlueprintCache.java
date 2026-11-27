package com.reality.neoforge.client.state;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.ItemBlueprint;
import java.util.*;

/** Read-only remote definitions. Never read the integrated server's mutable registry from client code. */
public final class ClientItemBlueprintCache {
    private static Map<UUID, ItemBlueprint> items = Map.of();
    private static Set<UUID> inactive=Set.of();
    public static void setInactive(Set<UUID> ids){inactive=Set.copyOf(ids);}
    public static boolean active(UUID id){return !inactive.contains(id);}
    private static Set<UUID> individual=Set.of();
    private static Map<UUID,Map<UUID,Set<UUID>>> interactions=Map.of();
    private static Map<UUID,String> revisions=Map.of();
    private static final Map<String,ItemBlueprint> snapshots=new LinkedHashMap<>();
    private static int snapshotBytes;
    private ClientItemBlueprintCache() {}
    public static Optional<ItemBlueprint> find(UUID id) { return active(id)?Optional.ofNullable(items.get(id)):Optional.empty(); }
    /** Text is intrinsic metadata, including while runtime abilities are stopped. Never exposes capabilities. */
    public static Optional<com.reality.core.creator.content.ObjectText> baseText(UUID id, String reference) {
        var definition = reference.isEmpty() ? items.get(id) : snapshots.get(reference);
        return definition != null && definition.id().equals(id) ? Optional.of(definition.baseText()) : Optional.empty();
    }
    public static String revision(UUID id){return revisions.get(id);}
    public static boolean requiresIndividual(UUID id){return individual.contains(id);}
    public static boolean predictsInteraction(UUID item,UUID flow,UUID owner){return owner!=null&&interactions.getOrDefault(item,Map.of()).getOrDefault(flow,Set.of()).contains(owner);}
    public static Optional<ItemBlueprint> snapshot(String ref){return Optional.ofNullable(snapshots.get(ref)).filter(d->active(d.id()));}
    public static void acceptSnapshot(String ref,ItemBlueprint definition,boolean refresh){
        if(ref==null||!ref.matches("[0-9a-f]{64}")||!com.reality.common.creator.content.ItemDefinitionProjection.isPublic(definition))throw new IllegalArgumentException("物品公开配置不符");
        // Private content reference and public projection hash are intentionally different.
        // The codec verifies the public hash; the server supplies this immutable mapping.
        var previous=snapshots.get(ref);
        if(previous!=null&&!previous.equals(definition))throw new IllegalArgumentException("不可变物品投影已改变");
        if(!snapshots.containsKey(ref)){
            int bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(definition).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if(bytes>com.reality.common.creator.content.ItemDefinitionSnapshotStore.MAX_RECORD_BYTES||snapshots.size()>=com.reality.common.creator.content.ItemDefinitionSnapshotStore.MAX_ENTRIES||snapshotBytes+bytes>com.reality.common.creator.content.ItemDefinitionSnapshotStore.MAX_TOTAL_BYTES)throw new IllegalArgumentException("物品配置同步超出容量");
            snapshots.put(ref,definition);snapshotBytes+=bytes;
        }
        if(refresh)refreshAssets();
    }
    private static void refreshAssets(){
        var all=new ArrayList<>(items.values());all.addAll(snapshots.values());
        com.reality.neoforge.client.resource.ClientPublishedItemAssets.definitionsChanged(all);
    }
    public static void replace(List<ItemBlueprint> definitions) {
        replace(definitions,definitions.stream().filter(ItemBlueprint::requiresIndividual).map(ItemBlueprint::id).collect(java.util.stream.Collectors.toUnmodifiableSet()));
    }
    public static void replace(List<ItemBlueprint> definitions,Set<UUID> required) {
        var hints=new LinkedHashMap<UUID,Map<UUID,Set<UUID>>>();for(var item:definitions){var flows=com.reality.common.creator.content.ItemDefinitionProjection.interactions(item);if(!flows.isEmpty())hints.put(item.id(),flows);}replace(definitions,required,hints);
    }
    public static void replace(List<ItemBlueprint> definitions,Set<UUID> required,Map<UUID,Map<UUID,Set<UUID>>> hints) {
        var versions=new HashMap<UUID,String>();for(var d:definitions)versions.put(d.id(),com.reality.common.creator.content.ItemDefinitionSnapshotStore.fingerprint(d));
        replace(definitions,required,hints,versions);
    }
    public static void replace(List<ItemBlueprint> definitions,Set<UUID> required,Map<UUID,Map<UUID,Set<UUID>>> hints,Map<UUID,String> versions) {
        // The connection protocol already agrees on the current schema. This is a live
        // projection, not a v1 disk file; new capabilities must survive validation here.
        var validated = new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT, definitions);
        var next = new LinkedHashMap<UUID, ItemBlueprint>();
        for (var item : validated.items()) next.put(item.id(), item);
        if(!next.keySet().containsAll(required))throw new IllegalArgumentException("独立物品提示没有对应模板");
        var flags=Set.copyOf(required);var safe=new LinkedHashMap<UUID,Map<UUID,Set<UUID>>>();hints.forEach((id,flows)->{var copy=new LinkedHashMap<UUID,Set<UUID>>();flows.forEach((flow,owners)->copy.put(flow,Set.copyOf(owners)));safe.put(id,Map.copyOf(copy));});
        var checkedVersions=Map.copyOf(versions);if(!next.keySet().equals(checkedVersions.keySet())||checkedVersions.values().stream().anyMatch(v->!v.matches("[a-f0-9]{64}")))throw new IllegalArgumentException("物品显示版本不完整");
        items = Collections.unmodifiableMap(next);individual=flags;interactions=Map.copyOf(safe);revisions=checkedVersions;
        ClientItemBudgetViews.clear();
        refreshAssets();
        com.reality.neoforge.client.render.item.ClientBlueprintView.clear();
        com.reality.neoforge.client.render.block.ClientBlueprintBlocks.definitionsChanged();
    }
    public static void clear() { inactive=Set.of(); ClientItemBudgetViews.clear();revisions=Map.of();com.reality.neoforge.client.render.block.ClientBlueprintBlocks.clear(); com.reality.neoforge.client.render.item.ClientBlueprintView.clear(); items = Map.of();individual=Set.of();interactions=Map.of(); snapshots.clear();snapshotBytes=0;com.reality.neoforge.client.resource.ClientPublishedItemAssets.clearSession(); ClientBlueprintWorldValues.clear(); com.reality.neoforge.item.blueprint.BlueprintItem.clearClient(); }
}
