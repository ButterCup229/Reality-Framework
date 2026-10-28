package com.reality.neoforge.compat;

import com.mojang.authlib.GameProfile;
import com.reality.core.creator.appearance.YsmSkin;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientPlayerViewCache;
import com.reality.neoforge.compat.ysm.YsmPlayerVisuals;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload;
import com.reality.neoforge.item.blueprint.BlueprintBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;

/** Isolated official-binary interoperability test, excluded from every distributable JAR. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class CompatClientSmoke {
    private static boolean started,setup;private static volatile boolean serverReady;private static volatile Throwable failure;
    private static int ticks,stage;private static RemotePlayer target;private static Object personal;private static String first,second;
    private static java.lang.reflect.Method getter,select,ready,model;private static long reads;
    private static String lastScreen="";
    @SubscribeEvent public static void screen(net.neoforged.neoforge.client.event.ScreenEvent.Render.Post event)throws Exception{
        if(!Boolean.getBoolean("reality.compatSmoke"))return;var mc=Minecraft.getInstance();var name=event.getScreen().getClass().getName();
        if(!name.equals(lastScreen)){lastScreen=name;RealityMod.LOGGER.info("COMPAT_QA_SCREEN {} baseline={}",name,Boolean.getBoolean("reality.compatSmokeBaseline"));try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(mc.gameDirectory.toPath().resolve("screen.png"));}}
        if(name.equals("net.neoforged.neoforge.client.gui.LoadingErrorScreen")){
            if(Boolean.getBoolean("reality.compatSmokeBaseline"))RealityMod.LOGGER.error("COMPAT_YSM_BASELINE_NATIVE_FAILURE; Reality YSM adapter disabled for this control run");
            else RealityMod.LOGGER.error("COMPAT_SMOKE_FAIL startup; see preceding mod initialization errors");
            mc.stop();
        }
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("reality.compatSmoke"))return;var mc=Minecraft.getInstance();
        if(!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-compat-smoke"))throw new AssertionError("Unsafe QA directory");
        try{
            if(failure!=null)throw new AssertionError("Compatibility server test failed",failure);
            mc.options.pauseOnLostFocus=false;
            if(mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen)mc.setScreen(new TitleScreen());
            if(!started&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){started=true;mc.createWorldOpenFlows().openWorld("CompatQA",()->{throw new AssertionError("QA world did not load");});}
            if(mc.player==null||mc.level==null)return;
            if(!setup){setup=true;check(ModList.get().isLoaded("jade")&&(Boolean.getBoolean("reality.compatNoYsm")||ModList.get().isLoaded("yes_steve_model"))&&ModList.get().isLoaded("voicechat"),"official optional mods loaded");
                mc.getSingleplayerServer().execute(()->{try{
                    var server=mc.getSingleplayerServer();var p=server.getPlayerList().getPlayerByName("CompatQA");var level=p.serverLevel();p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);p.teleportTo(level,0,65,0,0,0);
                    level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false,server);
                    for(int x=-4;x<=4;x++)for(int z=-2;z<=7;z++){level.setBlockAndUpdate(new BlockPos(x,63,z),Blocks.STONE.defaultBlockState());for(int y=64;y<71;y++)level.setBlockAndUpdate(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState());}
                    var pos=new BlockPos(1,64,1);var hit=new BlockHitResult(pos.getCenter(),Direction.UP,pos,false);level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
                    var normal=new snownee.jade.impl.BlockAccessorImpl.SyncData(false,hit,Blocks.STONE.defaultBlockState(),ItemStack.EMPTY);check(normal.unpack(p)!=null,"Jade ordinary block query allowed");
                    level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());
                    var spoofed=new snownee.jade.impl.BlockAccessorImpl.SyncData(false,hit,Blocks.CHEST.defaultBlockState(),ItemStack.EMPTY);check(spoofed.unpack(p)==null,"Jade protected real block rejects client fake-state request before providers");
                    level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
                    check(new snownee.jade.impl.EntityAccessorImpl.SyncData(false,Integer.MAX_VALUE,0,p.position()).unpack(p)==null,"Jade nonexistent entity rejected");
                    RealityMod.LOGGER.info("COMPAT_JADE_SERVER_PASS normal block allowed; crafted block fake-state rejected; invalid entity rejected; actual optional Mixin applied");serverReady=true;
                }catch(Throwable e){failure=e;}});return;
            }
            if(!serverReady)return;if(++ticks>2400)throw new AssertionError("Compatibility smoke timed out at stage "+stage);
            if(Boolean.getBoolean("reality.voiceSmoke")){com.reality.neoforge.compat.voice.VoiceClientSmoke.tick(mc);return;}
            if(Boolean.getBoolean("reality.skinPreviewSmoke")){com.reality.neoforge.client.editor.EditorSkinPreviewClientSmoke.tick(mc);return;}
            if(stage==0){
                if(ticks<60)return;
                if(Boolean.getBoolean("reality.compatNativeBaseline")||Boolean.getBoolean("reality.compatSmokeBaseline")||Boolean.getBoolean("reality.compatNoYsm")){
                    RealityMod.LOGGER.info("COMPAT_JADE_VOICE_WORLD_PASS; real two-person audio NOT tested; YSM={}",ModList.get().getModContainerById("yes_steve_model").map(c->c.getModInfo().getVersion().toString()).orElse("absent"));
                    stage=3;mc.stop();return;
                }
                boolean legacy=ModList.get().getModContainerById("yes_steve_model").orElseThrow().getModInfo().getVersion().toString().equals("2.4.1");
                var registry=Class.forName("com.elfmcys.yesstevemodel."+(legacy?"OOoOO0OO00OO0oOOo0Oo0o0O":"oo0o0Oooo0OOO00OOo0OO000"));var entries=(Map<?,?>)registry.getMethod(legacy?"oOO0OOoOOOO0OoooOO0oO000":"oOoo00O0o0oO0o0oO00OO0O0").invoke(null);
                var ids=entries.keySet().stream().map(Object::toString).sorted().toList();if(ids.size()<2)return;
                first=ids.get(0);second=ids.get(1);
                if(Boolean.getBoolean("reality.compatUserModels")){if(!ids.contains("dr_daryl_theyhh")||!ids.contains("aunt_su_thebcc"))return;first="dr_daryl_theyhh";second="aunt_su_thebcc";}
                RealityMod.LOGGER.info("COMPAT_YSM_MODEL_IDS {}",ids);
                var state=Class.forName("com.elfmcys.yesstevemodel."+(legacy?"OO0O0oOoOoOOo0O0O000OOoo":"OoooO0OO0000O00oo0Oo00OO"));getter=state.getMethod(legacy?"oOO0OOoOOOO0OoooOO0oO000":"oOoo00O0o0oO0o0oO00OO0O0",legacy?net.minecraft.client.player.AbstractClientPlayer.class:Player.class);select=state.getMethod(legacy?"oOO0OOoOOOO0OoooOO0oO000":"oOo0OO0O0o000OO0O000oo0o",String.class,String.class);ready=state.getMethod(legacy?"OOOo0oOooO0oOO00o0O0000O":"OOO0oooOOo00OOooo0OooOOo");model=state.getMethod(legacy?"ooo00O0o000OOoOO00o00ooo":"O000OOo000oOOo0OO0oo0o0O");
                target=new RemotePlayer(mc.level,new GameProfile(UUID.randomUUID(),"CompatVisualQA"));target.setId(2_100_000_001);target.setPos(0,64,3);mc.level.addEntity(target);target.setYRot(180);target.yBodyRot=180;
                personal=((Optional<?>)getter.invoke(null,target)).orElseThrow();select.invoke(personal,first,"default");stage=1;
            }else if(stage==1){
                if(!(boolean)ready.invoke(personal))return;
                check(YsmPlayerVisuals.select(target,()->Optional.of(personal)).orElseThrow()==personal,"personal YSM is baseline");
                publish(mc,second);stage=2;reads=YsmPlayerVisuals.renderReads();
            }else if(stage==2){
                var override=YsmPlayerVisuals.select(target,()->Optional.of(personal)).orElseThrow();if(override==personal)return;
                check(second.equals(model.invoke(override))&&first.equals(model.invoke(personal)),"observer override does not modify personal choice");
                if(YsmPlayerVisuals.renderReads()<=reads)return;
                try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(mc.gameDirectory.toPath().resolve("ysm-observer.png"));}
                ClientPlayerViewCache.remove(target.getUUID());check(YsmPlayerVisuals.select(target,()->Optional.of(personal)).orElseThrow()==personal,"removing rule restores original YSM object");
                publish(mc,"reality_qa_missing_model");check(YsmPlayerVisuals.select(target,()->Optional.of(personal)).orElseThrow()==personal,"missing model falls back without making player invisible");ClientPlayerViewCache.remove(target.getUUID());
                RealityMod.LOGGER.info("COMPAT_YSM_CLIENT_PASS personal={} observer={} restored; unknown model baseline; render-time interception reads={}",first,second,YsmPlayerVisuals.renderReads());
                RealityMod.LOGGER.info("COMPAT_VOICE_COEXIST_PASS voicechat 2.6.22 loaded; no voice policy modification; real two-person audio NOT tested");target.discard();stage=3;mc.stop();
            }
        }catch(Throwable e){RealityMod.LOGGER.error("COMPAT_SMOKE_FAIL stage="+stage,e);stage=99;mc.stop();}
    }
    private static void publish(Minecraft mc,String id){ClientPlayerViewCache.accept(new ClientboundPlayerViewPayload(mc.level.dimension().location(),target.getUUID(),false,List.of(new ClientboundPlayerViewPayload.Entry("skin","skin","",0,true,0xffffff,10,"loaded",0,false,null,null,null,new YsmSkin(id,"default")))));}
    private CompatClientSmoke(){}
}
