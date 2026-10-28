package com.reality.neoforge.compat.ysm;

import com.reality.core.creator.appearance.YsmSkin;
import net.minecraft.world.entity.player.Player;
import java.util.Optional;
import java.util.function.Supplier;

/** A render-only, unspawned editor mannequin. Never touches personal attachments or view caches. */
public final class YsmPreviewScope implements AutoCloseable {
    /** Read model/texture identifiers only; never reuse the live player's mutable animation state. */
    public static YsmSkin personal(Player player)throws ReflectiveOperationException {
        var installed=net.neoforged.fml.ModList.get().getModContainerById("yes_steve_model");if(installed.isEmpty())return null;
        String version=installed.get().getModInfo().getVersion().toString();boolean legacy=version.equals("2.4.1");
        if(!legacy&&!version.equals("2.6.5-neoforge+mc1.21.1"))return null;
        var type=Class.forName("com.elfmcys.yesstevemodel."+(legacy?"OO0O0oOoOoOOo0O0O000OOoo":"OoooO0OO0000O00oo0Oo00OO"));
        var state=(Optional<?>)type.getMethod(legacy?"oOO0OOoOOOO0OoooOO0oO000":"oOoo00O0o0oO0o0oO00OO0O0",legacy?net.minecraft.client.player.AbstractClientPlayer.class:Player.class).invoke(null,player);
        if(state.isEmpty()||!(boolean)type.getMethod(legacy?"OOOo0oOooO0oOO00o0O0000O":"OOO0oooOOo00OOooo0OooOOo").invoke(state.get()))return null;
        String model=(String)type.getMethod(legacy?"ooo00O0o000OOoOO00o00ooo":"O000OOo000oOOo0OO0oo0o0O").invoke(state.get());
        String texture=(String)type.getMethod(legacy?"oOOooOo0Ooo0O00000O0OOOO":"oO0o0O0OoOOooooOo00O0o0o").invoke(state.get());
        return new YsmSkin(model,texture);
    }
    private static YsmPreviewScope active;
    private final Player mannequin;
    private final YsmBridge bridge;
    private final Object state;
    public YsmPreviewScope(Player mannequin,YsmSkin skin)throws ReflectiveOperationException {
        this.mannequin=mannequin;
        bridge=skin==null?null:YsmBridge.installed();
        state=bridge==null?null:bridge.create(mannequin,skin);
    }
    public boolean ready()throws ReflectiveOperationException {return bridge==null||bridge.ready(state);}
    public <T>T render(Supplier<T> draw){var previous=active;active=this;try{return draw.get();}finally{active=previous;}}
    static boolean contains(Player player){return active!=null&&active.mannequin==player;}
    static Optional<?> selection(){return Optional.ofNullable(active.state);}
    @Override public void close()throws ReflectiveOperationException {if(bridge!=null)bridge.dispose(state);}
}
