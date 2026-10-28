package com.reality.neoforge.server.editor.eventrule;

import com.reality.common.editor.variable.VariableEditorService;
import com.reality.common.event.publish.EventPublishResult;
import com.reality.common.event.publish.EventRulePublishService;
import com.reality.common.script.SandboxedScriptEngine;
import com.reality.core.event.EventActionRule;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.eventrules.ClientboundEventRuleSetVersionPayload;
import com.reality.neoforge.network.eventrules.ClientboundSyncDraftEventRulesPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class ServerEventRuleEditorHandler {

    private static final SandboxedScriptEngine SCRIPT_ENGINE = new SandboxedScriptEngine();

    private ServerEventRuleEditorHandler() {}

    public static void handleRequestDraft(ServerPlayer player) {
        Objects.requireNonNull(player, "player must not be null");
        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<EventRulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 事件规则服务尚未初始化。"));
            return;
        }

        EventRulePublishService svc = svcOpt.get();
        syncDraftToPlayer(player, svc);
    }

    public static void handleSaveDraftRule(ServerPlayer player, EventActionRule rule) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(rule, "rule must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        if (rule.ruleId() == null || rule.ruleId().isBlank()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 不能保存草稿：规则 ID 不能为空。"));
            return;
        }
        if (rule.eventType() == null) {
            player.sendSystemMessage(Component.literal("§c[Reality] 不能保存草稿：事件类型不能为空。"));
            return;
        }

        if (rule.hasScript()) {
            SandboxedScriptEngine.ScriptValidationResult scriptRes = SCRIPT_ENGINE.validate(rule.scriptSource());
            if (!scriptRes.isValid()) {
                player.sendSystemMessage(Component.literal("§e[Reality] 草稿含脚本错误，已保留供继续编辑；发布会被拒绝：" + String.join("; ", scriptRes.errors())));
            }
        }

        Optional<EventRulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 事件规则服务尚未初始化。"));
            return;
        }

        EventRulePublishService svc = svcOpt.get();
        try {
            svc.updateDraft(draftRules -> {
                draftRules.removeIf(r -> r.ruleId().equals(rule.ruleId()));
                draftRules.add(rule);
            });
            player.sendSystemMessage(Component.literal("§a[Reality] 已保存事件规则草稿：" + rule.ruleId()));
            syncDraftToCreators(player, svc);
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("§c[Reality] 保存草稿失败：" + e.getMessage()));
        }
    }

    public static void handleDeleteDraftRule(ServerPlayer player, String ruleId) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(ruleId, "ruleId must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<EventRulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 事件规则服务尚未初始化。"));
            return;
        }

        EventRulePublishService svc = svcOpt.get();
        try {
            svc.updateDraft(draftRules -> draftRules.removeIf(r -> r.ruleId().equals(ruleId)));
            player.sendSystemMessage(Component.literal("§a[Reality] 已删除事件规则草稿：" + ruleId));
            syncDraftToCreators(player, svc);
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("§c[Reality] 删除草稿失败：" + e.getMessage()));
        }
    }

    public static void handlePublish(ServerPlayer player, String comment) {
        Objects.requireNonNull(player, "player must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<EventRulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 事件规则服务尚未初始化。"));
            return;
        }

        EventRulePublishService svc = svcOpt.get();
        List<EventActionRule> draft = svc.getDraftRulesSnapshot();
        for (EventActionRule r : draft) {
            if (r.hasScript()) {
                SandboxedScriptEngine.ScriptValidationResult res = SCRIPT_ENGINE.validate(r.scriptSource());
                if (!res.isValid()) {
                    player.sendSystemMessage(Component.literal("§c[Reality] 规则 " + r.ruleId() + " 的脚本未通过验证，不能发布：" + String.join("; ", res.errors())));
                    return;
                }
            }
        }

        EventPublishResult result = svc.publish(comment);
        if (result.success()) {
            player.sendSystemMessage(Component.literal("§a[Reality] 已发布事件规则版本 v" + result.version() + "，规则数：" + result.publishedCount()));
            broadcastVersionToAll(player, result.version(), System.currentTimeMillis(), comment);
            syncDraftToCreators(player, svc);
        } else {
            player.sendSystemMessage(Component.literal("§c[Reality] 发布失败：" + String.join("; ", result.errors())));
        }
    }

    public static void handleRevertDraft(ServerPlayer player) {
        Objects.requireNonNull(player, "player must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<EventRulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 事件规则服务尚未初始化。"));
            return;
        }

        EventRulePublishService svc = svcOpt.get();
        try {
            svc.revertDraftToPublished();
            player.sendSystemMessage(Component.literal("§e[Reality] 草稿已恢复为当前已发布版本。"));
            syncDraftToCreators(player, svc);
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("§c[Reality] 恢复草稿失败：" + e.getMessage()));
        }
    }

    public static void handleRollback(ServerPlayer player, long targetVersion) {
        Objects.requireNonNull(player, "player must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<EventRulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 事件规则服务尚未初始化。"));
            return;
        }

        EventRulePublishService svc = svcOpt.get();
        EventPublishResult res = svc.rollbackToVersion(targetVersion);
        if (res.success()) {
            player.sendSystemMessage(Component.literal("§a[Reality] 已回滚并发布为版本 v" + res.version()));
            if (!res.errors().isEmpty()) player.sendSystemMessage(Component.literal("§e" + String.join("; ",res.errors())));
            broadcastVersionToAll(player, res.version(), System.currentTimeMillis(), "Rollback to v" + targetVersion);
            syncDraftToCreators(player, svc);
        } else {
            player.sendSystemMessage(Component.literal("§c[Reality] 回滚失败：" + String.join("; ", res.errors())));
        }
    }

    private static void syncDraftToPlayer(ServerPlayer player, EventRulePublishService svc) {
        List<EventActionRule> rules = svc.getDraftRulesSnapshot();
        long baseVersion = svc.getPublishedVersion();
        PacketDistributor.sendToPlayer(player, new ClientboundSyncDraftEventRulesPayload(
                baseVersion,
                System.currentTimeMillis(),
                "Draft Snapshot",
                rules
        ));
    }

    private static void syncDraftToCreators(ServerPlayer initiator, EventRulePublishService svc) {
        for (ServerPlayer onlinePlayer : initiator.server.getPlayerList().getPlayers()) {
            if (hasPermission(onlinePlayer)) {
                syncDraftToPlayer(onlinePlayer, svc);
            }
        }
    }

    private static void broadcastVersionToAll(ServerPlayer initiator, long version, long timestamp, String description) {
        PacketDistributor.sendToAllPlayers(new ClientboundEventRuleSetVersionPayload(
                version,
                timestamp,
                description
        ));
    }

    private static boolean hasPermission(ServerPlayer player) {
        return player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL);
    }

    private static void sendPermissionError(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("§c[Reality] 你没有创作者权限（需要 OP 等级 2）。"));
    }

    private static Optional<EventRulePublishService> getPublishService() {
        if (RealityMod.getInstance() == null) return Optional.empty();
        return Optional.ofNullable(RealityMod.getInstance().getEventRulePublishService());
    }
}
