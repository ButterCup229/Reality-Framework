package com.reality.neoforge.compat.ysm;

import com.reality.core.creator.appearance.YsmSkin;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import net.minecraft.world.entity.player.Player;

/** Exact public signatures verified against the official 2.6.5 NeoForge 1.21.1 binary.
 * No YSM code/resources are copied. All animation/model loading remains inside YSM. */
final class Ysm265Bridge implements YsmBridge {
    private final Constructor<?> constructor;
    private final Method select, ready, dispose;

    Ysm265Bridge() throws ReflectiveOperationException {
        var state = Class.forName("com.elfmcys.yesstevemodel.OoooO0OO0000O00oo0Oo00OO");
        constructor = state.getConstructor(Player.class);
        select = state.getMethod("oOo0OO0O0o000OO0O000oo0o", String.class, String.class);
        ready = state.getMethod("OOO0oooOOo00OOooo0OooOOo");
        dispose = state.getMethod("oo000ooO0O00oo0OO0ooO000");
    }

    @Override public Object create(Player player, YsmSkin skin) throws ReflectiveOperationException {
        Object state = constructor.newInstance(player);
        try { select.invoke(state, skin.model(), skin.texture()); return state; }
        catch (ReflectiveOperationException error) { dispose(state); throw error; }
    }
    @Override public boolean ready(Object state) throws ReflectiveOperationException { return (boolean) ready.invoke(state); }
    @Override public void dispose(Object state) throws ReflectiveOperationException { dispose.invoke(state); }
}
