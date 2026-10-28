package com.reality.neoforge.creator.media;

import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.media.MediaDraftStore;
import com.reality.common.creator.media.MediaPackage;
import com.reality.common.creator.media.MediaPlaybackQueue;
import com.reality.common.creator.media.ScreenEffectLayer;
import com.reality.core.creator.effect.CanvasStatusDisplay;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.creator.player.PlayerStatusDisplayGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.media.ClientMediaPlayback;
import com.reality.neoforge.network.creator.MediaPlaybackPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Opt-in isolated client integration; excluded by the release layout. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class MediaClientSmoke {
    private static boolean opened,setup,done,captured;private static int tick,phase,volumeStep;private static SoundInstance volumeSound;
    private static volatile boolean ready;private static volatile Throwable failure;
    private static String ruleId,screenRuleId;private static JsonObject draft;private static boolean imageCaptured,screenCaptured;private static Object screenTexture;private static CompletableFuture<?> operation;
    private static String gameRuleId;private static JsonObject gameDraft;private static boolean gameCaptured;private static Object gameBgmPlaying;private static SoundInstance gameBgmSound;
    private static List<Object> gamePair=List.of();private static double pausedPosition;private static long resumedOffset;private static Path evidence;
    private static final JsonObject gameReport=new JsonObject();
    private static String statusRuleId;private static boolean statusCaptured,statusFirstPageCaptured;
    private static boolean statusHudCaptured,statusInventoryCaptured;
    private static final VariableId SCORE=VariableId.parse("mediaqa:score");
    private static final long began=System.nanoTime();
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static Object field(Object obj,String name)throws Exception{var f=(obj instanceof Class<?> c?c:obj.getClass()).getDeclaredField(name);f.setAccessible(true);return f.get(obj instanceof Class<?>?null:obj);}
    @SuppressWarnings("unchecked") private static Map<UUID,Object> playing()throws Exception{return (Map<UUID,Object>)field(ClientMediaPlayback.class,"playing");}
    @SuppressWarnings("unchecked") private static Map<Object,Object> screens()throws Exception{return (Map<Object,Object>)field(Class.forName("com.reality.neoforge.client.media.ClientScreenEffects"),"layers");}
    private static ScreenEffectLayer screenState()throws Exception{return (ScreenEffectLayer)field(screens().values().iterator().next(),"state");}
    private static MediaPlaybackQueue queue()throws Exception{return (MediaPlaybackQueue)field(ClientMediaPlayback.class,"queue");}
    private static List<Object> channel(String channel)throws Exception{var result=new ArrayList<Object>();for(var p:playing().values())if(((MediaPlaybackQueue.Entry)field(p,"entry")).action().channel().equals(channel))result.add(p);return result;}
    private static Path evidence()throws Exception{if(evidence==null){var root=Minecraft.getInstance().gameDirectory.toPath().toRealPath().getParent().getParent().getParent();String run=java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now());evidence=root.resolve("evidence/gameplay-expansion-20261023/client-media/run-"+run);Files.createDirectories(evidence);RealityMod.LOGGER.info("MEDIA_CLIENT_EVIDENCE {}",evidence);}return evidence;}
    private static ServerPlayer player(Minecraft mc){return mc.getSingleplayerServer().getPlayerList().getPlayerByName("MediaQA");}
    private static boolean statusSubscribed()throws Exception{return (boolean)field(field(com.reality.neoforge.client.state.ClientStatusDisplays.class,"interest"),"subscribed");}
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        if(!Boolean.getBoolean("reality.mediaSmoke")||done)return;var mc=Minecraft.getInstance();
        try{
            check(mc.gameDirectory.toPath().toRealPath().getFileName().toString().equals("run-media-smoke"),"unsafe test directory");
            check(System.nanoTime()-began<180_000_000_000L,"test timeout");mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(4);mc.options.framerateLimit().set(60);
            if(!opened&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){opened=true;com.reality.neoforge.client.media.ClientMediaSettings.getInstance().setVolume(0);mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.RECORDS).set(0d);mc.getSoundManager().updateSourceVolume(net.minecraft.sounds.SoundSource.RECORDS,0);mc.createWorldOpenFlows().openWorld("MediaQA",()->{throw new AssertionError("isolated fixture missing");});}
            if(failure!=null)throw new AssertionError("server operation failed",failure);
            if(phase==21&&mc.level==null){
                check(playing().isEmpty()&&queue().active().isEmpty()&&queue().queued()==0&&screens().isEmpty(),"real world disconnect cleans all media");
                var decoder=(java.util.concurrent.ThreadPoolExecutor)field(ClientMediaPlayback.class,"decoder");check(decoder.getQueue().isEmpty(),"disconnect leaves no queued media decoding");
                gameReport.addProperty("disconnectClean",true);gameReport.addProperty("result","PASS");Files.writeString(evidence().resolve("summary.json"),new GsonBuilder().setPrettyPrinting().create().toJson(gameReport),java.nio.charset.StandardCharsets.UTF_8);done=true;
                RealityMod.LOGGER.info("MEDIA_CLIENT_PASS video+PCM, own volume, image pixels, transport, real use, identity lock, queue, quota, screen condition/intensity/texture reuse/disable");
                RealityMod.LOGGER.info("GAME_MEDIA_CLIENT_PASS grouped audio+image HUD, server retrigger replaces group without restarting BGM, scoped pause/resume PCM offset, fade stop, source disable, real disconnect and decode queue cleanup; evidence={}",evidence());mc.stop();return;
            }
            if(mc.player==null||mc.level==null)return;
            if(!setup){if(mc.screen!=null)return;setup=true;operation=mc.getSingleplayerServer().submit(()->{try{setup(player(mc));ready=true;}catch(Throwable x){failure=x;}return null;});}
            if(!ready)return;if((phase<23||phase>24)&&phase!=28)check(mc.screen==null,"media must not open a Screen");tick++;
            if(phase==0){
                if(playing().isEmpty())return;var p=playing().values().iterator().next();if(!(boolean)field(p,"started")||(int)field(p,"frame")<0)return;
                var sound=(SoundInstance)field(p,"sound");check(sound!=null&&mc.getSoundManager().isActive(sound),"native PCM sound active");
                if(!captured)return;
                var settings=com.reality.neoforge.client.media.ClientMediaSettings.getInstance();
                check(sound.getSource()==net.minecraft.sounds.SoundSource.MASTER,"media does not borrow records volume");
                if(volumeStep==0){check(sound.getVolume()==0,"starts muted but stream stays active");volumeSound=sound;settings.setVolume(.25);volumeStep=1;tick=0;return;}
                if(tick<3)return;check(sound==volumeSound,"changing local volume must not replace the playing sound");
                if(volumeStep==1){check(Math.abs(sound.getVolume()-.0125)<.00001,"card and local volume multiply while records remain muted");settings.setVolume(0);volumeStep=2;tick=0;return;}
                if(volumeStep==2){check(sound.getVolume()==0,"live mute leaves stream active");settings.setVolume(1);volumeStep=3;tick=0;return;}
                check(Math.abs(sound.getVolume()-.05)<.00001,"unmute resumes the same sound at its current position");
                phase=1;tick=0;var first=queue().active().getFirst();var a=first.action();
                // Queue two clips behind a looping overlay, then replace must clear both.
                for(int i=0;i<2;i++)ClientMediaPlayback.accept(new MediaPlaybackPayload(UUID.randomUUID(),first.source(),"play",copy(a,"queue",false)));
                check(queue().queued()==2,"continuation waits for current loop");
                ClientMediaPlayback.accept(new MediaPlaybackPayload(UUID.randomUUID(),first.source(),"play",copy(a,"replace",true)));
                check(queue().queued()==0&&queue().active().size()==1,"replace clears queue and old overlay");
                operation=mc.getSingleplayerServer().submit(()->{try{ExternalRuleService.setEnabled("external:"+ruleId,false);}catch(Throwable x){failure=x;}return null;});
            }else if(phase==1&&operation.isDone()&&tick>10){
                check(playing().isEmpty()&&queue().queued()==0,"server rule disable cleans playback and queue");
                phase=2;tick=0;operation=mc.getSingleplayerServer().submit(()->{try{
                    var p=player(mc);node(draft,"gate").addProperty("playerId","NotMediaQA");ExternalRuleService.publish(p,draft,"media-qa");ExternalRuleService.dispatch("eat",p,p.level().dimension().location().toString());use(p);
                    check(RealityMod.getInstance().getHolderBridge().ofPlayer(p).get(SCORE)==1,"unmatched check ID suppresses all outputs");
                }catch(Throwable x){failure=x;}return null;});
            }else if(phase==2&&operation.isDone()&&tick>10){
                check(playing().isEmpty(),"unmatched identity cannot issue media");phase=3;tick=0;
                operation=mc.getSingleplayerServer().submit(()->{try{var p=player(mc);node(draft,"gate").addProperty("playerId","");node(draft,"media").addProperty("mediaLoop",false);ExternalRuleService.publish(p,draft,"media-qa");use(p);check(RealityMod.getInstance().getHolderBridge().ofPlayer(p).get(SCORE)==2,"clear identity lock restores native event");}catch(Throwable x){failure=x;}return null;});
            }else if(phase==3&&!playing().isEmpty()){
                var p=playing().values().iterator().next();if(!(boolean)field(p,"started"))return;phase=4;tick=0;var first=queue().active().getFirst();
                ClientMediaPlayback.accept(new MediaPlaybackPayload(UUID.randomUUID(),first.source(),"play",copy(first.action(),"queue",false)));check(queue().queued()==1,"queue holds until end");
            }else if(phase==4&&tick>90){
                check(playing().isEmpty()&&queue().queued()==0,"both finite clips completed");phase=5;tick=0;
                operation=mc.getSingleplayerServer().submit(()->{try{var p=player(mc);String hash=upload(p,Path.of(System.getProperty("reality.imageFixture")));var image=node(draft,"media");image.addProperty("effect","image");image.addProperty("mediaHash",hash);image.addProperty("mediaResource","reality:media/"+hash+".rfm");image.addProperty("mediaDuration",2.5);image.addProperty("mediaX",10);image.addProperty("mediaY",20);image.addProperty("mediaWidth",30);image.addProperty("mediaHeight",40);ExternalRuleService.publish(p,draft,"media-qa");ExternalRuleService.dispatch("eat",p,p.level().dimension().location().toString());use(p);}catch(Throwable x){failure=x;}return null;});
            }else if(phase==5&&imageCaptured){phase=6;tick=0;
            }else if(phase==6&&tick>70){check(playing().isEmpty(),"image ends after configured duration");phase=7;tick=0;operation=mc.getSingleplayerServer().submit(()->{try{setupScreen(player(mc));}catch(Throwable x){failure=x;}return null;});
            }else if(phase==7&&screenCaptured){check(screens().size()==1,"one sustained layer");screenTexture=field(screens().values().iterator().next(),"texture");phase=8;tick=0;
            }else if(phase==8&&tick>25){check(screens().size()==1&&field(screens().values().iterator().next(),"texture")==screenTexture,"lease renewals reuse one texture");phase=9;tick=0;operation=mc.getSingleplayerServer().submit(()->RealityMod.getInstance().getHolderBridge().ofPlayer(player(mc)).set(SCORE,5));
            }else if(phase==9&&operation.isDone()&&tick>25){check(Math.abs(screenState().opacity()-.5)<.02,"server value updates screen intensity");check(field(screens().values().iterator().next(),"texture")==screenTexture,"intensity update reuses texture");phase=10;tick=0;operation=mc.getSingleplayerServer().submit(()->RealityMod.getInstance().getHolderBridge().ofPlayer(player(mc)).set(SCORE,30));
            }else if(phase==10&&operation.isDone()&&tick>60){check(screens().isEmpty(),"lost condition expires lease and fades away");phase=11;tick=0;operation=mc.getSingleplayerServer().submit(()->RealityMod.getInstance().getHolderBridge().ofPlayer(player(mc)).set(SCORE,10));
            }else if(phase==11&&operation.isDone()&&tick>15){check(screens().size()==1,"condition regained");phase=12;tick=0;operation=mc.getSingleplayerServer().submit(()->{try{ExternalRuleService.setEnabled("external:"+screenRuleId,false);}catch(Throwable x){failure=x;}return null;});
            }else if(phase==12&&operation.isDone()&&tick>10){check(screens().isEmpty(),"disable clears screen layers immediately");phase=13;tick=0;
                operation=mc.getSingleplayerServer().submit(()->{try{ExternalRuleService.setEnabled("external:"+ruleId,false);setupGameMedia(player(mc));}catch(Throwable x){failure=x;}return null;});
            }else if(phase==13&&operation.isDone()&&gameCaptured){
                check(queue().active().size()==3&&playing().size()==3,"group preserves both audio and image alongside BGM");gameBgmPlaying=channel("bgm").getFirst();gameBgmSound=(SoundInstance)field(gameBgmPlaying,"sound");check(gameBgmSound!=null&&mc.getSoundManager().isActive(gameBgmSound),"BGM native sound is active");
                gamePair=channel("game_pair");check(gamePair.size()==2,"one audio and one picture in synchronized group");
                check(Math.abs((double)field(gamePair.getFirst(),"lifetime")-(double)field(gamePair.getLast(),"lifetime"))<.08,"group shares actual start time");
                gameReport.addProperty("initialActiveTracks",playing().size());phase=14;tick=0;
                operation=mc.getSingleplayerServer().submit(()->{var p=player(mc);ExternalRuleService.dispatch("attack",p,p.level().dimension().location().toString());});
            }else if(phase==14&&operation.isDone()&&tick>10){
                check(channel("bgm").getFirst()==gameBgmPlaying&&field(gameBgmPlaying,"sound")==gameBgmSound,"same BGM retrigger preserves playing instance and sound");
                var currentPair=channel("game_pair");check(queue().active().size()==3&&currentPair.size()==2,"retrigger replaces group atomically");
                for(var p:currentPair)if(!(boolean)field(p,"started")||(double)field(p,"elapsed")<.05)return;
                for(var old:gamePair)check((boolean)field(old,"closed"),"previous synchronized group was closed");gamePair=currentPair;
                pausedPosition=(double)field(gamePair.getFirst(),"elapsed");control("game_pair","pause",0);gameReport.addProperty("bgmPreservedOnRetrigger",true);phase=15;tick=0;
            }else if(phase==15&&tick>10){
                for(var p:gamePair){check((boolean)field(p,"paused"),"each companion is paused");check(Math.abs((double)field(p,"elapsed")-pausedPosition)<.08,"pause holds playback position");check(field(p,"sound")==null,"paused PCM source released");}
                check(!(boolean)field(gameBgmPlaying,"paused")&&mc.getSoundManager().isActive(gameBgmSound),"pausing main group does not pause BGM");
                control("game_pair","resume",0);for(var p:gamePair)if(field(p,"sound")!=null){resumedOffset=(long)field(field(p,"sound"),"offset");check(resumedOffset>0,"resume seeks PCM rather than restarting at zero");}
                gameReport.addProperty("pausedSeconds",pausedPosition);gameReport.addProperty("resumePcmByteOffset",resumedOffset);phase=16;tick=0;
            }else if(phase==16&&tick>5){
                for(var p:gamePair){check(!(boolean)field(p,"paused")&&(double)field(p,"elapsed")>pausedPosition,"resume advances same playback instance");if(field(p,"sound") instanceof SoundInstance sound)check(mc.getSoundManager().isActive(sound),"resumed native PCM is active");}
                control("game_pair","stop",.3);check(channel("game_pair").size()==2&&queue().active().size()==1,"stop removes active group while bounded fade tails finish");for(var p:gamePair)check((double)field(p,"ending")>0,"stop starts configured fade");phase=17;tick=0;
            }else if(phase==17&&tick>12){
                check(channel("game_pair").isEmpty()&&channel("bgm").size()==1,"fade ends only selected channel");for(var p:gamePair)check((boolean)field(p,"closed")&&field(p,"texture")==null&&field(p,"media")==null,"faded media resources are released");
                var a=((MediaPlaybackQueue.Entry)field(gameBgmPlaying,"entry")).action();var pending=new CanvasMediaAction(a.kind(),a.resource(),a.hash(),"queue",a.channel(),a.volume(),false,0,0,100,100,1,"contain",5);
                ClientMediaPlayback.accept(new MediaPlaybackPayload(UUID.randomUUID(),gameRuleId,"play",pending));check(queue().queued()==1,"BGM queue is populated before disable");gameReport.addProperty("fadeStopClean",true);phase=18;tick=0;
                operation=mc.getSingleplayerServer().submit(()->{try{ExternalRuleService.setEnabled("external:"+gameRuleId,false);}catch(Throwable x){failure=x;}return null;});
            }else if(phase==18&&operation.isDone()&&tick>10){
                check(playing().isEmpty()&&queue().active().isEmpty()&&queue().queued()==0,"rule disable removes BGM, tails and pending playback");gameReport.addProperty("ruleDisableClean",true);phase=19;tick=0;
                operation=mc.getSingleplayerServer().submit(()->{try{var p=player(mc);ExternalRuleService.setEnabled("external:"+gameRuleId,true);ExternalRuleService.dispatch("attack",p,p.level().dimension().location().toString());}catch(Throwable x){failure=x;}return null;});
            }else if(phase==19&&operation.isDone()&&playing().size()==3){
                for(var p:playing().values())if(!(boolean)field(p,"started"))return;phase=20;tick=0;
            }else if(phase==20&&tick>3){
                phase=22;tick=0;operation=mc.getSingleplayerServer().submit(()->{try{
                    var fixture=PlayerStatusDisplayGameTests.document();
                    for(var element:fixture.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes")){
                        var n=element.getAsJsonObject();if(n.has("duration"))n.addProperty("duration",1200);if(n.has("behaviorTicks"))n.addProperty("behaviorTicks",1200);
                    }
                    var p=player(mc);statusRuleId="external:"+ExternalRuleService.publish(p,fixture,"statusdisplay").get("id").getAsString();
                    p.setGameMode(GameType.SURVIVAL);
                    RealityMod.getInstance().getHolderBridge().ofPlayer(p).set(VariableId.parse("statusdisplay:value"),10);
                    ExternalRuleService.dispatch("eat",p,p.level().dimension().location().toString());
                }catch(Throwable x){failure=x;}return null;});
            }else if(phase==22&&operation.isDone()&&statusHudCaptured){
                check(statusSubscribed(),"visible HUD subscribes without opening O");mc.options.hideGui=true;phase=26;tick=0;
            }else if(phase==26&&tick>5){
                check(!statusSubscribed()&&com.reality.neoforge.client.state.ClientStatusDisplays.entries().isEmpty(),"F1 hides and unsubscribes custom status HUD");
                check(com.reality.neoforge.client.ui.hud.StatusHudOverlay.layout().isEmpty(),"F1 has no HUD badges");mc.options.hideGui=false;phase=27;tick=0;
            }else if(phase==27&&tick>5&&com.reality.neoforge.client.state.ClientStatusDisplays.entries().size()==4){
                check(statusSubscribed(),"HUD recovers unchanged rows after F1");
                mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));phase=28;tick=0;
            }else if(phase==28&&statusInventoryCaptured){
                mc.setScreen(new com.reality.neoforge.client.ui.player.RealityPlayerScreen());
                mc.screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().equals("BUFF / 行为"))
                        .map(w->(net.minecraft.client.gui.components.Button)w).findFirst().orElseThrow().onPress();phase=23;tick=0;
            }else if(phase==23&&statusCaptured){
                gameReport.addProperty("statusPanelNetworkAndPixels",true);phase=24;tick=0;
                operation=mc.getSingleplayerServer().submit(()->{try{ExternalRuleService.setEnabled(statusRuleId,false);}catch(Throwable x){failure=x;}return null;});
            }else if(phase==24&&operation.isDone()&&tick>10){
                check(com.reality.neoforge.client.state.ClientStatusDisplays.entries().isEmpty(),"open status panel receives rule removal");
                mc.setScreen(null);phase=25;tick=0;
            }else if(phase==25&&tick>3){
                check(statusSubscribed(),"closing O keeps visible HUD subscribed");
                check(com.reality.neoforge.client.ui.hud.StatusHudOverlay.layout().isEmpty(),"removed states leave no HUD badge");
                gameReport.addProperty("statusHudAndF1",true);
                RealityMod.LOGGER.info("PLAYER_STATUS_HUD_CLIENT_PASS real HUD without O, vanilla sprite pixels, hidden filter, F1 unsubscribe/recovery, inventory safe area, close O retains HUD, rule removal");
                check(queue().active().size()==3,"disconnect is tested with active media, not an already empty player");phase=21;
                mc.level.disconnect();mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(net.minecraft.network.chat.Component.translatable("menu.savingLevel")));mc.setScreen(new TitleScreen());
            }
        }catch(Throwable x){done=true;RealityMod.LOGGER.error("MEDIA_CLIENT_FAIL",x);try{gameReport.addProperty("result","FAIL");gameReport.addProperty("phase",phase);gameReport.addProperty("failure",x.toString());Files.writeString(evidence().resolve("summary.json"),new GsonBuilder().setPrettyPrinting().create().toJson(gameReport),java.nio.charset.StandardCharsets.UTF_8);}catch(Exception ignored){}ClientMediaPlayback.clear();mc.stop();}
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST) public static void statusPanelRendered(ScreenEvent.Render.Post event){
        if(Boolean.getBoolean("reality.mediaSmoke")&&!done&&phase==28&&!statusInventoryCaptured&&tick>=12){
            try{
                var slots=com.reality.neoforge.client.ui.hud.StatusHudOverlay.layout();check(slots.size()==4,"inventory displays custom badges above item slots");
                check(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen,"exercise the normal survival inventory, not a redirected creative screen");
                var container=(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>)event.getScreen();
                for(var slot:slots){
                    check(slot.y()+24<=container.getGuiTop(),"custom badge never overlaps inventory slots");
                    check(slot.x()>=container.getGuiLeft()&&slot.x()+24<=container.getGuiLeft()+container.getXSize(),"custom badge leaves item-browser sidebars and page controls free");
                }
                event.getGuiGraphics().flush();try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){image.writeToFile(evidence().resolve("player-status-inventory.png"));}
                statusInventoryCaptured=true;
            }catch(Throwable error){failure=error;}return;
        }
        if(!Boolean.getBoolean("reality.mediaSmoke")||done||phase!=23||statusCaptured||tick<12)return;
        try{
            var rows=com.reality.neoforge.client.state.ClientStatusDisplays.entries();if(rows.size()!=4)return;
            check(rows.stream().noneMatch(r->r.name().equals("不可见BUFF")),"hidden BUFF is absent from actual client packet");
            check(rows.stream().anyMatch(r->r.icon().equals("item:minecraft:apple")&&r.description().equals("自定义描述")),"custom icon and description reach client");
            var screen=event.getScreen();check(screen instanceof com.reality.neoforge.client.ui.player.RealityPlayerScreen,"actual O panel remains open");
            var buttons=screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().equals("说明")).map(w->(net.minecraft.client.gui.components.Button)w).toList();
            check(!buttons.isEmpty(),"status tab creates actual description buttons");
            for(var button:buttons)check(button.getY()>=0&&button.getY()+button.getHeight()<screen.height-34,"status description button fits panel");
            event.getGuiGraphics().flush();var mc=Minecraft.getInstance();
            try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                int left=(screen.width-Math.min(640,screen.width-20))/2;double scale=mc.getWindow().getGuiScale();int y=buttons.getFirst().getY()+2;
                int pixel=image.getPixelRGBA((int)((left+9)*scale),(int)(y*scale));int rgb=(pixel&255)<<16|(pixel>>>8&255)<<8|(pixel>>>16&255);
                check(rgb==0x1D2734,"BUFF row uses the unblurred panel color");image.writeToFile(evidence().resolve(statusFirstPageCaptured?"player-status-icons.png":"player-status-panel.png"));
            }
            buttons.getFirst().onPress();check(!((String)field(screen,"status")).isBlank(),"description button shows status text");
            if(!statusFirstPageCaptured){
                var next=screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().equals("下一页")).map(w->(net.minecraft.client.gui.components.Button)w).findFirst().orElseThrow();
                if(next.active)next.onPress();statusFirstPageCaptured=true;tick=0;return;
            }
            statusCaptured=true;RealityMod.LOGGER.info("PLAYER_STATUS_PANEL_CLIENT_PASS actual subscription, own rows, hidden metadata filtered, custom description/icons, framebuffer, source removal and close subscription checked next");
        }catch(Throwable error){failure=error;}
    }
    @SubscribeEvent public static void rendered(RenderGuiEvent.Post e){
        if(!Boolean.getBoolean("reality.mediaSmoke")||done)return;
        if(phase==22&&!statusHudCaptured){captureStatusHud(e);return;}
        if(phase==13&&!gameCaptured){captureGameGroup(e);return;}
        if(phase==5&&!imageCaptured||phase==7&&!screenCaptured){captureNewLayers(e);return;}
        if(captured||phase!=0)return;
        try{var mc=Minecraft.getInstance();if(playing().isEmpty())return;var p=playing().values().iterator().next();if(!(boolean)field(p,"started")||(int)field(p,"frame")<0)return;
            var texture=(DynamicTexture)field(p,"texture");e.getGuiGraphics().flush();
            try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                int actual=image.getPixelRGBA(image.getWidth()/2,image.getHeight()/2),expected=texture.getPixels().getPixelRGBA(texture.getPixels().getWidth()/2,texture.getPixels().getHeight()/2);
                for(int shift:new int[]{0,8,16})check(Math.abs((actual>>shift&255)-(expected>>shift&255))<12,"HUD video pixel matches decoded frame");
                image.writeToFile(evidence().resolve("media-overlay.png"));
            }captured=true;
        }catch(Throwable x){failure=x;}
    }
    private static void captureStatusHud(RenderGuiEvent.Post event){
        try{
            var mc=Minecraft.getInstance();var rows=com.reality.neoforge.client.state.ClientStatusDisplays.entries();if(rows.size()!=4)return;
            check(mc.screen==null,"HUD is tested without opening O");check(rows.stream().noneMatch(row->row.name().equals("不可见BUFF")),"hidden presentation never reaches HUD");
            var slots=com.reality.neoforge.client.ui.hud.StatusHudOverlay.layout();check(slots.size()==4,"all author-visible statuses have HUD badges");
            check(slots.getFirst().y()>=27,"HUD badges reserve the active beneficial potion row");event.getGuiGraphics().flush();
            try(var source=mc.getResourceManager().open(net.minecraft.resources.ResourceLocation.withDefaultNamespace("textures/gui/sprites/hud/effect_background.png"));var sprite=com.mojang.blaze3d.platform.NativeImage.read(source);var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                double scale=mc.getWindow().getGuiScale();var slot=slots.getFirst();int expected=sprite.getPixelRGBA(2,2),actual=image.getPixelRGBA((int)((slot.x()+2.5)*scale),(int)((slot.y()+2.5)*scale));
                check((expected>>>24)==255,"fixture samples an opaque vanilla badge border");
                for(int shift:new int[]{0,8,16})check(Math.abs((expected>>shift&255)-(actual>>shift&255))<3,"HUD badge framebuffer matches vanilla sprite");
                image.writeToFile(evidence().resolve("player-status-hud.png"));
            }
            captureAlphaIcon(event.getGuiGraphics());statusHudCaptured=true;
        }catch(Throwable error){failure=error;}
    }
    private static void captureAlphaIcon(net.minecraft.client.gui.GuiGraphics graphics)throws Exception{
        var mc=Minecraft.getInstance();var id=net.minecraft.resources.ResourceLocation.parse("reality:textures/qa/half-alpha-status.png");
        var pixels=new com.mojang.blaze3d.platform.NativeImage(16,16,false);for(int y=0;y<16;y++)for(int x=0;x<16;x++)pixels.setPixelRGBA(x,y,0x800000FF);
        mc.getTextureManager().register(id,new DynamicTexture(pixels));
        try{
            int x=4,y=graphics.guiHeight()-24;graphics.fill(x,y,x+16,y+16,0xFF0000FF);graphics.flush();
            var row=new CanvasStatusDisplay("alpha-qa","buff","Alpha QA","","texture:"+id,-1,0);
            com.reality.neoforge.client.ui.player.StatusPanelIcons.draw(graphics,row,x,y);graphics.flush();
            try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                double scale=mc.getWindow().getGuiScale();int pixel=image.getPixelRGBA((int)((x+8)*scale),(int)((y+8)*scale));
                check(Math.abs((pixel&255)-128)<=2&&(pixel>>8&255)<=2&&Math.abs((pixel>>16&255)-127)<=2,"custom PNG alpha blends with its actual HUD background");
                image.writeToFile(evidence().resolve("player-status-alpha.png"));
            }
            gameReport.addProperty("statusIconAlphaBlend",true);
        }finally{mc.getTextureManager().release(id);}
    }
    private static void captureNewLayers(RenderGuiEvent.Post event){
        try{var mc=Minecraft.getInstance();event.getGuiGraphics().flush();
            if(phase==5){if(playing().isEmpty())return;var p=playing().values().iterator().next();if(!(boolean)field(p,"started"))return;
                var a=((MediaPlaybackQueue.Entry)field(p,"entry")).action();check(a.kind().equals("image")&&a.width()==30&&a.height()==40&&a.duration()==2.5,"image layout delivered");
                try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){int inside=image.getPixelRGBA(image.getWidth()/4,image.getHeight()*2/5),outside=image.getPixelRGBA(image.getWidth()*3/4,image.getHeight()*2/5);check((inside&255)<50&&(inside>>8&255)>180,"image drawn inside configured rectangle");check(outside!=inside,"outside image retains game");image.writeToFile(evidence().resolve("image-overlay.png"));}imageCaptured=true;
            }else{if(screens().isEmpty()||screenState().opacity()<.99||field(screens().values().iterator().next(),"texture")==null)return;
                try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){int pixel=image.getPixelRGBA(4,4);check(Math.abs((pixel&255)-127)<12&&Math.abs((pixel>>8&255)-34)<12&&Math.abs((pixel>>16&255)-204)<12,"vignette corner color");image.writeToFile(evidence().resolve("screen-effect.png"));}screenCaptured=true;
            }
        }catch(Throwable error){failure=error;}
    }
    private static void captureGameGroup(RenderGuiEvent.Post event){
        try{
            if(playing().size()!=3)return;for(var p:playing().values())if(!(boolean)field(p,"started"))return;
            Object picture=null;for(var p:channel("game_pair")){var entry=(MediaPlaybackQueue.Entry)field(p,"entry");if(entry.action().kind().equals("image"))picture=p;else if(!(field(p,"sound") instanceof SoundInstance sound)||!Minecraft.getInstance().getSoundManager().isActive(sound))return;}
            check(picture!=null&&field(picture,"texture")!=null,"group keeps decoded image texture");event.getGuiGraphics().flush();
            try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
                int inside=image.getPixelRGBA(image.getWidth()/4,image.getHeight()*2/5);check((inside&255)<50&&(inside>>8&255)>180,"synchronized group's image reaches actual HUD framebuffer");image.writeToFile(evidence().resolve("game-group.png"));
            }
            gameCaptured=true;gameReport.addProperty("groupHudPixelVerified",true);
        }catch(Throwable error){failure=error;}
    }
    private static void control(String channel,String mode,double fade){
        var action=new CanvasMediaAction("audio","","",mode,channel,0,false,0,0,100,100,1,"contain",5,null,null,"","restart",0,fade);
        ClientMediaPlayback.accept(new MediaPlaybackPayload(UUID.randomUUID(),gameRuleId,"play",action));
    }
    private static void setupGameMedia(ServerPlayer player)throws Exception{
        // Reuse the imported fixture's PCM, extended in-memory so pause/retrigger checks cannot cross a short loop.
        var original=MediaPackage.read(Files.readAllBytes(Path.of(System.getProperty("reality.mediaFixture"))));byte[] source;try(var input=original.audio()){source=input.readAllBytes();}check(source.length>0,"audio fixture has real PCM");
        byte[] pcm=new byte[MediaPackage.RATE*2*30];for(int i=0;i<pcm.length;i++)pcm[i]=source[i%source.length];
        var buffer=java.nio.ByteBuffer.allocate(32+pcm.length);for(int value:new int[]{0x52464d31,0,0,1,30000,0,MediaPackage.RATE,pcm.length})buffer.putInt(value);buffer.put(pcm);
        String audio=upload(player,buffer.array()),image=upload(player,Path.of(System.getProperty("reality.imageFixture")));
        gameDraft=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"game-media-qa","name":"游戏媒体组合测试","scope":"event","enabled":true,"nodes":[
              {"id":"root","type":"object","kind":"player","props":{}},
              {"id":"attack","type":"trigger","event":"attack"},
              {"id":"duo","type":"effect","effect":"audio","target":"actor","mediaMode":"replace","mediaChannel":"game_pair","mediaGroup":"card","mediaLoop":true,"mediaVolume":0.02},
              {"id":"picture","type":"effect","effect":"image","effectHostId":"duo","target":"actor","mediaMode":"replace","mediaChannel":"game_pair","mediaGroup":"card","mediaLoop":true,"mediaDuration":30,"mediaX":10,"mediaY":20,"mediaWidth":30,"mediaHeight":40,"mediaFit":"stretch"},
              {"id":"music","type":"effect","effect":"bgm","target":"actor","mediaVolume":0.02}],
              "edges":[{"from":"root","to":"attack","port":"next"},{"from":"attack","to":"duo","port":"next"},{"from":"attack","to":"picture","port":"next"},{"from":"attack","to":"music","port":"next"}]}]}}}}
            """).getAsJsonObject();
        for(String id:List.of("duo","picture","music")){var n=node(gameDraft,id);String hash=id.equals("picture")?image:audio;n.addProperty("mediaHash",hash);n.addProperty("mediaResource","reality:media/"+hash+".rfm");}
        gameRuleId=ExternalRuleService.publish(player,gameDraft,"game-media-qa").get("id").getAsString();ExternalRuleService.dispatch("attack",player,player.level().dimension().location().toString());
    }
    private static String upload(ServerPlayer p,Path path)throws Exception{return upload(p,Files.readAllBytes(path));}
    private static String upload(ServerPlayer p,byte[] bytes)throws Exception{
        String hash=ServerResourceManager.computeSha256(bytes);int count=(bytes.length+MediaDraftStore.CHUNK-1)/MediaDraftStore.CHUNK;
        for(int part=0;part<count;part++){var b=new JsonObject();b.addProperty("hash",hash);b.addProperty("part",part);b.addProperty("parts",count);b.addProperty("data",Base64.getEncoder().encodeToString(Arrays.copyOfRange(bytes,part*MediaDraftStore.CHUNK,Math.min(bytes.length,(part+1)*MediaDraftStore.CHUNK))));MediaPublication.upload(p,b);}return hash;
    }
    private static void setupScreen(ServerPlayer p)throws Exception{
        var state=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"mediaqa:score","name":"测试计数","domain":"player","initial":0}],"canvas":{"boards":[{"id":"screen-qa","name":"屏幕效果测试","scope":"event","enabled":true,"nodes":[
            {"id":"root","type":"object","kind":"player","props":{}},
            {"id":"check","type":"check","priority":1,"mode":"all","conditions":[{"source":"actor","ref":"mediaqa:score","op":"<","right":"number","value":20}]},
            {"id":"out","type":"effect","effect":"screen","target":"actor","screenMode":"condition","screenDriver":"value","screenSource":"actor","screenRef":"mediaqa:score","screenInputFrom":0,"screenInputTo":10,"screenColor":"#7f22cc","screenFadeIn":0.1,"screenFadeOut":0.3}],
            "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"out","port":"yes"}]}]}}}}
          """).getAsJsonObject();
        screenRuleId=ExternalRuleService.publish(p,state,"screen-qa").get("id").getAsString();RealityMod.getInstance().getHolderBridge().ofPlayer(p).set(SCORE,10);
    }
    private static CanvasMediaAction copy(CanvasMediaAction a,String mode,boolean loop){return new CanvasMediaAction(a.kind(),a.resource(),a.hash(),mode,a.channel(),a.volume(),loop,a.x(),a.y(),a.width(),a.height(),a.opacity(),a.fit());}
    private static JsonObject node(JsonObject d,String id){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    private static void use(ServerPlayer p){var stack=new ItemStack(Items.SNOWBALL);p.setItemInHand(InteractionHand.MAIN_HAND,stack);check(p.gameMode.useItem(p,p.level(),stack,InteractionHand.MAIN_HAND).consumesAction(),"native use succeeds");}
    private static void setup(ServerPlayer p)throws Exception{
        var server=p.getServer();server.getPlayerList().op(p.getGameProfile());p.setGameMode(GameType.CREATIVE);p.teleportTo(p.serverLevel(),500,65,500,Set.of(),0,0);
        byte[] bytes=Files.readAllBytes(Path.of(System.getProperty("reality.mediaFixture")));String hash=ServerResourceManager.computeSha256(bytes);int parts=(bytes.length+MediaDraftStore.CHUNK-1)/MediaDraftStore.CHUNK;
        for(int part=0;part<parts;part++){var b=new JsonObject();b.addProperty("hash",hash);b.addProperty("part",part);b.addProperty("parts",parts);b.addProperty("data",Base64.getEncoder().encodeToString(Arrays.copyOfRange(bytes,part*MediaDraftStore.CHUNK,Math.min(bytes.length,(part+1)*MediaDraftStore.CHUNK))));MediaPublication.upload(p,b);}
        draft=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"mediaqa:score","name":"测试计数","domain":"player","initial":0}],"canvas":{"boards":[{"id":"media-qa","name":"视听测试","scope":"event","enabled":true,"nodes":[
            {"id":"root","type":"object","kind":"player","props":{}},
            {"id":"use","type":"trigger","event":"use_air","mounts":{"once":{"enabled":true,"scope":"player","minimum":0,"capacity":1,"initial":1,"reset":"server"}}},
            {"id":"restore","type":"trigger","event":"eat","mounts":{"restore":{"enabled":true,"trigger":"use","amount":1,"full":false}}},
            {"id":"gate","type":"check","priority":1,"mode":"all","conditions":[],"playerId":"MediaQA","playerIdSource":"actor"},
            {"id":"media","type":"effect","effect":"video","target":"actor","mediaMode":"replace","mediaLoop":true,"mediaX":20,"mediaY":20,"mediaWidth":60,"mediaHeight":60,"mediaFit":"stretch","mediaVolume":0.05},
            {"id":"score","type":"effect","effect":"add","target":"actor","ref":"mediaqa:score","value":1}],
            "edges":[{"from":"root","to":"restore","port":"next"},{"from":"root","to":"use","port":"next"},{"from":"use","to":"gate","port":"next"},{"from":"gate","to":"media","port":"yes"},{"from":"gate","to":"score","port":"yes"}]}]}}}}
          """).getAsJsonObject();
        var media=node(draft,"media");media.addProperty("mediaHash",hash);media.addProperty("mediaResource","reality:media/"+hash+".rfm");
        ruleId=ExternalRuleService.publish(p,draft,"media-qa").get("id").getAsString();RealityMod.getInstance().getHolderBridge().ofPlayer(p).set(SCORE,0);
        var action=com.reality.common.creator.authoring.ExternalRuleCompiler.compile(draft,"media-qa").rule().eventPrograms().stream().flatMap(program->program.nodes().stream()).map(CanvasEventProgram.Node::effect).filter(n->n!=null&&n.mediaAction()!=null).findFirst().orElseThrow().mediaAction();
        var command=new MediaPlaybackPayload(UUID.randomUUID(),ruleId,"play",action);var buffer=new FriendlyByteBuf(Unpooled.buffer());try{MediaPlaybackPayload.CODEC.encode(buffer,command);check(command.equals(MediaPlaybackPayload.CODEC.decode(buffer))&&buffer.readableBytes()==0,"payload roundtrip");}finally{buffer.release();}
        use(p);check(RealityMod.getInstance().getHolderBridge().ofPlayer(p).get(SCORE)==1,"native event and matching identity applied");use(p);check(RealityMod.getInstance().getHolderBridge().ofPlayer(p).get(SCORE)==1,"limit exhausted; fanout consumed one credit and second use suppressed");
    }
    private MediaClientSmoke(){}
}
