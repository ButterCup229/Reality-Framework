package com.reality.neoforge.holder;

import com.reality.common.playerstate.PlayerStateService;
import com.reality.common.playerstate.PlayerVariableState;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import com.reality.neoforge.storage.NeoForgePlayerStateManager;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * Adapter that makes the established T02 player state the PLAYER Holder.
 * It deliberately does not keep a second map: values therefore retain T02
 * clamping, network synchronisation and world-data persistence.
 */
final class NeoForgePlayerVariableHolder implements com.reality.common.creator.effect.PlayerRotationTarget, com.reality.common.creator.content.ObjectStageTarget,com.reality.common.creator.trigger.TriggerQuotaTarget, com.reality.common.creator.media.PlayerMediaTarget, VariableHolder, com.reality.common.creator.effect.NativeAttributeTarget, com.reality.common.creator.effect.NativeStatusTarget,com.reality.common.creator.player.PlayerDisplayTarget,com.reality.common.creator.player.PlayerBehaviorTarget, com.reality.common.creator.player.PlayerInventoryTarget {
    @Override public java.util.UUID objectStage(java.util.UUID flow){return ObjectStageData.get(player.getPersistentData(),flow);}
    @Override public void objectStage(java.util.UUID flow,java.util.UUID node){ObjectStageData.put(player.getPersistentData(),flow,node);}
    @Override public String playerName(){return player.getGameProfile().getName();}
    @Override public com.reality.common.creator.effect.ReversibleChange planMedia(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.Effect> effects,com.reality.core.holder.RuleEffectSource source){return com.reality.neoforge.creator.media.PlayerMediaEvents.plan(player,effects,source);}
    @Override public com.reality.common.creator.effect.ReversibleChange planPlayerInventory(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.Effect> effects,com.reality.core.holder.RuleEffectSource source){return com.reality.neoforge.creator.player.PlayerInventoryEventSelection.plan(player,effects,source);}
    @Override public com.reality.common.creator.effect.ReversibleChange planPlayerBehaviors(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.Effect> effects){return com.reality.neoforge.creator.player.PlayerBehaviorTimedEvents.plan(player,effects);}
    @Override public com.reality.common.creator.effect.ReversibleChange planPlayerBehaviors(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.Effect> effects,com.reality.core.holder.RuleEffectSource source){return com.reality.neoforge.creator.player.PlayerBehaviorTimedEvents.plan(player,effects,source);}
    @Override public com.reality.common.creator.effect.ReversibleChange planPlayerDisplays(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.Effect> effects){return com.reality.neoforge.creator.player.PlayerDisplayEvents.plan(player,effects);}
    @Override public com.reality.common.creator.effect.ReversibleChange planPlayerDisplays(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.Effect> effects,com.reality.core.holder.RuleEffectSource source){return com.reality.neoforge.creator.player.PlayerDisplayEvents.plan(player,effects,source);}
    @Override public com.reality.common.creator.effect.ReversibleChange planNativeAttributes(java.util.List<com.reality.core.creator.effect.CanvasNativeAttributes.Action> actions){return NativeAttributeEffects.plan(player,actions);}
    @Override public com.reality.common.creator.effect.ReversibleChange planNativeAttributes(java.util.List<com.reality.core.creator.effect.CanvasNativeAttributes.Action> actions,com.reality.core.holder.RuleEffectSource source){return NativeAttributeEffects.plan(player,actions,source);}
    @Override public Change planNativeStatus(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus> statuses){return NativeStatusEffects.plan(player,statuses);}
    @Override public Change planNativeStatus(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus> statuses,VariableHolder actor){return NativeStatusEffects.plan(player,statuses,NativeStatusEffects.source(actor));}
    @Override public Change planNativeStatus(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus> statuses,VariableHolder actor,com.reality.core.holder.RuleEffectSource source){return NativeStatusEffects.plan(player,statuses,NativeStatusEffects.source(actor),source);}
    @Override
    public com.reality.common.creator.effect.ReversibleChange planRotation(com.reality.core.creator.trigger.CanvasEventProgram.Rotation rotation) {
        return new com.reality.common.creator.effect.ReversibleChange() {
            private float oldYaw, oldPitch;
            public void apply() {
                oldYaw = player.getYRot();
                oldPitch = player.getXRot();
                rotate(rotation.yaw(), rotation.pitch());
            }
            public void restore() { rotate(oldYaw, oldPitch); }
            private void rotate(float yaw, float pitch) {
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), yaw, pitch,
                        java.util.EnumSet.of(net.minecraft.world.entity.RelativeMovement.X,
                            net.minecraft.world.entity.RelativeMovement.Y, net.minecraft.world.entity.RelativeMovement.Z));
            }
        };
    }

    net.minecraft.world.entity.Entity nativeEntity(){return player;}
    @Override public long gameTime(){return state().gameTime();}
    @Override public java.util.List<com.reality.core.holder.TemporaryModifier> modifiers(){return state().modifiers();}
    @Override public void modifiers(java.util.List<com.reality.core.holder.TemporaryModifier> entries){
        var old=state().modifiers();state().modifiers(entries);
        if(!old.equals(state().modifiers()))playerStateManager.syncStatuses(player,old);
    }

    public com.reality.common.creator.trigger.TriggerQuotaTarget.Account triggerQuota(com.reality.core.creator.trigger.CanvasTriggerQuota q){return com.reality.neoforge.creator.trigger.TriggerQuotaService.account(player.getServer(),q,player.getUUID());}
    private final ServerPlayer player;
    private final NeoForgePlayerStateManager playerStateManager;

    NeoForgePlayerVariableHolder(ServerPlayer player, NeoForgePlayerStateManager playerStateManager) {
        this.player = Objects.requireNonNull(player, "player must not be null");
        this.playerStateManager = Objects.requireNonNull(playerStateManager, "playerStateManager must not be null");
    }

    @Override
    public HolderType type() {
        return HolderType.PLAYER;
    }

    @Override
    public String holderId() {
        return player.getStringUUID();
    }

    @Override
    public double get(VariableId id) {
        return definition(id).map(def -> playerStateManager.getVariableValue(player, def)).orElse(0.0);
    }

    @Override
    public OptionalDouble getRaw(VariableId id) {
        return state().getRaw(id);
    }

    @Override
    public double set(VariableId id, double value) {
        return playerStateManager.setAndSyncVariable(player, requireDefinition(id), value);
    }

    @Override
    public double add(VariableId id, double delta) {
        return playerStateManager.addAndSyncVariable(player, requireDefinition(id), delta);
    }

    @Override
    public boolean has(VariableId id) {
        // Definitions never implicitly grant ownership. Old demo values follow
        // the same grant/remove semantics as values authored in the database.
        return definition(id).filter(d -> d.domain().accepts(HolderType.PLAYER))
                .map(d -> state().has(id)).orElse(false);
    }

    @Override
    public void reset(VariableId id) {
        playerStateManager.resetAndSyncVariable(player, requireDefinition(id));
    }

    @Override public void removeExplicit(VariableId id) { playerStateManager.removeAndSyncVariable(player,id); }

    @Override
    public Map<VariableId, Double> snapshot() {
        return state().getAllVariables();
    }

    private java.util.Optional<VariableDefinition> definition(VariableId id) {
        return playerStateManager.getVariableRegistry().find(id);
    }

    private VariableDefinition requireDefinition(VariableId id) {
        return definition(id).orElseThrow(() -> new IllegalArgumentException(
                "PLAYER holder variable is not registered: " + id));
    }

    @Override public Map<VariableId,String> grantSources(){return state().grantSources();}
    @Override public String grantSource(VariableId id){return state().grantSource(id);}
    @Override public void grantSource(VariableId id,String source){state().grantSource(id,source);}
    private PlayerVariableState state() {
        PlayerStateService service = playerStateManager.getPlayerStateService();
        if (service == null) {
            throw new IllegalStateException("Player variable service has not been initialized");
        }
        return service.get(player.getUUID()).orElseThrow(() -> new IllegalStateException(
                "No active player variable state for " + player.getUUID()));
    }
}
