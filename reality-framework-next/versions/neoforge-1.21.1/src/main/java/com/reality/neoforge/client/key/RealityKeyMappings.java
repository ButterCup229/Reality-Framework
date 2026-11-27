package com.reality.neoforge.client.key;

import com.mojang.blaze3d.platform.InputConstants;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Keybindings for Reality Framework client actions.
 */
public class RealityKeyMappings {

    public static final String KEY_CATEGORY = "key.categories.reality";
    public static final KeyMapping BIND_HELD_KEY = new KeyMapping("key.reality.bind_held",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_F8,KEY_CATEGORY);
    public static final KeyMapping OPEN_EDITOR_KEY = new KeyMapping(
            "key.reality.open_editor",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_O,
            KEY_CATEGORY
    );

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(OPEN_EDITOR_KEY);
        event.register(BIND_HELD_KEY);
        RealityMod.LOGGER.info("[RealityFramework] Registered Reality Framework key mappings");
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        while(BIND_HELD_KEY.consumeClick()){
            var mc=Minecraft.getInstance();if(mc.screen==null&&mc.player!=null)com.reality.neoforge.client.editor.ExternalEditorClient.openNative("held");
        }
        while (OPEN_EDITOR_KEY.consumeClick()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen == null) {
                mc.setScreen(new com.reality.neoforge.client.ui.player.RealityPlayerScreen());
            }
        }
    }
}
