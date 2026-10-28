package com.reality.neoforge.compat.mixin;
import com.reality.neoforge.compat.AxiomBuildingCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.Map;

@Pseudo
@Mixin(targets="com.moulberry.axiom.packets.AxiomServerboundSetBlock",remap=false)
public abstract class AxiomSetBlockMixin {
    @Shadow @Final private Map<BlockPos,BlockState> blocks;
    @Shadow @Final private int sequenceId;
    @Inject(method="handle",at=@At("HEAD"),cancellable=true)
    private void reality$card(MinecraftServer server,ServerPlayer player,CallbackInfo ci){
        if(AxiomBuildingCompat.blocks(player,blocks)){if(sequenceId>=0)player.connection.ackBlockChangesUpTo(sequenceId);ci.cancel();}
    }
}
