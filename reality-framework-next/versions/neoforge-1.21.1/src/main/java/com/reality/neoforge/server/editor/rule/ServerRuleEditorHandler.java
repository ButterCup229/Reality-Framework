package com.reality.neoforge.server.editor.rule;

import com.reality.common.editor.variable.VariableEditorService;
import com.reality.common.rule.publish.PublishResult;
import com.reality.common.rule.publish.RollbackResult;
import com.reality.common.rule.publish.RulePublishService;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RuleDraft;
import com.reality.core.rule.validation.RuleValidator;
import com.reality.core.validation.ValidationResult;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.rules.ClientboundSyncDraftRulesPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Objects;
import java.util.Optional;

/**
 * Server-side handler processing creator rule studio requests.
 * Strictly verifies player permissions and delegates all mutating actions
 * exclusively to the T06 {@link RulePublishService} API.
 */
public final class ServerRuleEditorHandler {

    private static final RuleValidator VALIDATOR = new RuleValidator();

    private ServerRuleEditorHandler() {}

    public static void handleRequestDraft(ServerPlayer player) {
        Objects.requireNonNull(player, "player must not be null");
        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<RulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return;
        }

        RuleDraft draft = svcOpt.get().getDraftSnapshot();
        PacketDistributor.sendToPlayer(player, new ClientboundSyncDraftRulesPayload(
                draft.getBaseVersion(),
                draft.getModifiedTimestamp(),
                draft.getDescription(),
                draft.rules()
        ));
    }

    public static void handleSaveDraftRule(ServerPlayer player, RuleDefinition rule) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(rule, "rule must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        ValidationResult validation = VALIDATOR.validateRule(rule);
        if (!validation.isValid()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则校验失败: " + String.join("; ", validation.errors())));
            return;
        }

        Optional<RulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return;
        }

        RulePublishService svc = svcOpt.get();
        svc.updateDraft(draft -> draft.addOrUpdate(rule));

        player.sendSystemMessage(Component.literal("§a[Reality] 已成功保存规则至草稿: " + rule.id()));
        syncDraftToCreators(player, svc);
    }

    public static void handleDeleteDraftRule(ServerPlayer player, RuleId ruleId) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(ruleId, "ruleId must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<RulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return;
        }

        RulePublishService svc = svcOpt.get();
        svc.updateDraft(draft -> draft.remove(ruleId));

        player.sendSystemMessage(Component.literal("§e[Reality] 已从草稿中删除规则: " + ruleId));
        syncDraftToCreators(player, svc);
    }

    public static void handleSetRuleEnabled(ServerPlayer player, RuleId ruleId, boolean enabled) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(ruleId, "ruleId must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<RulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return;
        }

        RulePublishService svc = svcOpt.get();
        boolean updated = svc.setRuleEnabledInDraft(ruleId, enabled);
        if (updated) {
            player.sendSystemMessage(Component.literal("§a[Reality] 规则 " + ruleId + (enabled ? " §a已启用" : " §7已禁用")));
            syncDraftToCreators(player, svc);
        } else {
            player.sendSystemMessage(Component.literal("§c[Reality] 草稿中未找到规则: " + ruleId));
        }
    }

    public static void handleCopyDraftRule(ServerPlayer player, RuleId sourceId, RuleId targetId, String newDisplayName) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(sourceId, "sourceId must not be null");
        Objects.requireNonNull(targetId, "targetId must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<RulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return;
        }

        RulePublishService svc = svcOpt.get();
        try {
            svc.copyRuleInDraft(sourceId, targetId, newDisplayName);
            player.sendSystemMessage(Component.literal("§a[Reality] 已成功复制规则至 " + targetId));
            syncDraftToCreators(player, svc);
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("§c[Reality] 复制规则失败: " + e.getMessage()));
        }
    }

    public static void handlePublish(ServerPlayer player, String comment) {
        Objects.requireNonNull(player, "player must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<RulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return;
        }

        RulePublishService svc = svcOpt.get();
        PublishResult result = svc.publish(comment);
        if (result.success()) {
            player.sendSystemMessage(Component.literal("§a[Reality] 规则集已成功原子发布为 v" + result.version() + " (共 " + result.publishedSet().size() + " 条规则)"));
            syncDraftToCreators(player, svc);
        } else {
            player.sendSystemMessage(Component.literal("§c[Reality] 发布失败 (已原子回滚): " + String.join("; ", result.errors())));
        }
    }

    public static void handleRollback(ServerPlayer player, long targetVersion) {
        Objects.requireNonNull(player, "player must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        if (targetVersion < 0) {
            player.sendSystemMessage(Component.literal("§c[Reality] 回滚版本号不能为负数。"));
            return;
        }

        Optional<RulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return;
        }

        RulePublishService svc = svcOpt.get();
        RollbackResult result = svc.rollback(targetVersion);
        if (result.success()) {
            player.sendSystemMessage(Component.literal("§a[Reality] 已成功回滚至历史版本 v" + targetVersion + " (生成新发布版本 v" + result.newVersion() + ")"));
            syncDraftToCreators(player, svc);
        } else {
            player.sendSystemMessage(Component.literal("§c[Reality] 回滚失败: " + String.join("; ", result.errors())));
        }
    }

    public static void handleRevertDraft(ServerPlayer player) {
        Objects.requireNonNull(player, "player must not be null");

        if (!hasPermission(player)) {
            sendPermissionError(player);
            return;
        }

        Optional<RulePublishService> svcOpt = getPublishService();
        if (svcOpt.isEmpty()) {
            player.sendSystemMessage(Component.literal("§c[Reality] 规则生命周期服务尚未就绪"));
            return;
        }

        RulePublishService svc = svcOpt.get();
        svc.revertDraftToPublished();
        player.sendSystemMessage(Component.literal("§e[Reality] 草稿已还原为当前已发布版本内容"));
        syncDraftToCreators(player, svc);
    }

    private static void syncDraftToPlayer(ServerPlayer player, RulePublishService svc) {
        RuleDraft draft = svc.getDraftSnapshot();
        PacketDistributor.sendToPlayer(player, new ClientboundSyncDraftRulesPayload(
                draft.getBaseVersion(),
                draft.getModifiedTimestamp(),
                draft.getDescription(),
                draft.rules()
        ));
    }

    /**
     * A draft is shared creator work. After a write succeeds every currently authorised
     * creator receives the canonical server snapshot, while ordinary players never receive it.
     */
    private static void syncDraftToCreators(ServerPlayer initiator, RulePublishService svc) {
        for (ServerPlayer onlinePlayer : initiator.server.getPlayerList().getPlayers()) {
            if (hasPermission(onlinePlayer)) {
                syncDraftToPlayer(onlinePlayer, svc);
            }
        }
    }

    private static boolean hasPermission(ServerPlayer player) {
        return player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL);
    }

    private static void sendPermissionError(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("§c[Reality] 权限不足：需要管理员 (OP 等级 2) 权限。"));
    }

    private static Optional<RulePublishService> getPublishService() {
        return RealityMod.getInstance().getRuleLifecycleManager().getPublishService();
    }
}
