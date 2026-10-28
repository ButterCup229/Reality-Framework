package com.reality.neoforge.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.client.peek.PeekPlayerScope;
import com.reality.neoforge.compat.ysm.YsmPlayerVisuals;
import java.util.Optional;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** 2.4.1 renderers only. Its model menu, attachments and network synchronizers remain untouched. */
@Pseudo
@Mixin(targets={
    "com.elfmcys.yesstevemodel.o0o00OoOo0OOooOOoOOOOoOO",
    "com.elfmcys.yesstevemodel.oOOOooOooooO0OO00O0oooO0",
    "com.elfmcys.yesstevemodel.oO0oOoooo000ooOo0OoOOOO0",
    "com.elfmcys.yesstevemodel.O0OoooO0ooOOO0oo0oO0OOoO"
},remap=false)
public abstract class Ysm241PlayerRenderMixin {
    @WrapOperation(method="*",at=@At(value="INVOKE",target="Lcom/elfmcys/yesstevemodel/OO0O0oOoOoOOo0O0O000OOoo;oOO0OOoOOOO0OoooOO0oO000(Lnet/minecraft/client/player/AbstractClientPlayer;)Ljava/util/Optional;"),remap=false)
    private static Optional<?> reality$observerSkin(AbstractClientPlayer player,Operation<Optional<?>> original){
        return YsmPlayerVisuals.render(player,()->original.call((AbstractClientPlayer)PeekPlayerScope.original(player)));
    }
}
