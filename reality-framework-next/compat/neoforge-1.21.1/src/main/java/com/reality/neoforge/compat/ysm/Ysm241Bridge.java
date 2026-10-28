package com.reality.neoforge.compat.ysm;

import com.reality.core.creator.appearance.YsmSkin;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.Player;

/** Public signatures from the user's official NeoForge 2.4.1 JAR. No assets or code copied. */
final class Ysm241Bridge implements YsmBridge {
    private final Constructor<?> constructor;
    private final Method select, ready;
    Ysm241Bridge() throws ReflectiveOperationException {
        var state=Class.forName("com.elfmcys.yesstevemodel.OO0O0oOoOoOOo0O0O000OOoo");
        constructor=state.getConstructor(AbstractClientPlayer.class);
        select=state.getMethod("oOO0OOoOOOO0OoooOO0oO000",String.class,String.class);
        ready=state.getMethod("OOOo0oOooO0oOO00o0O0000O");
    }
    @Override public Object create(Player player,YsmSkin skin) throws ReflectiveOperationException {
        Object state=constructor.newInstance(player);
        select.invoke(state,skin.model(),skin.texture());
        return state;
    }
    @Override public boolean ready(Object state) throws ReflectiveOperationException {return (boolean)ready.invoke(state);}
    @Override public void dispose(Object state) {
        // 2.4.1 owns a WeakReference animation registry, not 2.6.5's explicit dispose API.
        // Dropping our bounded cache reference releases it through the official lifecycle.
    }
}
