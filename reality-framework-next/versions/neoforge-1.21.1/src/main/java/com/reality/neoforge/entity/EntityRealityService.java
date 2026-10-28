package com.reality.neoforge.entity;

import com.reality.common.entity.EntityRuleIndex;
import com.reality.common.entity.EntityRuleResolver;
import com.reality.common.entity.EntityEvaluationContext;
import com.reality.core.rule.model.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.target.NeoForgeTargetAdapter;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;

/** Resolves one shared entity relative to one player entirely on the server. */
public final class EntityRealityService {
    private static final NeoForgeTargetAdapter TARGETS = new NeoForgeTargetAdapter();
    private static RuleSet indexedSet;
    private static EntityRuleIndex index = new EntityRuleIndex(List.of());
    public static void clear() { indexedSet = null; index = new EntityRuleIndex(List.of()); }
    public static long version() { return published().version(); }
    private static RuleSet published() {
        var mod = RealityMod.getInstance();
        if (mod == null || mod.getRuleLifecycleManager() == null) return RuleSet.empty();
        return mod.getRuleLifecycleManager().getPublishService()
                .map(service -> service.getPublishedRuleSet()).orElseGet(RuleSet::empty);
    }
    public static List<RuleDefinition> candidates(LivingEntity entity) {
        RuleSet set = published();
        if (indexedSet != set) { indexedSet = set; index = new EntityRuleIndex(set.rules()); }
        return index.candidates(TARGETS.fromEntity(entity));
    }
    public static Map<String, RulePropertyValue> resolve(LivingEntity entity, ServerPlayer player) {
        return resolve(entity,player,BlueprintEntityRuntime.view(entity,player));
    }
    static Map<String, RulePropertyValue> resolve(LivingEntity entity,ServerPlayer player,BlueprintEntityRuntime.View blueprint){
        var rules = candidates(entity);
        if (rules.isEmpty()&&blueprint==null) return Map.of();
        var mod = RealityMod.getInstance();
        if (mod == null || mod.getHolderBridge() == null) return Map.of();
        var result=new LinkedHashMap<String,RulePropertyValue>();
        if(!rules.isEmpty()){
            var bridge=mod.getHolderBridge();
            var context=new EntityEvaluationContext(player.getUUID(),bridge.ofPlayer(player),bridge.ofEntity(entity),bridge.ofLevel(entity.level()),entity.level().getGameTime(),entity.level().getMaxLocalRawBrightness(entity.blockPosition()));
            result.putAll(EntityRuleResolver.resolve(TARGETS.fromEntity(entity),rules,context));
        }
        if(blueprint!=null){var p=blueprint.properties();result.put("visual_entity",new RulePropertyValue.Text(blueprint.selected().appearance()));result.put("visual_name",new RulePropertyValue.Text(blueprint.selected().name()));result.put(EntityRuleResolver.INTERACTION,new RulePropertyValue.Flag(p.interactable()));if(p.health()!=null)result.put(EntityRuleResolver.MAX_HEALTH,new RulePropertyValue.Numeric(p.health()));}
        return Map.copyOf(result);
    }

    /** Server-thread, read-only appearance query. No holder registration, auto-binding or actions. */
    public static String previewAppearance(LivingEntity entity, ServerPlayer player,
            Map<VariableReference, Double> overrides) {
        var mod = RealityMod.getInstance();
        if (mod == null || mod.getHolderBridge() == null) return "";
        var base = new PeekReadContext(entity, player);
        var context = new com.reality.core.rule.context.PreviewEvaluationContext(base, overrides);
        return new com.reality.common.reality.resolve.EntityVisualResolver()
                .resolve(TARGETS.fromEntity(entity), candidates(entity), context)
                .disguisedEntityType().map(TargetKey::asString).orElse("");
    }
}
