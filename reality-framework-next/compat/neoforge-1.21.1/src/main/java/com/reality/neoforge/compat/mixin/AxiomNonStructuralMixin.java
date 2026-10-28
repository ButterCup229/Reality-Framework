package com.reality.neoforge.compat.mixin;
import com.reality.neoforge.compat.AxiomBuildingCompat;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets={"com.moulberry.axiom.packets.AxiomServerboundFixArea","com.moulberry.axiom.packets.AxiomServerboundTickBlocks","com.moulberry.axiom.packets.AxiomServerboundSpawnEntity","com.moulberry.axiom.packets.AxiomServerboundDeleteEntity","com.moulberry.axiom.packets.AxiomServerboundManipulateEntity"},remap=false)
public abstract class AxiomNonStructuralMixin {
    @Inject(method="handle",at=@At("HEAD"),cancellable=true)
    private void reality$originalOnly(MinecraftServer server,ServerPlayer player,CallbackInfo ci){if(AxiomBuildingCompat.guardNonStructural(player))ci.cancel();}
}
