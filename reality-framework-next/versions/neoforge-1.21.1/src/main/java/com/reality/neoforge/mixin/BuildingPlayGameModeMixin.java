package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.core.*;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.*;
import org.spongepowered.asm.mixin.*;

/** Vanilla owns mining time and adventure/tool checks; only its block reads are
 * scoped to the observing player's building while processing the request. */
@Mixin(ServerPlayerGameMode.class)
public abstract class BuildingPlayGameModeMixin {
    @Shadow @Final protected ServerPlayer player;
    @WrapMethod(method="handleBlockBreakAction")
    private void reality$read(BlockPos pos,ServerboundPlayerActionPacket.Action action,Direction direction,int height,int sequence,Operation<Void> original){
        BuildingSceneService.reading(player,()->{original.call(pos,action,direction,height,sequence);return null;});
    }
    @WrapMethod(method="tick")
    private void reality$mine(Operation<Void> original){BuildingSceneService.reading(player,()->{original.call();return null;});}
}
