package com.reality.neoforge.creator.player;

import com.mojang.authlib.GameProfile;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.render.player.ClientPlayerViewRenderer;
import com.reality.neoforge.client.state.ClientPlayerViewCache;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Opt-in, disposable CanvasQA-only network/render probe; excluded from every release JAR. */
@EventBusSubscriber(modid = "reality", value = Dist.CLIENT)
public final class ExternalPlayerViewSmoke {
    private static final UUID TARGET = UUID.fromString("42cb0517-cb38-4220-b0a1-6acb71aaffca");
    private static final int RED = 0xff2020, BLUE = 0x2020ff;
    private static final String[] SCENES = {"red20", "blue50", "wall-sight-required", "wall-through-enabled",
            "behind-view-fallback", "foreign-dimension-ignored", "payload-removed", "restore-before-leave",
            "entity-removed", "restore-before-logout", "skin-wide", "skin-slim", "skin-source-offline", "skin-removed",
            "fixed-name-mixed-case", "fixed-name-two-targets", "fixed-name-reset",
            "source-profile-baseline", "source-profile-refreshed", "source-profile-reset"};
    private static FakePlayer source;
    private static UUID wideSource,slimSource;
    private static volatile int targetId = -1;
    private static volatile Throwable failure;
    private static int phase = -1, ticks, logoutTicks;
    private static boolean complete, pendingScreenshot;
    private static Entity previousTarget;
    private static Method selectionMethod;
    private static Field cacheField;
    private static net.minecraft.client.multiplayer.PlayerInfo previousDonor;
    private static boolean donorSkinInstalled;
    private ExternalPlayerViewSmoke() {}

    private static boolean enabled() { return Boolean.getBoolean("reality.externalPlayerViewSmoke"); }

    public static void tick(Minecraft mc) {
        if (!enabled()) return;
        check(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                .equals("run-external-canvas-smoke"), "unsafe player-view QA directory");
        if (failure != null) throw new AssertionError("Player view QA failed", failure);
        if (phase == -1) {
            wideSource=skinId(net.minecraft.client.resources.PlayerSkin.Model.WIDE);
            slimSource=skinId(net.minecraft.client.resources.PlayerSkin.Model.SLIM);
            phase = 0;
            server(observer -> {
                source = new FakePlayer(observer.serverLevel(), new GameProfile(TARGET, "ViewTargetQA"));
                source.setPos(500, 64, 497);
                source.setYRot(180); source.setYHeadRot(180);
                targetId = source.getId();
                observer.teleportTo(500, 64, 490);
                spawn(observer);
                send(observer, display(RED, 20, false));
            });
        }
        if (complete) { complete = false; advance(mc); }
        if (phase >= SCENES.length) return;
        ticks++;
        check(ticks <= 600, "player-view scene timed out: " + phase + "/" + SCENES[phase]);
        mc.player.setYRot(phase >= 4 && phase <= 6 ? 180 : 0);
        mc.player.setXRot(8);
        if (mc.screen != null && mc.getOverlay() == null) mc.setScreen(null);
    }

