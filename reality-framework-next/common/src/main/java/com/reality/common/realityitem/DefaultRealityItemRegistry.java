package com.reality.common.realityitem;

import com.reality.core.id.VariableId;
import com.reality.core.realityitem.RealityItemBehavior;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.realityitem.RealityItemRule;
import com.reality.core.realityitem.RealityItemVisual;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.VariableReference;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe default in-memory implementation of RealityItemRegistry,
 * seeded with standard M4 demonstration items.
 */
public class DefaultRealityItemRegistry implements RealityItemRegistry {

    private final Map<RealityItemId, RealityItemDefinition> definitions = new ConcurrentHashMap<>();

    public DefaultRealityItemRegistry() {
        registerDefaultSeeds();
    }

    private void registerDefaultSeeds() {
        // Seed 1: reality:eldritch_flesh
        // Carrier: rotten_flesh. High SAN: consumable healing meat (+10 SAN). Low SAN (< 50): netherrack-like placed block.
        RealityItemId fleshId = RealityItemId.of("reality", "eldritch_flesh");
        TargetKey carrierFlesh = TargetKey.of("minecraft", "rotten_flesh");
        TargetKey placeBlockFlesh = TargetKey.of("minecraft", "netherrack");

        RealityItemVisual defaultVisual = RealityItemVisual.of(
                "异化血肉",
                List.of(
                        "§7一块微微抽搐的生肉，看起来与普通腐肉无异。",
                        "§a[右键食用] §7吞下它以平息精神创伤（+10 理智）。"
                ),
                carrierFlesh
        );

        RealityItemVisual lowSanVisual = RealityItemVisual.of(
                "§c深渊血肉 (活体)",
                List.of(
                        "§4它在你的掌心缓慢蠕动，散发出不可名状的体温。",
                        "§e[右键地面] §7将其作为实体肉瘤方块扎根于大地。"
                ),
                placeBlockFlesh
        );

        RealityItemBehavior lowSanBehavior = RealityItemBehavior.placeBlock(placeBlockFlesh);

        ComparisonCondition lowSanCond = new ComparisonCondition(
                VariableReference.observer(VariableId.of("reality", "san")),
                ComparisonOperator.LESS_THAN,
                50.0
        );

        RealityItemRule lowSanRule = RealityItemRule.of(10, lowSanCond, lowSanVisual, lowSanBehavior);

        RealityItemDefinition fleshDef = RealityItemDefinition.builder(fleshId, carrierFlesh)
                .defaultVisual(defaultVisual)
                .defaultBehavior(RealityItemBehavior.consume(10.0, List.of()))
                .addRule(lowSanRule)
                .build();

        register(fleshDef);

        // Seed 2: reality:inert_relic
        // Carrier: apple. Demonstrates behavior suppression: even though carrier is edible vanilla food,
        // NONE behavior completely disables eating/consuming.
        RealityItemId relicId = RealityItemId.of("reality", "inert_relic");
        TargetKey carrierApple = TargetKey.of("minecraft", "apple");

        RealityItemVisual relicVisual = RealityItemVisual.of(
                "§8失活圣物",
                List.of(
                        "§7外表看起来是一颗新鲜苹果，但内部完全失活枯竭。",
                        "§c[无法食用] §7进食冲动被现实规则彻底抹除。"
                ),
                carrierApple
        );

        RealityItemDefinition relicDef = RealityItemDefinition.builder(relicId, carrierApple)
                .defaultVisual(relicVisual)
                .defaultBehavior(RealityItemBehavior.none())
                .build();

        register(relicDef);

        // Seed 3: reality:whispering_tome
        // Carrier: book. Demonstrates consuming a non-food carrier to restore SAN (+5 SAN).
        RealityItemId tomeId = RealityItemId.of("reality", "whispering_tome");
        TargetKey carrierBook = TargetKey.of("minecraft", "book");

        RealityItemVisual tomeVisual = RealityItemVisual.of(
                "§5低语魔典",
                List.of(
                        "§d封皮上流淌着诡谲古神的文字。",
                        "§b[右键研读] §7直接抚平躁动的理智（+5 理智）。"
                ),
                carrierBook
        );

        RealityItemDefinition tomeDef = RealityItemDefinition.builder(tomeId, carrierBook)
                .defaultVisual(tomeVisual)
                .defaultBehavior(RealityItemBehavior.consume(5.0, List.of()))
                .build();

        register(tomeDef);

        // Seed 4: reality:reality_wall (Placeable Reality Wall Item)
        RealityItemId wallItemId = RealityItemId.of("reality", "reality_wall");
        TargetKey carrierWall = TargetKey.of("minecraft", "deepslate_tile_wall");
        TargetKey placeRealityWall = TargetKey.of("reality", "reality_wall");

        RealityItemVisual wallVisual = RealityItemVisual.of(
                "§5虚妄之墙",
                List.of(
                        "§7一块介于存在与虚无之间的现实墙体方块。",
                        "§e[右键地面] §7放置一处仅高理智者可见的实体现实墙。",
                        "§b[特性] §7低理智者视其为纯空气且完全穿透无回弹。"
                ),
                carrierWall
        );

        RealityItemDefinition wallDef = RealityItemDefinition.builder(wallItemId, carrierWall)
                .defaultVisual(wallVisual)
                .defaultBehavior(RealityItemBehavior.placeBlock(placeRealityWall))
                .build();

        register(wallDef);
    }

    @Override
    public void register(RealityItemDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        definitions.put(definition.id(), definition);
    }

    @Override
    public Optional<RealityItemDefinition> find(RealityItemId id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(definitions.get(id));
    }

    @Override
    public Collection<RealityItemDefinition> all() {
        return Collections.unmodifiableCollection(definitions.values());
    }

    @Override
    public boolean has(RealityItemId id) {
        Objects.requireNonNull(id, "id must not be null");
        return definitions.containsKey(id);
    }

    @Override
    public void clear() {
        definitions.clear();
    }

    @Override
    public void resetToDefaultSeeds() {
        definitions.clear();
        registerDefaultSeeds();
    }
}
