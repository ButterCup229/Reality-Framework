package com.reality.neoforge.rule;

import com.reality.core.rule.model.RuleDefinition;
import java.util.List;
import java.util.Collection;
import com.reality.common.rule.publish.RulePublishService;
import com.reality.common.rule.store.JsonRuleStore;
import com.reality.core.path.WorldPaths;
import com.reality.core.rule.model.RuleSet;
import com.reality.core.rule.validation.RuleValidator;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.NeoForgeNetworkHandler;
import com.reality.neoforge.path.NeoForgePathProvider;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;

/**
 * Platform lifecycle bridge for the Rule publishing and store subsystem.
 */
public class NeoForgeRuleLifecycleManager {

    private final NeoForgePathProvider pathProvider;
    private RulePublishService publishService;

    public NeoForgeRuleLifecycleManager(NeoForgePathProvider pathProvider) {
        this.pathProvider = Objects.requireNonNull(pathProvider, "pathProvider must not be null");
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        try {
            WorldPaths worldPaths = pathProvider.resolveWorldPaths(event.getServer());
            pathProvider.ensureWorldDirectoriesExist(worldPaths);

            JsonRuleStore store = new JsonRuleStore(worldPaths.dataDir(), pathProvider.getPathService());
            RuleValidator validator = new RuleValidator();
            this.publishService = new RulePublishService(store, validator);

            this.publishService.addListener(activeSet -> {
                NeoForgeNetworkHandler.broadcastRuleSetVersion(activeSet.version(), activeSet.size());
                NeoForgeNetworkHandler.broadcastPublishedRules(activeSet);
            });

            // A new or intentionally cleared world must remain free of test rules.

            RealityMod.LOGGER.info("[RealityFramework] Initialized RulePublishService (active published v{} with {} rules, draft with {} rules)",
                    publishService.getPublishedRuleSet().version(),
                    publishService.getPublishedRuleSet().size(),
                    publishService.getDraftSnapshot().size());
        } catch (IOException e) {
            RealityMod.LOGGER.error("[RealityFramework] Failed to initialize RulePublishService", e);
        }
    }

    public void seedM6DemoRules() {
        if (publishService == null) return;
        com.reality.core.id.VariableId sanId = com.reality.core.id.VariableId.of("reality", "san");

        com.reality.core.rule.id.RuleId stoneRuleId = com.reality.core.rule.id.RuleId.of("reality", "demo_stone_drop");
        com.reality.core.rule.model.RuleDefinition stoneDemoRule = new com.reality.core.rule.model.RuleDefinition(
                stoneRuleId,
                "低San石头掉落钻石 (M6演示)",
                "当玩家 SAN < 50 时破坏石头，掉落物由原石替换为钻石",
                com.reality.core.rule.model.TargetSelector.type(com.reality.core.rule.model.TargetKey.of("minecraft", "stone")),
                100, 0, 1, 0, true,
                new com.reality.core.rule.condition.ComparisonCondition(
                        com.reality.core.rule.model.VariableReference.executor(sanId),
                        com.reality.core.rule.condition.ComparisonOperator.LESS_THAN,
                        50.0
                ),
                java.util.Map.of(
                        "drop_clear", com.reality.core.rule.model.RulePropertyValue.flag(true),
                        "drop_add", com.reality.core.rule.model.RulePropertyValue.text("minecraft:diamond:1")
                ),
                java.util.List.of()
        );

        com.reality.core.rule.id.RuleId deepslateRuleId = com.reality.core.rule.id.RuleId.of("reality", "demo_deepslate_drop");
        com.reality.core.rule.model.RuleDefinition deepslateDemoRule = new com.reality.core.rule.model.RuleDefinition(
                deepslateRuleId,
                "低San深板岩掉落绿宝石 (M6演示)",
                "当玩家 SAN < 50 时破坏深板岩，掉落物由深板岩圆石替换为绿宝石",
                com.reality.core.rule.model.TargetSelector.type(com.reality.core.rule.model.TargetKey.of("minecraft", "deepslate")),
                100, 0, 1, 0, true,
                new com.reality.core.rule.condition.ComparisonCondition(
                        com.reality.core.rule.model.VariableReference.executor(sanId),
                        com.reality.core.rule.condition.ComparisonOperator.LESS_THAN,
                        50.0
                ),
                java.util.Map.of(
                        "drop_clear", com.reality.core.rule.model.RulePropertyValue.flag(true),
                        "drop_add", com.reality.core.rule.model.RulePropertyValue.text("minecraft:emerald:1")
                ),
                java.util.List.of()
        );

        publishService.updateDraft(draft -> {
            draft.addOrUpdate(stoneDemoRule);
            draft.addOrUpdate(deepslateDemoRule);
        });
        publishService.publish("Auto-seeded M6 demo rules");
        RealityMod.LOGGER.info("[RealityFramework] Auto-seeded M6 demo rules (Stone->Diamond, Deepslate->Emerald when SAN < 50)");
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (publishService == null) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            RuleSet activeSet = publishService.getPublishedRuleSet();
            NeoForgeNetworkHandler.sendRuleSetVersion(serverPlayer, activeSet.version(), activeSet.size());
            NeoForgeNetworkHandler.sendPublishedRules(serverPlayer, activeSet);
        }
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        this.publishService = null;
    }

    /** Events may arrive before publication or after server shutdown. */
    public static Collection<RuleDefinition> activeRules() {
        var mod = RealityMod.getInstance();
        var manager = mod == null ? null : mod.getRuleLifecycleManager();
        var service = manager == null ? null : manager.publishService;
        var published = service == null ? null : service.getPublishedRuleSet();
        return published == null ? List.of() : published.rules();
    }

    public Optional<RulePublishService> getPublishService() {
        return Optional.ofNullable(publishService);
    }
}