    private static void advance(Minecraft mc) {
        ticks = 0; phase++;
        switch (phase) {
            case 1 -> server(observer -> send(observer, display(BLUE, 50, false)));
            case 2 -> server(observer -> {
                for (int x = 498; x <= 502; x++) for (int y = 64; y <= 68; y++)
                    observer.serverLevel().setBlock(new BlockPos(x, y, 494), Blocks.WHITE_CONCRETE.defaultBlockState(), 3);
                // This packet intentionally bypasses the server visibility filter, testing the client clamp too.
                send(observer, display(RED, 20, true));
            });
            case 3 -> server(observer -> send(observer, display(RED, 20, false)));
            case 4 -> server(observer -> send(observer, List.of(
                    new Entry("glow", "glow", "", 0, true, RED, 20, "view", 32, false),
                    new Entry("glow", "glow", "", 0, true, BLUE, 10, "loaded", 32, false),
                    new Entry("value:smoke:san", "value", "SAN", 50, true, BLUE, 10, "loaded", 32, false))));
            case 5 -> server(observer -> PacketDistributor.sendToPlayer(observer,
                    new ClientboundPlayerViewPayload(Level.NETHER.location(), TARGET, true, List.of())));
            case 6 -> server(observer -> PacketDistributor.sendToPlayer(observer,
                    new ClientboundPlayerViewPayload(observer.level().dimension().location(), TARGET, true, List.of())));
            case 7 -> server(observer -> send(observer, display(RED, 20, false)));
            case 8 -> server(observer -> observer.connection.send(new ClientboundRemoveEntitiesPacket(targetId)));
            case 9 -> server(observer -> { spawn(observer); send(observer, display(RED, 20, false)); });
            case 10 -> server(observer -> {
                for(int x=498;x<=502;x++)for(int y=64;y<=68;y++)observer.serverLevel().setBlock(new BlockPos(x,y,494),Blocks.AIR.defaultBlockState(),3);
                donor(observer,wideSource,"SkinWideQA");skin(observer,wideSource);
            });
            case 11 -> server(observer -> { donor(observer,slimSource,"SkinSlimQA");skin(observer,slimSource); });
            case 12 -> server(observer -> observer.connection.send(new net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket(List.of(slimSource))));
            case 13 -> server(observer -> send(observer,display(RED,20,false)));
            case 14 -> server(observer -> fixed(observer,TARGET,"sKiNwIdEqA"));
            case 15 -> server(observer -> {
                donor(observer,slimSource,"SkinSlimQA");
                fixed(observer,TARGET,"skinwideqa");
                fixed(observer,observer.getUUID(),"SKINSLIMQA");
            });
            case 16 -> server(observer -> {
                send(observer,display(RED,20,false));
                PacketDistributor.sendToPlayer(observer,new ClientboundPlayerViewPayload(
                        observer.level().dimension().location(),observer.getUUID(),true,List.of()));
            });
            case 17 -> server(observer -> skin(observer,wideSource));
            case 18 -> {
                previousDonor=mc.getConnection().getPlayerInfo(wideSource);
                check(previousDonor!=null,"source exists before native player-list replacement");
                server(observer -> {
                    observer.connection.send(new net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket(List.of(wideSource)));
                    donor(observer,wideSource,"SkinWideQA");
                    // No new projection packet: the selected source identity has not changed.
                });
            }
            case 19 -> server(observer -> send(observer,display(RED,20,false)));
            case 20 -> {
                // Match PauseScreen: close the play connection before waiting for the integrated
                // server to finish saving. Minecraft.disconnect alone only waits for shutdown.
                mc.level.disconnect();
                mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(
                        net.minecraft.network.chat.Component.translatable("menu.savingLevel")));
                mc.setScreen(new TitleScreen());
            }
            default -> throw new AssertionError("Unexpected player-view QA phase");
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void frame(RenderLevelStageEvent event) {
        if (!enabled() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || phase < 0 || phase >= SCENES.length || ticks < 20 || pendingScreenshot || complete || failure != null) return;
        var mc = Minecraft.getInstance();
        try {
            var target = mc.level.getEntity(targetId);
            if (phase == 8) {
                if (target != null) return;
                check(previousTarget != null && previousTarget.isRemoved(), "native remove packet marks old player removed");
                check(!rawCache().containsKey(TARGET), "entity tracking end purges resolved facts, not merely hides them");
            } else {
                if (!(target instanceof Player)) return;
                previousTarget = target;
                var entries = ClientPlayerViewCache.get(target);
                if(phase>=10){
                    var player=(net.minecraft.client.player.AbstractClientPlayer)target;
                    var own=mc.getConnection().getPlayerInfo(TARGET).getSkin();
                    boolean restored=phase==13||phase==16||phase==19;
                    var expected=restored?own:net.minecraft.client.resources.DefaultPlayerSkin.get(phase==18?slimSource:phase==10||phase>=14?wideSource:slimSource);
                    if(phase==18){
                        var currentDonor=mc.getConnection().getPlayerInfo(wideSource);
                        if(currentDonor==null||currentDonor==previousDonor)return;
                        if(!donorSkinInstalled){
                            // Deterministic vanilla texture, without an external account/network dependency.
                            // Only the QA source's skin supplier is replaced; production lookup/rendering is real.
                            var lookup=currentDonor.getClass().getDeclaredField("skinLookup");lookup.setAccessible(true);
                            lookup.set(currentDonor,(java.util.function.Supplier<net.minecraft.client.resources.PlayerSkin>)()->net.minecraft.client.resources.DefaultPlayerSkin.get(slimSource));
                            donorSkinInstalled=true;
                        }
                        check(currentDonor.getSkin().model()==net.minecraft.client.resources.PlayerSkin.Model.SLIM,"replacement native PlayerInfo exposes changed donor skin");
                    }
                    if(restored&&entries.stream().anyMatch(e->e.kind().equals("skin")))return;
                    if((phase<13||phase==17||phase==18)&&entries.stream().noneMatch(e->e.kind().equals("skin")&&(phase==10||phase>=17?wideSource:slimSource).equals(e.skinSource())))return;
                    if(phase==14||phase==15){
                        if(entries.stream().noneMatch(e->e.kind().equals("skin")&&e.skinPlayer().equalsIgnoreCase("SkinWideQA")))return;
                        check(mc.getConnection().getPlayerInfo(wideSource)!=null,"mixed-case donor is online; no remote account lookup is needed");
                    }
                    if(phase>=14){
                        var localEntries=ClientPlayerViewCache.get(mc.player);
                        if(phase==15&&localEntries.stream().noneMatch(e->e.skinPlayer().equals("SKINSLIMQA")))return;
                        if(phase!=15&&localEntries.stream().anyMatch(e->e.kind().equals("skin")))return;
                        var localOwn=mc.getConnection().getPlayerInfo(mc.player.getUUID()).getSkin();
                        var localExpected=phase==15?net.minecraft.client.resources.DefaultPlayerSkin.get(slimSource):localOwn;
                        check(mc.player.getSkin().texture().equals(localExpected.texture())&&mc.player.getSkin().model()==localExpected.model(),
                                "self and remote target keep independent skins and both restore to their own baseline");
                    }
                    var actual=player.getSkin();
                    check(actual.texture().equals(expected.texture())&&actual.model()==expected.model(),"native player skin and arm model follow selected original source");
                    check(java.util.Objects.equals(actual.capeTexture(),own.capeTexture())&&java.util.Objects.equals(actual.elytraTexture(),own.elytraTexture()),"target keeps own cape and elytra");
                    check(player.getGameProfile().getId().equals(TARGET),"skin projection never changes real profile identity");
                    if(phase==12)check(mc.getConnection().getPlayerInfo(slimSource)==null,"source really left native player list before retained-skin check");
                    if(phase<13)check(player.getSkin()==actual,"unchanged skin result reused without per-frame allocation");
                    pendingScreenshot=true;return;
                }
                if (phase == 6) {
                    if (!entries.isEmpty()) return;
                    check(select(target).isEmpty() && !mc.shouldEntityAppearGlowing(target), "remove payload clears rendered view");
                } else {
                    int color = phase == 1 || phase == 4 || phase == 5 ? BLUE : RED;
                    double value = color == BLUE ? 50 : 20;
                    if (entries.stream().noneMatch(e -> e.kind().equals("value") && e.value() == value
                            && e.requireSight() == (phase == 2))) return;
                    var selected = select(target);
                    if (phase == 2) {
                        if (!mc.level.getBlockState(new BlockPos(500, 66, 494)).is(Blocks.WHITE_CONCRETE)) return;
                        check(selected.isEmpty() && !mc.shouldEntityAppearGlowing(target), "wall suppresses requireSight rows and outline");
                    } else {
                        check(selected.containsKey("glow") && selected.get("glow").color() == color,
                                "actual camera selection chooses expected color, phase=" + phase);
                        check(mc.shouldEntityAppearGlowing(target) && target.getTeamColor() == color,
                                "native outline hooks receive projected color");
                        check(selected.get("value:smoke:san").value() == value, "resolved number reaches renderer");
                    }
                    check(!target.isCurrentlyGlowing() && target.getTeam() == null,
                            "projected outline never changes real glowing flag or scoreboard team");
                }
            }
            pendingScreenshot = true;
        } catch (Throwable error) { failure = error; }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void screenshot(RenderGuiEvent.Post event) {
        if (!enabled() || !pendingScreenshot || failure != null) return;
        var mc = Minecraft.getInstance();
        try {
            event.getGuiGraphics().flush();
            var folder = mc.gameDirectory.toPath().resolve("screenshots");
            java.nio.file.Files.createDirectories(folder);
            var path = folder.resolve("player-view-" + phase + "-" + SCENES[phase] + ".png");
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                image.writeToFile(path);
                if (phase == 0 || phase == 1) {
                    int colored = 0;
                    for (int y = image.getHeight() / 5; y < image.getHeight() * 4 / 5; y++)
                        for (int x = image.getWidth() / 3; x < image.getWidth() * 2 / 3; x++) {
                            int pixel = image.getPixelRGBA(x, y);
                            int red = pixel & 255, green = pixel >>> 8 & 255, blue = pixel >>> 16 & 255;
                            if (phase == 0 ? red > 150 && green < 100 && blue < 100
                                    : blue > 150 && red < 100 && green < 100) colored++;
                        }
                    check(colored > 5, "expected outline/nameplate RGB absent from actual framebuffer: " + colored);
                    RealityMod.LOGGER.info("EXTERNAL_PLAYER_VIEW_PIXELS phase={} pixels={}", phase, colored);
                }
            }
            RealityMod.LOGGER.info("EXTERNAL_PLAYER_VIEW_SCENE_PASS {} {}", SCENES[phase], path);
            pendingScreenshot = false; complete = true;
        } catch (Throwable error) { failure = error; }
    }

    @SubscribeEvent public static void afterLogout(ClientTickEvent.Post event) {
        if (!enabled() || phase != SCENES.length) return;
        var mc = Minecraft.getInstance();
        if (failure != null) throw new AssertionError("Player view QA failed", failure);
        if (mc.level != null || mc.getConnection() != null || mc.getSingleplayerServer() != null) return;
        if (++logoutTicks < 3) return;
        check(rawCache().isEmpty(), "actual disconnect clears player projection cache");
        check(ClientPlayerViewRenderer.glowOverride(previousTarget) == null, "logout disables stale renderer context");
        phase = SCENES.length+1;
        RealityMod.LOGGER.info("EXTERNAL_PLAYER_VIEW_CLIENT_PASS native player spawn packets, custom payload decode, red20/blue50 framebuffer, configurable wall sight, camera view fallback, foreign dimension rejection, remove payload, native target removal, wide/slim original skins, offline source retention, mixed-case fixed player names, self/target isolation, replacement donor profile, restore both skins and actual logout");
        mc.stop();
    }

    private static List<Entry> display(int color, double value, boolean sight) {
        return List.of(new Entry("glow", "glow", "", 0, true, color, 10, "loaded", 32, sight),
                new Entry("value:smoke:san", "value", "SAN", value, true, color, 10, "loaded", 32, sight));
    }
    private static void spawn(ServerPlayer observer) {
        observer.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(source)));
        observer.connection.send(new ClientboundAddEntityPacket(source, 0, source.blockPosition()));
    }
    private static void send(ServerPlayer observer, List<Entry> entries) {
        PacketDistributor.sendToPlayer(observer, new ClientboundPlayerViewPayload(
                observer.level().dimension().location(), TARGET, false, entries));
    }
    private static UUID skinId(net.minecraft.client.resources.PlayerSkin.Model model){
        for(int i=0;i<1000;i++){var id=UUID.nameUUIDFromBytes(("reality:skin-qa-"+i).getBytes(java.nio.charset.StandardCharsets.UTF_8));if(!id.equals(TARGET)&&net.minecraft.client.resources.DefaultPlayerSkin.get(id).model()==model)return id;}
        throw new AssertionError("No default skin matching requested arm model");
    }
    private static void donor(ServerPlayer observer,UUID id,String name){observer.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(new FakePlayer(observer.serverLevel(),new GameProfile(id,name)))));}
    private static void skin(ServerPlayer observer,UUID id){send(observer,List.of(new Entry("skin","skin","",0,true,0xffffff,1,"loaded",0,false,id)));}
    private static void fixed(ServerPlayer observer,UUID target,String name){
        PacketDistributor.sendToPlayer(observer,new ClientboundPlayerViewPayload(observer.level().dimension().location(),target,false,
                List.of(new Entry("skin","skin","",0,true,0xffffff,1,"loaded",0,false,null,null,null,null,name))));
    }
    private static void server(Consumer<ServerPlayer> task) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        server.execute(() -> {
            try { task.accept(server.getPlayerList().getPlayerByName("CanvasQA")); }
            catch (Throwable error) { failure = error; }
        });
    }
    @SuppressWarnings("unchecked") private static Map<String, Entry> select(Entity target) {
        try {
            if (selectionMethod == null) { selectionMethod = ClientPlayerViewRenderer.class.getDeclaredMethod("selection", Entity.class); selectionMethod.setAccessible(true); }
            return (Map<String, Entry>) selectionMethod.invoke(null, target);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static Map<?, ?> rawCache() {
        try {
            if (cacheField == null) { cacheField = ClientPlayerViewCache.class.getDeclaredField("VIEWS"); cacheField.setAccessible(true); }
            return (Map<?, ?>) cacheField.get(null);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
