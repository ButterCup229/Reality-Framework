package com.reality.neoforge.client.peek;

import com.reality.common.reality.resolve.BlockVisualResolver;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.client.realityobject.ClientRealityObjectCache;
import com.reality.neoforge.client.state.ClientPublishedRuleCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** Value snapshot shared by section builds; equality invalidates geometry only when its appearance changes. */
record PeekSceneSnapshot(Map<ResourceLocation, BlockState> types, Map<BlockPos, BlockState> positions,
                         List<RealityObjectDefinition> objects, Map<BlockPos,VisualAssetReference> textures) {
    PeekSceneSnapshot {
        types=Map.copyOf(types);positions=copyPositions(positions);objects=List.copyOf(objects);textures=copyPositions(textures);
    }
    private static <V> Map<BlockPos,V> copyPositions(Map<BlockPos,V> values){
        var copy=new HashMap<BlockPos,V>();values.forEach((pos,value)->copy.put(pos.immutable(),value));return Map.copyOf(copy);
    }
    static PeekSceneSnapshot capture() {
        var context = PeekSession.context();
        var resolver = new BlockVisualResolver();
        var rules = ClientPublishedRuleCache.getInstance().getPublishedRules().rules();
        var typeMap = new HashMap<ResourceLocation, BlockState>();
        resolver.computeVisualMap(rules, context).forEach((source, target) -> {
            var state = state(target.asString());
            if (state != null) typeMap.put(ResourceLocation.parse(source.asString()), state);
        });
        if (PeekSession.demo) {
            typeMap.put(ResourceLocation.parse("minecraft:grass_block"), Blocks.GOLD_BLOCK.defaultBlockState());
            typeMap.put(ResourceLocation.parse("minecraft:dirt"), Blocks.GOLD_BLOCK.defaultBlockState());
            typeMap.put(ResourceLocation.parse("minecraft:stone"), Blocks.DIAMOND_BLOCK.defaultBlockState());
        }
        var positionMap = new HashMap<BlockPos, BlockState>();
        resolver.computeInstanceVisualMap(rules, context).forEach((id, target) -> {
            var state = state(target.asString());
            if (state != null && (id.dimensionNamespace() + ":" + id.dimensionPath()).equals(PeekSession.dimension))
                positionMap.put(new BlockPos(id.x(), id.y(), id.z()), state);
        });
        boolean published=PublishedPeek.active();
        if(published)positionMap.putAll(PublishedPeek.blocks());
        var objects = ClientRealityObjectCache.getInstance().getAll().stream().map(e -> e.definition())
                .filter(o -> o.dimension().equals(PeekSession.dimension) && o.isActive(context))
                .sorted(Comparator.comparing(o -> o.id().toString())).toList();
        return new PeekSceneSnapshot(typeMap,positionMap,objects,published?PublishedPeek.textures():Map.of());
    }
    /** Texture-only changes still require geometry replacement, but only near those positions. */
    Set<BlockPos> changedPositions(PeekSceneSnapshot previous){
        var positions=new HashSet<BlockPos>(previous.positions.keySet());positions.addAll(this.positions.keySet());
        positions.addAll(previous.textures.keySet());positions.addAll(textures.keySet());
        positions.removeIf(pos->Objects.equals(previous.positions.get(pos),this.positions.get(pos))
                &&Objects.equals(previous.textures.get(pos),textures.get(pos)));
        return Set.copyOf(positions);
    }
    BlockState visual(BlockPos pos, BlockState real) {
        var building=PeekBuildingCache.at(pos);
        if(building!=null&&!(building.getBlock() instanceof com.reality.neoforge.item.blueprint.BlueprintBlock))return building;
        var explicit=positions.get(pos);
        if(explicit!=null)return explicit;
        if(building!=null)return building;
        // getOrDefault eagerly evaluated the fallback even for explicit building cells.
        return types.isEmpty()?real:types.getOrDefault(BuiltInRegistries.BLOCK.getKey(real.getBlock()),real);
    }
    static BlockState state(String id) {
        var key = ResourceLocation.tryParse(id);
        return key != null && BuiltInRegistries.BLOCK.containsKey(key) ? BuiltInRegistries.BLOCK.get(key).defaultBlockState() : null;
    }
}
