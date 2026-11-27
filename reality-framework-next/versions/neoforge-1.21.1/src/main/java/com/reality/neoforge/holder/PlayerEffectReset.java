package com.reality.neoforge.holder;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.player.PlayerObjectRuntime;
import com.reality.core.holder.VariableChangeJournal;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import java.util.List;

/** Administrative recovery for one online player, executed on the server thread.
 * Clear keeps permanent bases; reset restores the attributes exposed by our Buff editor.
 * Custom variable definitions/base values, inventory, equipment and rule switches stay intact. */
public final class PlayerEffectReset {
    public static void apply(ServerPlayer player,boolean reset)throws java.io.IOException {
        if(player.getServer()==null||!player.getServer().isSameThread()||!player.isAlive()||player.isRemoved())
            throw new IllegalArgumentException("目标必须是存活的在线玩家");
        var clear=reset?null:TimedNativeAttributes.planClear(player);
        var mod=RealityMod.getInstance();var holder=mod.getHolderBridge().ofPlayer(player);
        // Defer variable-change rules until this player's entire clear/reset has finished.
        try(var batch=VariableChangeJournal.batch()){
            player.removeAllEffects();
            if(reset)TimedNativeAttributes.resetPlayer(player);else clear.apply();
            holder.modifiers(List.of());
            PlayerObjectRuntime.update(player);
            if(reset){
                player.setHealth(player.getMaxHealth());
                var food=new CompoundTag();food.putInt("foodLevel",20);food.putInt("foodTickTimer",0);
                food.putFloat("foodSaturationLevel",5);food.putFloat("foodExhaustionLevel",0);
                player.getFoodData().readAdditionalSaveData(food);
            }else if(player.getHealth()>player.getMaxHealth())player.setHealth(player.getMaxHealth());
            batch.commit();
        }
        mod.getPlayerStateManager().getPlayerStateService().save(player.getUUID());
        // Native removal hooks may veto a particular mod effect. Report this, never claim a full clear.
        if(!player.getActiveEffects().isEmpty())throw new IllegalStateException("部分状态被 Mod 或仍在运行的规则重新保留；其余修改已完成");
    }
    private PlayerEffectReset(){}
}
