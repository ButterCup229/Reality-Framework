package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.creator.player.PlayerInventoryBanks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
public abstract class PlayerInventoryDeathMixin {
    @WrapOperation(method="dropEquipment",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/GameRules;getBoolean(Lnet/minecraft/world/level/GameRules$Key;)Z"))
    private boolean reality$bankDrops(GameRules rules,GameRules.Key<GameRules.BooleanValue> key,Operation<Boolean> original){
        if((Object)this instanceof ServerPlayer player&&PlayerInventoryBanks.death(player))return true;
        return original.call(rules,key);
    }
}
