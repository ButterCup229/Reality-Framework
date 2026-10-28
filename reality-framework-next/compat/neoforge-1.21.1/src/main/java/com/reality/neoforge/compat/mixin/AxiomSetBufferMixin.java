package com.reality.neoforge.compat.mixin;
import com.reality.neoforge.compat.AxiomBuildingCompat;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="com.moulberry.axiom.packets.AxiomServerboundSetBuffer",remap=false)
public abstract class AxiomSetBufferMixin {
    @Inject(method="applyBlockBufferServer",at=@At("HEAD"),cancellable=true)
    private static void reality$card(@Coerce Object buffer,ServerLevel level,@Coerce Object region,ServerPlayer player,CallbackInfo ci){
        if(AxiomBuildingCompat.buffer(player,level,buffer,region))ci.cancel();
    }
    @Inject(method="handle",at=@At(value="INVOKE",target="Lcom/moulberry/axiom/packets/AxiomServerboundSetBuffer;applyBiomeBufferServer(Lcom/moulberry/axiom/world_modification/BiomeBuffer;Lnet/minecraft/server/level/ServerLevel;)V"),cancellable=true)
    private void reality$noBiome(MinecraftServer server,ServerPlayer player,CallbackInfo ci){if(AxiomBuildingCompat.guardNonStructural(player))ci.cancel();}
}
