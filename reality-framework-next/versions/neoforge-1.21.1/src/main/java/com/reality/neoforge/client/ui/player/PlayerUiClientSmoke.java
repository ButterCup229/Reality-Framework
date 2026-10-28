package com.reality.neoforge.client.ui.player;

import com.reality.core.variable.DefaultVariables;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientCreatorPermissionState;
import com.reality.neoforge.client.state.ClientObserverStateCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.UUID;

/** Opt-in GPU regression in a separate run directory; no world/network, excluded from the release. */
@EventBusSubscriber(modid = "reality", value = Dist.CLIENT)
public final class PlayerUiClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("reality.playerUiSmoke");
    private static final String[] CASES = {"player-blur10-scale2", "creator-blur10-scale2", "creator-blur0-scale2", "player-blur10-scale3", "creator-blur10-scale3"};
    private static int phase = -1, frames, backgrounds;
    private static boolean captured;

    private PlayerUiClientSmoke() {}

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        var client = Minecraft.getInstance();
        if (phase < 0) {
            if (client.getOverlay() != null || !(client.screen instanceof TitleScreen
                    || client.screen != null && client.screen.getClass().getSimpleName().contains("Accessibility"))) return;
            phase = 0;
        } else if (!captured) return;
        else if (++phase == CASES.length) {
            RealityMod.LOGGER.info("PLAYER_UI_RENDER_SMOKE_PASS cases={} single background pass; row RGB exact; O media slider fits and persists; no world loaded", CASES.length);
            client.stop();
            return;
        }
        if (phase >= CASES.length) return;
        captured = false;
        frames = 0;
        client.options.guiScale().set(phase >= 3 ? 3 : 2);
        client.options.menuBackgroundBlurriness().set(phase == 2 ? 0 : 10);
        client.resizeDisplay();
        ClientCreatorPermissionState.getInstance().setCreator(phase == 1 || phase == 2 || phase == 4);
        var player = UUID.fromString("c427a5da-995b-4c83-b5e2-84950714d724");
        ClientObserverStateCache.getInstance().applySnapshot(player, player,
                Map.of(DefaultVariables.SAN_ID, 65d, DefaultVariables.FEAR_ID, 3.5d, DefaultVariables.CORRUPTION_ID, 12d));
        // Production deliberately starts with no default definitions; this isolated render
        // fixture must supply its own catalog rather than assuming removed demo data exists.
        com.reality.neoforge.client.state.ClientVariableDefinitionCache.getInstance().setDefinitions(DefaultVariables.asList());
        client.setScreen(new RealityPlayerScreen());
        verifyMediaSlider(client);
    }

    private static void verifyMediaSlider(Minecraft client) {
        var screen=client.screen;
        var slider=screen.children().stream().filter(widget->widget instanceof net.minecraft.client.gui.components.AbstractSliderButton)
                .map(widget->(net.minecraft.client.gui.components.AbstractSliderButton)widget).findFirst().orElseThrow();
        var layout=PlayerPanelLayout.forHeight(screen.height,ClientCreatorPermissionState.getInstance().isCreator());
        if(slider.getY()!=layout.mediaY()||slider.getX()+slider.getWidth()>screen.width-10||slider.getWidth()<80||slider.getY()+slider.getHeight()>layout.listY())
            throw new AssertionError("Media slider must fit below the tabs and above the player rows");
        if(phase==0){
            slider.onClick(slider.getX()+4+(slider.getWidth()-8)*.25,slider.getY()+10);
            slider.onRelease(slider.getX(),slider.getY());
            try{
                var restored=new com.reality.neoforge.client.media.ClientMediaSettings();
                restored.load(client.gameDirectory.toPath().resolve("config/reality-media.json"));
                if(Math.abs(restored.volume()-.25)>.00001)throw new AssertionError("O slider did not save volume");
            }catch(IOException error){throw new AssertionError(error);}
            for(String name:new String[]{"计时储量","我的数值"}){
                screen.children().stream().filter(widget->widget instanceof net.minecraft.client.gui.components.Button button&&button.getMessage().getString().equals(name))
                        .map(widget->(net.minecraft.client.gui.components.Button)widget).findFirst().orElseThrow().onPress();
                if(!screen.children().contains(slider))throw new AssertionError("Refreshing player rows replaced the live slider");
            }
        }
        if(!slider.getMessage().getString().contains("25%"))throw new AssertionError("Reopening player O lost media volume");
    }

    @SubscribeEvent public static void beforeRender(ScreenEvent.Render.Pre event) {
        if (active(event.getScreen())) backgrounds = 0;
    }

    @SubscribeEvent public static void afterBackground(ScreenEvent.BackgroundRendered event) {
        if (active(event.getScreen())) backgrounds++;
    }

    @SubscribeEvent public static void afterRender(ScreenEvent.Render.Post event) throws IOException {
        if (!active(event.getScreen()) || captured) return;
        if (backgrounds != 1) throw new AssertionError("Player UI background rendered " + backgrounds + " times");
        if (++frames < 12) return;
        var client = Minecraft.getInstance();
        if (client.level != null) throw new AssertionError("UI smoke must never load a world");
        event.getGuiGraphics().flush();
        try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) {
            int width = client.getWindow().getGuiScaledWidth();
            int left = (width - Math.min(640, width - 20)) / 2;
            double scale = client.getWindow().getGuiScale();
            var layout=PlayerPanelLayout.forHeight(event.getScreen().height,ClientCreatorPermissionState.getInstance().isCreator());
            int pixel = image.getPixelRGBA((int) ((left + 20) * scale), (int) ((layout.listY()+6) * scale));
            int rgb = (pixel & 255) << 16 | (pixel >>> 8 & 255) << 8 | (pixel >>> 16 & 255);
            var directory = client.gameDirectory.toPath().resolve("screenshots");
            Files.createDirectories(directory);
            image.writeToFile(directory.resolve(CASES[phase] + ".png"));
            if (rgb != 0x1D2734) throw new AssertionError("Row color expected #1D2734, got #" + Integer.toHexString(rgb));
            RealityMod.LOGGER.info("PLAYER_UI_RENDER_CASE_PASS case={} frames={} backgrounds={} rowRGB={}",
                    CASES[phase], frames, backgrounds, Integer.toHexString(rgb));
        }
        captured = true;
    }

    private static boolean active(net.minecraft.client.gui.screens.Screen screen) {
        return ENABLED && phase >= 0 && phase < CASES.length && screen instanceof RealityPlayerScreen;
    }
}
