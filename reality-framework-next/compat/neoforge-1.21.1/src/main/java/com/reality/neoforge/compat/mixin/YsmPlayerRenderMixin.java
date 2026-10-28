package com.reality.neoforge.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.compat.ysm.YsmPlayerVisuals;
import java.util.Optional;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** YSM 2.6.5 only: redirect render-time reads, never attachments, sync handlers or player choices. */
@Pseudo
@Mixin(targets = {
        "com.elfmcys.yesstevemodel.O0ooo0O0oOo0oooo0O00O00o", // third-person event
        "com.elfmcys.yesstevemodel.Oo00o00OOooooO0OooooOooO", // player renderer
        "com.elfmcys.yesstevemodel.ooOOO000OO0Ooo0OoOooOOO0", // first-person hand
        "com.elfmcys.yesstevemodel.O0O0O0oo0OOo0OOoo0O0OoO0"  // first-person arm
}, remap = false)
public abstract class YsmPlayerRenderMixin {
    @WrapOperation(method = "*", at = @At(value = "INVOKE", target =
            "Lcom/elfmcys/yesstevemodel/OoooO0OO0000O00oo0Oo00OO;oOoo00O0o0oO0o0oO00OO0O0(Lnet/minecraft/world/entity/player/Player;)Ljava/util/Optional;"), remap = false)
    private static Optional<?> reality$observerSkin(Player player, Operation<Optional<?>> original) {
        return YsmPlayerVisuals.render(player, () -> original.call(com.reality.neoforge.client.peek.PeekPlayerScope.original(player)));
    }
}
