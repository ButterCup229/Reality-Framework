package com.reality.neoforge.network.editor;

import com.reality.common.editor.block.BlockRuleEditorService;
import com.reality.common.editor.entity.EntityRuleEditorService;
import com.reality.common.editor.variable.VariableEditorService;
import com.reality.core.container.ContainerId;
import com.reality.core.rule.condition.*;
import com.reality.core.rule.model.*;
import com.reality.core.target.BlockTargetIdentity;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.container.NeoForgePersonalContainerService;
import com.reality.neoforge.container.adapter.StorageBlockAdapterRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Container and visual edits are explicit separate operations. */
public record ServerboundConfigureBlockTargetPayload(UUID requestId, long expectedVersion,
        String dimension, String blockType, BlockPos pos, boolean unbindContainer, boolean bindContainer,
        String containerTitle, boolean enableBranch, String branchVar, String branchOp,
        double branchThreshold, String branchTitle, boolean createVisualRule, List<VisualStageData> visualStages)
        implements CustomPacketPayload {
    public record VisualStageData(String variable, String op, double threshold, String visualBlock, int priority) {
        public VisualStageData { new BlockRuleEditorService.Stage(variable, op, threshold, visualBlock, priority); }
        public BlockRuleEditorService.Stage stage() { return new BlockRuleEditorService.Stage(variable, op, threshold, visualBlock, priority); }
    }
    public static final Type<ServerboundConfigureBlockTargetPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "configure_block_target"));
    public static final StreamCodec<FriendlyByteBuf, ServerboundConfigureBlockTargetPayload> STREAM_CODEC =
            StreamCodec.of(ServerboundConfigureBlockTargetPayload::write, ServerboundConfigureBlockTargetPayload::read);
    public ServerboundConfigureBlockTargetPayload {
        Objects.requireNonNull(requestId); Objects.requireNonNull(pos);
        ResourceLocation.parse(dimension); ResourceLocation.parse(blockType);
        visualStages = List.copyOf(visualStages);
        if (expectedVersion < 0 || visualStages.size() > BlockRuleEditorService.MAX_STAGES) throw new IllegalArgumentException("Invalid block edit size/version");
        if ((bindContainer && unbindContainer) || ((bindContainer || unbindContainer) && (createVisualRule || !visualStages.isEmpty()))) throw new IllegalArgumentException("请分别保存容器和拟态配置");
        if (containerTitle.length() > 128 || branchTitle.length() > 128) throw new IllegalArgumentException("标题过长");
        if (bindContainer && enableBranch) {
            EntityRuleEditorService.parseReference(branchVar); ComparisonOperator.valueOf(branchOp);
            if (!Double.isFinite(branchThreshold)) throw new IllegalArgumentException("分支阈值必须为有限数值");
        }
    }
    public static void write(FriendlyByteBuf b, ServerboundConfigureBlockTargetPayload p) {
        b.writeUUID(p.requestId); b.writeVarLong(p.expectedVersion); b.writeUtf(p.dimension,128); b.writeUtf(p.blockType,128);
        b.writeBlockPos(p.pos); b.writeBoolean(p.unbindContainer); b.writeBoolean(p.bindContainer);
        b.writeUtf(p.containerTitle,128); b.writeBoolean(p.enableBranch); b.writeUtf(p.branchVar,128); b.writeUtf(p.branchOp,32);
        b.writeDouble(p.branchThreshold); b.writeUtf(p.branchTitle,128); b.writeBoolean(p.createVisualRule);
        b.writeVarInt(p.visualStages.size());
        for (var s : p.visualStages) { b.writeUtf(s.variable,128); b.writeUtf(s.op,32); b.writeDouble(s.threshold); b.writeUtf(s.visualBlock,128); b.writeInt(s.priority); }
    }
    public static ServerboundConfigureBlockTargetPayload read(FriendlyByteBuf b) {
        UUID request = b.readUUID(); long version = b.readVarLong(); String dimension = b.readUtf(128), type = b.readUtf(128);
        BlockPos pos = b.readBlockPos(); boolean unbind = b.readBoolean(), bind = b.readBoolean(); String title = b.readUtf(128);
        boolean branch = b.readBoolean(); String variable = b.readUtf(128), op = b.readUtf(32); double threshold = b.readDouble();
        String branchTitle = b.readUtf(128); boolean visual = b.readBoolean(); int count = b.readVarInt();
        if (count < 0 || count > BlockRuleEditorService.MAX_STAGES) throw new IllegalArgumentException("Invalid block stage count");
        List<VisualStageData> stages = new ArrayList<>(count);
        for (int i = 0; i < count; i++) stages.add(new VisualStageData(b.readUtf(128),b.readUtf(32),b.readDouble(),b.readUtf(128),b.readInt()));
        return new ServerboundConfigureBlockTargetPayload(request,version,dimension,type,pos,unbind,bind,title,branch,variable,op,threshold,branchTitle,visual,stages);
    }
    public static void handle(ServerboundConfigureBlockTargetPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            long version = p.expectedVersion; boolean success = false; String message;
            try {
                if (!player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) throw new IllegalArgumentException("权限不足");
                var level = player.serverLevel();
                if (!level.dimension().location().toString().equals(p.dimension) || !level.hasChunkAt(p.pos)
                        || player.distanceToSqr(p.pos.getCenter()) > 64 * 64
                        || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(p.pos).getBlock()).toString().equals(p.blockType))
                    throw new IllegalArgumentException("方块已变化、距离过远或维度不同，请重新打开编辑器");
                var mod = RealityMod.getInstance();
                var containers = NeoForgePersonalContainerService.getInstance();
                if (p.unbindContainer || p.bindContainer) {
                    if (!containers.isInitialized()) throw new IllegalArgumentException("容器服务未就绪，原数据未修改");
                    if (p.unbindContainer) {
                        containers.unbindAt(p.dimension, p.pos);
                        message = "已解绑个人容器；库存和拟态规则保留";
                    } else {
                        var old = containers.getContainerAt(level, p.pos);
                        var location = ResourceLocation.parse(p.dimension);
                        var identity = BlockTargetIdentity.of(location.getNamespace(),location.getPath(),p.pos.getX(),p.pos.getY(),p.pos.getZ());
                        ContainerId id = old.map(d -> d.id()).orElseGet(() -> ContainerId.of("reality", "block_" + UUID.nameUUIDFromBytes(identity.toInstanceKey().asString().getBytes(java.nio.charset.StandardCharsets.UTF_8))));
                        int slots = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(level,p.pos,level.getBlockState(p.pos)).getSlotCount(level,p.pos,level.getBlockState(p.pos));
                        if (p.enableBranch) {
                            var ref = EntityRuleEditorService.parseReference(p.branchVar);
                            if (mod.getPlayerStateManager().getVariableRegistry().find(ref.variableId()).isEmpty()) throw new IllegalArgumentException("分支变量未定义");
                            if (ref.targetType() == VariableTargetType.OBSERVER) ref = VariableReference.player(ref.variableId());
                            if (ref.targetType() != VariableTargetType.PLAYER_SELF && ref.targetType() != VariableTargetType.WORLD) throw new IllegalArgumentException("容器分支只支持玩家或世界变量");
                            containers.bindConditionalContainer(id,p.dimension,p.pos,new ComparisonCondition(ref,ComparisonOperator.valueOf(p.branchOp),p.branchThreshold),p.containerTitle,p.branchTitle,slots);
                        } else containers.bindContainer(id,p.dimension,p.pos,p.containerTitle,slots);
                        message = "已保存个人容器；拟态规则未修改";
                    }
                    success = true;
                } else {
                    var service = mod.getRuleLifecycleManager().getPublishService().orElseThrow();
                    var dim = ResourceLocation.parse(p.dimension);
                    var target = TargetSelector.instance(BlockTargetIdentity.of(dim.getNamespace(),dim.getPath(),p.pos.getX(),p.pos.getY(),p.pos.getZ()).toInstanceKey());
                    String legacy = "mimic_" + p.pos.getX() + "_" + p.pos.getY() + "_" + p.pos.getZ() + "_s";
                    BlockRuleEditorService.read(target,legacy,service.getPublishedRuleSet().rules());
                    for (var stage : p.visualStages) {
                        var ref = EntityRuleEditorService.parseReference(stage.variable);
                        if (!Set.of(VariableTargetType.OBSERVER,VariableTargetType.PLAYER_SELF,VariableTargetType.WORLD).contains(ref.targetType())) throw new IllegalArgumentException("方块拟态只支持观察者、玩家或世界变量");
                        if (mod.getPlayerStateManager().getVariableRegistry().find(ref.variableId()).isEmpty()) throw new IllegalArgumentException("变量未定义: " + ref.variableId());
                        if (!BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(stage.visualBlock))) throw new IllegalArgumentException("方块不存在: " + stage.visualBlock);
                    }
                    var result = service.publishScoped(p.expectedVersion,r -> BlockRuleEditorService.owns(r,target,legacy),BlockRuleEditorService.compile(target,p.createVisualRule ? p.visualStages.stream().map(VisualStageData::stage).toList() : List.of()),"Block editor");
                    success = result.success(); if (success) version = result.version();
                    message = success ? "已保存拟态；其他规则、草稿、容器和现实对象均保留" : String.join("; ", result.errors());
                    if (success && !result.errors().isEmpty()) message += "; " + String.join("; ", result.errors());
                }
            } catch (Exception e) { message = "保存未完成: " + e.getMessage(); }
            PacketDistributor.sendToPlayer(player,new ClientboundEntityEditorResultPayload(p.requestId,success,version,message.substring(0,Math.min(1000,message.length()))));
        });
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
