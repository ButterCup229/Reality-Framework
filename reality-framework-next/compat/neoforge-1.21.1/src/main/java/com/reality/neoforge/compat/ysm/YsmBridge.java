package com.reality.neoforge.compat.ysm;

import com.reality.core.creator.appearance.YsmSkin;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;

/** Only exact, independently inspected official releases can construct observer-local state. */
interface YsmBridge {
    Object create(Player player, YsmSkin skin) throws ReflectiveOperationException;
    boolean ready(Object state) throws ReflectiveOperationException;
    void dispose(Object state) throws ReflectiveOperationException;

    static YsmBridge installed() throws ReflectiveOperationException {
        String version=ModList.get().getModContainerById("yes_steve_model").orElseThrow().getModInfo().getVersion().toString();
        return switch(version) {
            case "2.4.1" -> new Ysm241Bridge();
            case "2.6.5-neoforge+mc1.21.1" -> new Ysm265Bridge();
            default -> throw new IllegalStateException("Unverified YSM version: "+version);
        };
    }
}
