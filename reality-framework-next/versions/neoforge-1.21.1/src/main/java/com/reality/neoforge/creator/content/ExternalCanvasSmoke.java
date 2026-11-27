package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.player.ExternalPlayerViewSmoke;
import com.reality.neoforge.creator.render.PeekVisualAssetSmoke;
import com.reality.neoforge.creator.render.PublishedPeekClientSmoke;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.script.ExternalJavaScriptEditorSmoke;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.client.render.block.ClientBlueprintBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
/** Explicit disposable-world client test; excluded from release. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ExternalCanvasSmoke {
    private static boolean started,setup,bridgeOpening,bridgeWritten;private static int ticks;private static volatile boolean ready;private static volatile Throwable failure;
    private static long deltaLaunch;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(!Boolean.getBoolean("reality.externalCanvasSmoke"))return;var mc=Minecraft.getInstance();
        String fixture=Boolean.getBoolean("reality.sodiumCompletionAssets")?"run-sodium-completion-assets":Boolean.getBoolean("reality.sodiumCompletionMulti")?"run-sodium-completion-multi":Boolean.getBoolean("reality.peekDeltaSmoke")?"run-sodium-peek-published-smoke":"run-external-canvas-smoke";
        if(!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals(fixture))throw new AssertionError("Unsafe QA directory");
        if(Boolean.getBoolean("reality.peekDeltaSmoke")||Boolean.getBoolean("reality.sodiumCompletionAssets")||Boolean.getBoolean("reality.sodiumCompletionMulti")){
            if(deltaLaunch==0)deltaLaunch=System.nanoTime();
            if(System.nanoTime()-deltaLaunch>600_000_000_000L){RealityMod.LOGGER.error("PUBLISHED_PEEK_BODY_CLIENT_FAIL timeout");mc.stop();return;}
            if(!started&&mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen onboarding&&mc.getOverlay()==null)onboarding.onClose();
        }
        mc.options.pauseOnLostFocus=false;if(!started&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){started=true;mc.createWorldOpenFlows().openWorld("CanvasQA",()->{throw new AssertionError("QA world missing");});}
        if(mc.player==null||mc.level==null)return;if(failure!=null)throw new AssertionError("Canvas QA setup failed",failure);
        if(Boolean.getBoolean("reality.f8EditorSmoke")){NativeHeldEditorSmoke.tick(mc);return;}
        if(!setup){setup=true;com.reality.neoforge.client.peek.PeekSession.reset();mc.getSingleplayerServer().execute(()->{try{
            var server=mc.getSingleplayerServer();var player=server.getPlayerList().getPlayerByName("CanvasQA");server.getPlayerList().op(player.getGameProfile());player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);player.getInventory().clearContent();com.reality.neoforge.network.NeoForgeNetworkHandler.sendCreatorPermission(player,true);
            if(Boolean.getBoolean("reality.externalColdStartSmoke"))coldStart(player);
            if(Boolean.getBoolean("reality.externalNativeStatusEditorSmoke")){
                for(var row:ExternalRuleService.rows()){var r=row.getAsJsonObject();if(r.get("name").getAsString().startsWith("持续状态浏览器测试"))ExternalRuleService.setEnabled(r.get("id").getAsString(),false);}
                player.removeEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST);player.removeEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED);
            }
            if(Boolean.getBoolean("reality.externalChangeEditorSmoke"))for(var row:ExternalRuleService.rows()){var r=row.getAsJsonObject();if(r.get("name").getAsString().startsWith("数值连锁浏览器测试"))ExternalRuleService.setEnabled(r.get("id").getAsString(),false);}
            if(Boolean.getBoolean("reality.externalBlockEditorSmoke")){var bridge=RealityMod.getInstance().getHolderBridge();try(var ignored=com.reality.core.holder.VariableChangeJournal.batch()){bridge.ofPlayer(player).removeExplicit(com.reality.core.id.VariableId.parse("blockbrowser:player"));bridge.ofLevel(player.level()).removeExplicit(com.reality.core.id.VariableId.parse("blockbrowser:world"));}}
            if(Boolean.getBoolean("reality.externalEntityEditorSmoke")){
                RealityMod.getInstance().getHolderBridge().ofPlayer(player).removeExplicit(com.reality.core.id.VariableId.parse("entitybrowser:san"));
                for(var old:player.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new net.minecraft.world.phys.AABB(480,63,480,540,80,540)))if(old.getCustomName()!=null&&old.getCustomName().getString().startsWith("生物流程浏览器测试"))old.discard();
            }
            var commands=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();for(String command:java.util.List.of("tp @s 500 66 490 0 10","time set noon","weather clear","fill 480 63 480 540 63 540 minecraft:grass_block","fill 480 64 480 510 75 540 air","fill 511 64 480 540 75 540 air","kill @e[type=minecraft:item,x=480,y=63,z=480,dx=60,dy=12,dz=60]"))server.getCommands().performPrefixedCommand(commands,command);
            // Rendering has its own entry: it must not repeat unrelated container transactions.
            if(com.reality.neoforge.client.peek.PeekTerrainClientSmoke.enabled()){
                com.reality.neoforge.client.peek.PeekTerrainClientSmoke.setup(player);ready=true;return;
            }
            if(ExternalModelAssetSmoke.enabled()||PeekVisualAssetSmoke.enabled()||ExternalScaleSmoke.enabled()||Boolean.getBoolean("reality.peekDeltaSmoke")){ready=true;return;}
            if(ExternalShaderSmoke.enabled()){
                // Only this disposable render arena: old test labels/animals polluted samples and
                // physically pushed the camera between the native and projected captures.
                var level=player.serverLevel();
                for(var entity:level.getEntities((net.minecraft.world.entity.Entity)null,new net.minecraft.world.phys.AABB(480,63,480,540,100,540),e->!(e instanceof net.minecraft.world.entity.player.Player)))entity.discard();
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false,server);
                player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);player.teleportTo(level,500,64,490,0,10);player.setDeltaMovement(0,0,0);
                ready=true;return;
            }
            if(Boolean.getBoolean("reality.externalEditorOnlySmoke")||Boolean.getBoolean("reality.externalItemVisualSmoke")||Boolean.getBoolean("reality.externalPlayerViewSmoke")||Boolean.getBoolean("reality.externalItemAssetSmoke")){ready=true;return;}
            var doc=com.google.gson.JsonParser.parseString("""
    {"privateContent":{"studio":{"variables":[{"id":"place:energy","name":"方块能量","domain":"world","initial":10}],"canvas":{"boards":[{"id":"place-test","name":"放置测试","values":{},"nodes":[
    {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
    {"id":"place","type":"function","ability":"place","enabled":true,"parentId":"root","routeChoice":"block","params":{}},
    {"id":"block","type":"object","kind":"block","values":{},"props":{"appearance":"minecraft:stone"}},
    {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"world","ref":"place:energy","op":">","right":"number","value":5}]},
    {"id":"changed","type":"object","kind":"block","props":{"appearance":"minecraft:dirt"}},
    {"id":"loot","type":"function","ability":"loot","enabled":true,"parentId":"changed","params":{"drop":"minecraft:diamond"}},
    {"id":"physics","type":"function","ability":"physics","enabled":true,"parentId":"changed","params":{"visible":true,"interactable":true,"passable":true}}],
    "edges":[{"from":"root","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"},{"from":"block","to":"check","port":"next"},{"from":"check","to":"changed","port":"yes"},{"from":"changed","to":"loot","port":"next","mount":true},{"from":"changed","to":"physics","port":"next","mount":true}]}]}}}}
    """).getAsJsonObject();
            ExternalContentDelivery.give(player,doc,"place-test");var stack=player.getMainHandItem();var item=BlueprintItem.definition(stack,player.level()).orElseThrow();var block=item.placements().values().iterator().next();
            RealityMod.getInstance().getHolderBridge().ofLevel(player.level()).set(com.reality.core.id.VariableId.parse("place:energy"),10);
            for(int x=0;x<32;x++)for(int z=0;z<32;z++){var pos=new net.minecraft.core.BlockPos(496+x,64,496+z);player.level().setBlock(pos,BlueprintBlocks.BLOCK.get().defaultBlockState(),3);((BlueprintBlockEntity)player.level().getBlockEntity(pos)).initialize(item,block,stack);player.level().sendBlockUpdated(pos,player.level().getBlockState(pos),player.level().getBlockState(pos),3);}
            var containerDoc=com.google.gson.JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"place:energy","name":"方块能量","domain":"world","initial":10}],"canvas":{"boards":[{"id":"container-smoke","name":"外部条件箱子","nodes":[
            {"id":"root","type":"object","kind":"block","props":{"appearance":"minecraft:chest"}},
            {"id":"contents","type":"function","ability":"container","enabled":true,"parentId":"root","params":{"container":true},"slots":[{"slot":0,"item":"minecraft:diamond","count":3}]},
            {"id":"check","type":"check","priority":10,"mode":"all","conditions":[{"source":"world","ref":"place:energy","op":"<=","right":"number","value":5}]},
            {"id":"barrel","type":"object","kind":"block","props":{"appearance":"minecraft:barrel"}},
            {"id":"other","type":"function","ability":"container","enabled":true,"parentId":"barrel","params":{"container":true},"slots":[{"slot":0,"item":"minecraft:emerald","count":5}]}],
            "edges":[{"from":"root","to":"contents","port":"next","mount":true},{"from":"root","to":"check","port":"next"},{"from":"check","to":"barrel","port":"yes"},{"from":"barrel","to":"other","port":"next","mount":true}]}]}}}}
            """).getAsJsonObject();
            ExternalContentDelivery.give(player,containerDoc,"container-smoke");var boxSource=player.getMainHandItem();var boxItem=BlueprintItem.definition(boxSource,player.level()).orElseThrow();var boxPos=new net.minecraft.core.BlockPos(500,64,494);
            player.level().setBlock(boxPos,BlueprintBlocks.BLOCK.get().defaultBlockState(),3);((BlueprintBlockEntity)player.level().getBlockEntity(boxPos)).initialize(boxItem,boxItem.placements().values().iterator().next(),boxSource);player.level().sendBlockUpdated(boxPos,player.level().getBlockState(boxPos),player.level().getBlockState(boxPos),3);
            ready=true;
        }catch(Throwable error){failure=error;}});}
        if(ready&&ExternalScaleSmoke.enabled()){ExternalScaleSmoke.tick(mc);return;}
        if(!ready)return;ticks++;if(PeekVisualAssetSmoke.enabled()){PeekVisualAssetSmoke.tick(mc);return;}if(ExternalModelAssetSmoke.enabled()){ExternalModelAssetSmoke.tick(mc);return;}if(com.reality.neoforge.client.peek.PeekTerrainClientSmoke.enabled()){com.reality.neoforge.client.peek.PeekTerrainClientSmoke.tick(mc);return;}if(Boolean.getBoolean("reality.publishedPeekSmoke")){PublishedPeekClientSmoke.tick(mc);return;}if(Boolean.getBoolean("reality.externalItemAssetSmoke")){ExternalItemAssetSmoke.tick(mc);return;}if(Boolean.getBoolean("reality.externalPlayerViewSmoke")){ExternalPlayerViewSmoke.tick(mc);return;}mc.player.setYRot(0);mc.player.setXRot(10);
        if(Boolean.getBoolean("reality.externalJavaScriptEditorSmoke"))ExternalJavaScriptEditorSmoke.tick(mc);
        if(Boolean.getBoolean("reality.externalBlockEditorSmoke"))blockEditorTick(mc);
        if(Boolean.getBoolean("reality.externalEntityEditorSmoke"))ExternalEntityEditorSmoke.tick(mc);
        if(Boolean.getBoolean("reality.externalItemVisualSmoke")){ExternalItemVisualSmoke.tick(ticks);return;}
        if(Boolean.getBoolean("reality.externalEditorOnlySmoke")){if(ticks>40){browserTick(mc);if(Boolean.getBoolean("reality.externalRangeSmoke"))rangeTick(mc);if(Boolean.getBoolean("reality.externalGroundEditorSmoke"))groundEditorTick(mc);if(Boolean.getBoolean("reality.externalEquipmentEditorSmoke"))equipmentEditorTick(mc);if(Boolean.getBoolean("reality.externalPotionEditorSmoke"))potionEditorTick(mc);if(Boolean.getBoolean("reality.externalStatusEditorSmoke"))statusEditorTick(mc);if(Boolean.getBoolean("reality.externalNativeStatusEditorSmoke"))nativeStatusEditorTick(mc);if(Boolean.getBoolean("reality.externalChangeEditorSmoke"))changeEditorTick(mc);if(Boolean.getBoolean("reality.externalItemChangeEditorSmoke"))itemChangeEditorTick(mc);}return;}
        if(ExternalShaderSmoke.enabled()){if(ticks>=50)ExternalShaderSmoke.tick(ticks-50);return;}
        if(ticks==100){var pos=new net.minecraft.core.BlockPos(500,64,494);check(com.reality.neoforge.client.render.block.BlueprintBlockEntityRenderer.renders()>0,"chest appearance uses a native block entity renderer");check(com.reality.neoforge.client.render.item.BlueprintVisualProjection.customRenders()>0,"inventory and hand chest use the target native custom item renderer");mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.phys.BlockHitResult(pos.getCenter(),net.minecraft.core.Direction.NORTH,pos,false));}
        if(ticks==120){check(mc.player.containerMenu instanceof net.minecraft.world.inventory.ChestMenu&&mc.player.containerMenu.getSlot(0).getItem().is(net.minecraft.world.item.Items.DIAMOND),"real client receives personal chest contents");RealityMod.LOGGER.info("EXTERNAL_CONTAINER_CLICK before cursor={}, slot={}, menu={}",mc.player.containerMenu.getCarried(),mc.player.containerMenu.getSlot(0).getItem(),mc.player.containerMenu.containerId);shot("container");mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,0,0,net.minecraft.world.inventory.ClickType.PICKUP,mc.player);}
        if(ticks==139)mc.getSingleplayerServer().execute(()->{var p=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");RealityMod.LOGGER.info("EXTERNAL_CONTAINER_CLICK server cursor={}, slot={}, menu={}",p.containerMenu.getCarried(),p.containerMenu.getSlot(0).getItem(),p.containerMenu.containerId);});
        if(ticks==140){check(mc.player.containerMenu.getCarried().getCount()==3,"real client receives actual inventory transaction: cursor="+mc.player.containerMenu.getCarried()+", slot="+mc.player.containerMenu.getSlot(0).getItem()+", menu="+mc.player.containerMenu.containerId);mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,62,0,net.minecraft.world.inventory.ClickType.PICKUP,mc.player);}
        if(ticks==159)serverInventory("deposit",0,0,3);
        if(ticks==160){clientInventory("deposit",0,0,3);click(62,0,net.minecraft.world.inventory.ClickType.QUICK_MOVE);}
        if(ticks==179)serverInventory("shift back",3,0,0);
        if(ticks==180){clientInventory("shift back",3,0,0);click(0,1,net.minecraft.world.inventory.ClickType.PICKUP);}
        if(ticks==199)serverInventory("split",1,2,0);
        if(ticks==200){clientInventory("split",1,2,0);click(61,0,net.minecraft.world.inventory.ClickType.PICKUP);}
        if(ticks==219)serverInventory("split deposit",1,0,2);
        if(ticks==220){clientInventory("split deposit",1,0,2);click(0,0,net.minecraft.world.inventory.ClickType.QUICK_MOVE);}
        if(ticks==239)serverInventory("shift out",0,0,3);
        if(ticks==240){clientInventory("shift out",0,0,3);click(0,7,net.minecraft.world.inventory.ClickType.SWAP);}
        if(ticks==259)serverInventory("hotbar swap",3,0,0);
        if(ticks==260){clientInventory("hotbar swap",3,0,0);click(0,0,net.minecraft.world.inventory.ClickType.QUICK_MOVE);}
        if(ticks==279)serverInventory("take all",0,0,3);
        if(ticks==280){clientInventory("take all",0,0,3);mc.player.closeContainer();mc.setScreen(null);}
        if(ticks==300){var pos=new net.minecraft.core.BlockPos(500,64,494);mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.phys.BlockHitResult(pos.getCenter(),net.minecraft.core.Direction.NORTH,pos,false));}
        if(ticks==319)serverInventory("reopen empty",0,0,3);
        if(ticks==320){clientInventory("reopen empty",0,0,3);mc.player.closeContainer();mc.setScreen(null);RealityMod.LOGGER.info("EXTERNAL_CONTAINER_CLIENT_PASS native chest render, real menu packets, pickup/split/quick-move/hotbar-swap, durable inventory and no reseed");}
        if(ticks==360){var visual=ClientBlueprintBlocks.visual(new net.minecraft.core.BlockPos(500,64,500));check(visual!=null&&visual.is(net.minecraft.world.level.block.Blocks.DIRT),"initial 1024 placed block visuals resolve");checkMesh("minecraft:block/dirt");shot("dirt");RealityMod.LOGGER.info("EXTERNAL_CANVAS_CLIENT first {}",ClientBlueprintBlocks.stats());}
        if(ticks==370)checkPixels(true);
        if(ticks==380)mc.getSingleplayerServer().execute(()->RealityMod.getInstance().getHolderBridge().ofLevel(mc.getSingleplayerServer().overworld()).set(com.reality.core.id.VariableId.parse("place:energy"),0));
        if(ticks==480){var visual=ClientBlueprintBlocks.visual(new net.minecraft.core.BlockPos(500,64,500));check(visual!=null&&visual.is(net.minecraft.world.level.block.Blocks.STONE),"world variable packet updates existing placed blocks");checkMesh("minecraft:block/stone");checkPixels(false);shot("stone");RealityMod.LOGGER.info("EXTERNAL_CANVAS_CLIENT_SMOKE_PASS 1024 blocks, variable packet, refresh, {}",ClientBlueprintBlocks.stats());if(!Boolean.getBoolean("reality.externalEditorSmoke")&&!ExternalShaderSmoke.enabled())mc.stop();}
        if(ExternalShaderSmoke.enabled()&&ticks>=500)ExternalShaderSmoke.tick(ticks-500);
        if(Boolean.getBoolean("reality.externalEditorSmoke")&&ticks>480)browserTick(mc);
    }
    private static void coldStart(net.minecraft.server.level.ServerPlayer player)throws Exception{
        var marker=Minecraft.getInstance().gameDirectory.toPath().resolve("cold-start.expect");
        var world=RealityMod.getInstance().getHolderBridge().ofLevel(player.level());var id=com.reality.core.id.VariableId.parse("coldqa:boots");
        if(java.nio.file.Files.exists(marker)){
            check(world.getRaw(id).orElse(-1)==1,"saved world-only world_load rule fires once on real process restart; actual="+world.getRaw(id));
            // Publishing derives the runtime UUID from the board; the canvas board ID
            // itself is not a rule identity accepted by the public toggle API.
            ExternalRuleService.setEnabled("Cold boot QA",false);java.nio.file.Files.delete(marker);
            RealityMod.LOGGER.info("COLD_START_WORLD_EVENT_PASS saved rule and world variable reloaded; real startup increments once without an online actor");
        }else{
            var document=com.google.gson.JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"coldqa:boots","domain":"world","initial":0}],"canvas":{"boards":[{"id":"cold-boot-qa","name":"Cold boot QA","scope":"world","nodes":[
                {"id":"root","type":"object","kind":"world","props":{}},
                {"id":"event","type":"function","ability":"world_event","parentId":"root","enabled":true,"params":{"worldEvent":"world_load","dimension":"minecraft:overworld"}},
                {"id":"out","type":"effect","effect":"add","target":"world","ref":"coldqa:boots","value":1}],"edges":[{"from":"root","to":"event","port":"next","mount":true},{"from":"event","to":"out","port":"next"}]}]}}}}
                """).getAsJsonObject();
            ExternalRuleService.publish(player,document,"cold-boot-qa");world.set(id,0);java.nio.file.Files.writeString(marker,"Expect 1 after next real restart");
            RealityMod.LOGGER.info("COLD_START_WORLD_EVENT_ARMED waiting for next actual process startup, not a service reload");
        }
    }
    private static void browserTick(Minecraft mc){
            var path=mc.gameDirectory.toPath();var done=path.resolve("browser-smoke.done");
            if(!bridgeOpening){bridgeOpening=true;try{java.nio.file.Files.deleteIfExists(done);}catch(Exception e){throw new IllegalStateException(e);}com.reality.neoforge.client.editor.ExternalEditorClient.open(false);}
            var uri=com.reality.neoforge.client.editor.ExternalEditorClient.sessionUri();
            if(uri!=null&&!bridgeWritten){bridgeWritten=true;try{java.nio.file.Files.writeString(path.resolve("browser-session.local"),uri.toString());}catch(Exception e){throw new IllegalStateException(e);}RealityMod.LOGGER.info("EXTERNAL_BROWSER_BRIDGE_READY");}
            if(java.nio.file.Files.exists(done)){
                try{java.nio.file.Files.deleteIfExists(path.resolve("browser-session.local"));check(java.nio.file.Files.readString(done).equals("PASS"),"browser smoke failed");}catch(java.io.IOException e){throw new IllegalStateException(e);}
                RealityMod.LOGGER.info("EXTERNAL_BROWSER_GAME_PASS");com.reality.neoforge.client.editor.ExternalEditorClient.close();mc.stop();
            }
            if(ticks>2700){try{java.nio.file.Files.deleteIfExists(path.resolve("browser-session.local"));}catch(Exception ignored){}throw new AssertionError("Browser QA timed out");}
    }
    private static int rangeTicks;private static boolean rangeDone;
    private static int blockEditorStage;private static long blockEditorDeadline;
    private static final net.minecraft.core.BlockPos BLOCK_EDITOR_POS=new net.minecraft.core.BlockPos(500,64,492);
    private static void blockEditorTick(Minecraft mc){
        var pos=BLOCK_EDITOR_POS;var own=com.reality.core.id.VariableId.parse("blockbrowser:own");var playerId=com.reality.core.id.VariableId.parse("blockbrowser:player");
        if(blockEditorStage==0){var item=BlueprintItem.definition(mc.player.getMainHandItem(),mc.level).orElse(null);if(item==null||item.placements().values().stream().noneMatch(b->b.initialValues().containsKey(own.toString()))||com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(playerId).orElse(-1)!=0)return;
            blockEditorStage=1;mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.phys.BlockHitResult(pos.below().getCenter(),net.minecraft.core.Direction.UP,pos.below(),false));
        }else if(blockEditorStage==1&&mc.level.getBlockEntity(pos) instanceof BlueprintBlockEntity block&&block.has(own)){blockEditorStage=2;RealityMod.LOGGER.info("EXTERNAL_BLOCK_EDITOR_PLACED real placement packet and chunk-owned variable");}
        else if(blockEditorStage==2&&mc.level.getBlockEntity(pos) instanceof BlueprintBlockEntity block&&block.get(own)==1&&com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(playerId).orElse(-1)==1){blockEditorStage=3;blockEditorDeadline=mc.level.getGameTime()+30;}
        else if(blockEditorStage==3){var block=(BlueprintBlockEntity)mc.level.getBlockEntity(pos);check(block.get(own)==1,"block world loop stays stable");if(mc.level.getGameTime()>=blockEditorDeadline){blockEditorStage=4;mc.getSingleplayerServer().execute(()->{var p=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");var d=BlueprintItem.definition(p.getMainHandItem(),p.level()).orElse(null);if(d!=null&&d.placements().values().stream().anyMatch(b->b.initialValues().containsKey(own.toString())))p.getInventory().setItem(p.getInventory().selected,net.minecraft.world.item.ItemStack.EMPTY);});}}
        else if(blockEditorStage==4&&mc.player.getMainHandItem().isEmpty()){blockEditorStage=5;blockEditorDeadline=mc.level.getGameTime()+8;mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.phys.BlockHitResult(pos.getCenter(),net.minecraft.core.Direction.NORTH,pos,false));}
        else if(blockEditorStage==5&&mc.level.getGameTime()>=blockEditorDeadline){check(com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(playerId).orElse(-1)==1,"first real click must not finish two-step combination");blockEditorStage=6;blockEditorDeadline=mc.level.getGameTime()+3;mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.phys.BlockHitResult(pos.getCenter(),net.minecraft.core.Direction.NORTH,pos,false));}
        else if(blockEditorStage==6&&mc.level.getGameTime()<blockEditorDeadline){check(com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(playerId).orElse(-1)==1,"combination completion must wait for authored delay");}
        else if(blockEditorStage==6&&com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(playerId).orElse(-1)==3){blockEditorStage=7;check(((BlueprintBlockEntity)mc.level.getBlockEntity(pos)).get(com.reality.core.id.VariableId.parse("blockbrowser:clock"))==1,"native block function timer ran only once");check(((BlueprintBlockEntity)mc.level.getBlockEntity(pos)).get(own)==1,"interaction does not invent a change event");RealityMod.LOGGER.info("EXTERNAL_BLOCK_EDITOR_BROWSER_GAME_PASS external audience/timer/combination/delay UI, actual placement/two separate use packets, deferred output, once clock, block sync and stable causal loop");}
    }
    private static int changeStage;private static long changeDeadline;
    private static int itemChangeStage;private static long itemChangeDeadline;private static boolean itemChangeSeedRemoved;
    private static void itemChangeEditorTick(Minecraft mc){
        var stack=mc.player.getMainHandItem();var definition=BlueprintItem.definition(stack,mc.level).orElse(null);
        if(definition==null||!definition.name().equals("物品连锁浏览器测试 · 背包 / 手持"))return;
        if(!itemChangeSeedRemoved&&definition.events().stream().noneMatch(p->p.changeWatch()!=null)){
            itemChangeSeedRemoved=true;var id=definition.id();mc.getSingleplayerServer().execute(()->{try{
                var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");
                for(int i=0;i<player.getInventory().getContainerSize();i++){var candidate=player.getInventory().getItem(i);if(BlueprintItem.id(candidate).filter(id::equals).isPresent())player.getInventory().setItem(i,net.minecraft.world.item.ItemStack.EMPTY);}
                RealityMod.LOGGER.info("EXTERNAL_ITEM_CHANGE_SEED_PREPARED definitions published; exact QA seed item removed before enabling watchers");
            }catch(Throwable error){failure=error;}});return;
        }
        double san=com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(com.reality.core.id.VariableId.parse("itemchangebrowser:san")).orElse(-1);
        var input=new BlueprintContext(stack,mc.level,mc.player);double x=input.variable(com.reality.core.variable.VariableDomain.ITEM,com.reality.core.id.VariableId.parse("itemchangebrowser:x")).orElse(-1);
        if(itemChangeStage==0&&san==48&&x==1){itemChangeStage=1;itemChangeDeadline=mc.level.getGameTime()+30;}
        else if(itemChangeStage==1){check(san==48&&x==1,"first item change chain remains stable");if(mc.level.getGameTime()>=itemChangeDeadline){itemChangeStage=2;RealityMod.LOGGER.info("EXTERNAL_ITEM_CHANGE_CLIENT_FIRST item and player packets settle after one chain");}}
        else if(itemChangeStage==2&&san==28&&x==2){itemChangeStage=3;itemChangeDeadline=mc.level.getGameTime()+30;}
        else if(itemChangeStage==3){check(san==28&&x==2,"second item change chain remains stable");if(mc.level.getGameTime()>=itemChangeDeadline){itemChangeStage=4;RealityMod.LOGGER.info("EXTERNAL_ITEM_CHANGE_BROWSER_GAME_PASS authored watches, item publication and generation, real player and item sync, stable loop and new root");}}
    }
    private static void changeEditorTick(Minecraft mc){
        var cache=com.reality.neoforge.client.state.ClientObserverStateCache.getInstance();double san=cache.getRaw(com.reality.core.id.VariableId.parse("changebrowser:san")).orElse(-1),x=cache.getRaw(com.reality.core.id.VariableId.parse("changebrowser:x")).orElse(-1);
        if(changeStage==0&&san==48&&x==1){changeStage=1;changeDeadline=mc.level.getGameTime()+30;}
        else if(changeStage==1){check(san==48&&x==1,"first change chain must remain stable");if(mc.level.getGameTime()>=changeDeadline){changeStage=2;RealityMod.LOGGER.info("EXTERNAL_CHANGE_CLIENT_FIRST real network values settle after one loop, stable idle ticks");}}
        else if(changeStage==2&&san==28&&x==2){changeStage=3;changeDeadline=mc.level.getGameTime()+30;}
        else if(changeStage==3){check(san==28&&x==2,"new change chain must remain stable");if(mc.level.getGameTime()>=changeDeadline){changeStage=4;RealityMod.LOGGER.info("EXTERNAL_CHANGE_BROWSER_GAME_PASS published circular rules, live variable writes, client packets, next independent root and stable idle");}}
    }
    private static boolean groundEditorDone;
    private static boolean equipmentEditorStarted,equipmentEditorDone;
    private static boolean potionEditorStarted,potionEditorDone,potionProjectileSeen;
    private static int statusEditorStage;
    private static int nativeStatusStage;
    private static void nativeStatusEditorTick(Minecraft mc){
        if(nativeStatusStage==5){sustainedEditorTick(mc);return;}var stack=mc.player.getMainHandItem();var definition=BlueprintItem.definition(stack,mc.level).orElse(null);
        if(definition==null||!definition.name().equals("原版状态浏览器测试 · 背包 / 手持"))return;
        var strength=net.minecraft.world.effect.MobEffects.DAMAGE_BOOST;var current=mc.player.getEffect(strength);
        boolean clearing=definition.events().stream().flatMap(p->p.nodes().stream()).anyMatch(n->n.effect()!=null&&n.effect().nativeStatus()!=null&&!n.effect().nativeStatus().enabled());
        if(nativeStatusStage==0&&!clearing){nativeStatusStage=1;mc.gameMode.useItem(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND);}
        else if(nativeStatusStage==1&&current!=null&&current.getAmplifier()==2){nativeStatusStage=2;RealityMod.LOGGER.info("EXTERNAL_NATIVE_STATUS_CLIENT_HIGH native packet strength III");}
        else if(nativeStatusStage==2&&current!=null&&current.getAmplifier()==0){nativeStatusStage=3;RealityMod.LOGGER.info("EXTERNAL_NATIVE_STATUS_CLIENT_WEAK native expiry restores strength I");}
        else if(nativeStatusStage==3&&clearing){nativeStatusStage=4;mc.gameMode.useItem(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND);}
        else if(nativeStatusStage==4&&current==null){check(mc.player.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED),"clear keeps unrelated speed effect");nativeStatusStage=5;RealityMod.LOGGER.info("EXTERNAL_NATIVE_STATUS_BROWSER_GAME_PASS real UI, native client use and status packets, high/weak expiry and selected-type clear");}
    }
    private static int sustainedEditorStage;private static long sustainedDeadline;
    private static void sustainedEditorTick(Minecraft mc){
        if(sustainedEditorStage==4)return;
        var ref=com.reality.core.creator.graph.StudioDataInput.variable(com.reality.core.variable.VariableDomain.PLAYER,"sustainbrowser:san");
        double value=ref.read(new BlueprintContext(net.minecraft.world.item.ItemStack.EMPTY,mc.level,mc.player,java.util.List.of(ref))).orElse(-1);
        var effect=mc.player.getEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST);
        if(sustainedEditorStage==0&&value==10&&effect!=null&&effect.getAmplifier()==1){sustainedEditorStage=1;sustainedDeadline=mc.level.getGameTime()+100;}
        else if(sustainedEditorStage==1&&mc.level.getGameTime()>=sustainedDeadline){check(effect!=null&&effect.getAmplifier()==1,"continuous rule outlives authored 80 tick status");sustainedEditorStage=2;RealityMod.LOGGER.info("EXTERNAL_SUSTAINED_CLIENT_ACTIVE published rule renews native effect beyond original duration");}
        else if(sustainedEditorStage==2&&value==50){check(effect!=null,"condition failure leaves remaining native effect");sustainedEditorStage=3;RealityMod.LOGGER.info("EXTERNAL_SUSTAINED_CLIENT_STOPPED no premature removal after condition changed");}
        else if(sustainedEditorStage==3&&effect==null){sustainedEditorStage=4;RealityMod.LOGGER.info("EXTERNAL_SUSTAINED_BROWSER_GAME_PASS live publication, variable condition, continued renewal and natural expiry without clearing");}
    }
    private static void statusEditorTick(Minecraft mc){
        if(statusEditorStage==4)return;
        var stack=mc.player.getMainHandItem();var definition=BlueprintItem.definition(stack,mc.level).orElse(null);
        if(definition==null||!definition.name().equals("临时状态浏览器测试 · 背包 / 手持"))return;
        var p=com.reality.core.id.VariableId.parse("statusbrowser:p");var w=com.reality.core.id.VariableId.parse("statusbrowser:w");var i=com.reality.core.id.VariableId.parse("statusbrowser:i");
        var context=new BlueprintContext(stack,mc.level,mc.player);double pv=context.variable(com.reality.core.variable.VariableDomain.PLAYER,p).orElse(-1),wv=context.variable(com.reality.core.variable.VariableDomain.WORLD,w).orElse(-1),iv=context.variable(com.reality.core.variable.VariableDomain.ITEM,i).orElse(-1);
        if(statusEditorStage==0&&pv==50&&wv==50&&iv==50){statusEditorStage=1;mc.gameMode.useItem(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND);}
        else if(statusEditorStage==1&&pv==60&&wv==60&&iv==60){
            check(com.reality.neoforge.client.render.item.BlueprintVisualProjection.project(stack,net.minecraft.world.item.ItemDisplayContext.GUI).is(net.minecraft.world.item.Items.BREAD),"client temporary values select bread");
            statusEditorStage=2;RealityMod.LOGGER.info("EXTERNAL_STATUS_CLIENT_ACTIVE player/world/item effective 60 and bread appearance");
        }else if(statusEditorStage==2&&pv==30&&wv==30&&iv==30){
            check(com.reality.neoforge.client.render.item.BlueprintVisualProjection.project(stack,net.minecraft.world.item.ItemDisplayContext.GUI).is(net.minecraft.world.item.Items.APPLE),"base edit changes form without destroying status");
            statusEditorStage=3;RealityMod.LOGGER.info("EXTERNAL_STATUS_CLIENT_BASE_EDIT base 20 plus temporary 10 yields effective 30 and apple");
        }else if(statusEditorStage==3&&pv==20&&wv==20&&iv==20){
            check(com.reality.neoforge.client.render.item.BlueprintVisualProjection.project(stack,net.minecraft.world.item.ItemDisplayContext.GUI).is(net.minecraft.world.item.Items.APPLE),"expired form remains native apple");
            statusEditorStage=4;RealityMod.LOGGER.info("EXTERNAL_STATUS_BROWSER_GAME_PASS actual client use, effective player/world/item synchronization, base edit, dependency cache invalidation and expiry");
        }
    }
    private static volatile java.util.UUID potionCloudId;
    private static void potionEditorTick(Minecraft mc){
        if(potionEditorDone)return;var hand=mc.player.getMainHandItem();var definition=BlueprintItem.definition(hand,mc.level).orElse(null);
        if(!potionEditorStarted&&definition!=null&&definition.name().equals("药剂浏览器测试 · 背包 / 手持")){
            var brew=definition.capabilities().potion();check(brew!=null&&brew.delivery().equals("lingering")&&brew.radius()==3&&brew.duration()==60&&brew.pulseTicks()==5,"browser potion capability synchronizes");
            potionEditorStarted=true;mc.player.setXRot(30);mc.gameMode.useItem(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if(!potionEditorStarted)return;
        for(var entity:mc.level.entitiesForRendering())if(entity instanceof net.minecraft.world.entity.projectile.ThrownPotion potion&&potion.getItem().is(net.minecraft.world.item.Items.LINGERING_POTION))potionProjectileSeen=true;
        if(potionCloudId==null)mc.getSingleplayerServer().execute(()->{try{
            for(var entity:mc.getSingleplayerServer().overworld().getAllEntities())if(entity instanceof net.minecraft.world.entity.AreaEffectCloud cloud){
                var item=BlueprintItem.definition(BlueprintPotionRuntime.payloadStack(cloud),cloud.level()).orElse(null);if(item!=null&&item.name().equals("药剂浏览器测试 · 背包 / 手持")){
                    check(cloud.getDuration()==60&&cloud.getRadius()==3,"actual cloud uses published timing and radius");potionCloudId=cloud.getUUID();
                }
            }
        }catch(Throwable error){failure=error;}});
        if(potionCloudId!=null&&potionProjectileSeen)for(var entity:mc.level.entitiesForRendering())if(entity.getUUID().equals(potionCloudId)&&entity instanceof net.minecraft.world.entity.AreaEffectCloud cloud){
            check(cloud.getRadius()==3,"client receives cloud radius");potionEditorDone=true;RealityMod.LOGGER.info("EXTERNAL_POTION_BROWSER_GAME_PASS authored UI, authenticated give, real client throw packet, native projectile flight/impact and cloud replication");break;
        }
    }
    private static void equipmentEditorTick(Minecraft mc){
        if(equipmentEditorDone)return;var hand=mc.player.getMainHandItem();var item=BlueprintItem.definition(hand,mc.level).orElse(null);
        if(!equipmentEditorStarted&&item!=null&&item.name().equals("装备浏览器测试 · 背包 / 手持")){
            equipmentEditorStarted=true;mc.getSingleplayerServer().execute(()->{try{
                var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");var stack=player.getMainHandItem();check(player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty(),"QA chest slot initially empty");
                check(player.getEquipmentSlotForItem(stack)==net.minecraft.world.entity.EquipmentSlot.CHEST,"native slot follows published equipment");stack.use(player.level(),player,net.minecraft.world.InteractionHand.MAIN_HAND);
            }catch(Throwable error){failure=error;}});
        }
        var worn=mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);var definition=BlueprintItem.definition(worn,mc.level).orElse(null);
        if(equipmentEditorStarted&&definition!=null&&definition.name().equals("装备浏览器测试 · 背包 / 手持")&&mc.player.getArmorValue()==8){
            check(mc.player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS)==2,"authored toughness synchronizes");equipmentEditorDone=true;
            RealityMod.LOGGER.info("EXTERNAL_EQUIPMENT_BROWSER_GAME_PASS real mounted UI fields, publish, server equip, client armor 8 and toughness 2");
        }
    }
    private static void groundEditorTick(Minecraft mc){
        if(groundEditorDone)return;var stack=mc.player.getMainHandItem();var item=BlueprintItem.definition(stack,mc.level).orElse(null);
        if(item==null||!item.name().equals("地面浏览器测试 · 背包 / 手持"))return;
        check(item.ground()!=null,"browser published independent ground graph");
        check(com.reality.neoforge.client.render.item.BlueprintVisualProjection.project(stack,net.minecraft.world.item.ItemDisplayContext.GUI).is(net.minecraft.world.item.Items.APPLE),"browser inventory appearance");
        check(com.reality.neoforge.client.render.item.BlueprintVisualProjection.project(stack,net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_RIGHT_HAND).is(net.minecraft.world.item.Items.CHEST),"browser independent hand appearance");
        check(com.reality.neoforge.client.render.item.BlueprintVisualProjection.project(stack,net.minecraft.world.item.ItemDisplayContext.GROUND).is(net.minecraft.world.item.Items.GLASS),"browser independent ground appearance");
        groundEditorDone=true;RealityMod.LOGGER.info("EXTERNAL_GROUND_BROWSER_GAME_PASS actual UI authored apple inventory, chest hand, glass ground; server compiled and client received both forms");
    }
    private static int globalDelayTicks;private static boolean globalDelayDone;private static long globalInitialRevision=-1;
    @SubscribeEvent public static void globalDelayTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        if(!Boolean.getBoolean("reality.externalGlobalDelaySmoke")||!ready||globalDelayDone)return;
        try{
            var server=event.getServer();
            if(globalInitialRevision<0){
                // Previous runs' explicit QA rules must not participate in this new fixture.
                for(var row:ExternalRuleService.rows())if(row.getAsJsonObject().get("name").getAsString().equals("全局延迟浏览器测试")&&row.getAsJsonObject().get("enabled").getAsBoolean())ExternalRuleService.setEnabled(row.getAsJsonObject().get("id").getAsString(),false);
                globalInitialRevision=ExternalRuleService.revision();return;
            }
            if(ExternalRuleService.revision()<=globalInitialRevision)return;
            boolean published=false;for(var row:ExternalRuleService.rows())if(row.getAsJsonObject().get("name").getAsString().equals("全局延迟浏览器测试")&&row.getAsJsonObject().get("enabled").getAsBoolean())published=true;
            if(!published)return;
            var actor=server.getPlayerList().getPlayerByName("CanvasQA");var bridge=RealityMod.getInstance().getHolderBridge();var player=bridge.ofPlayer(actor);var world=bridge.ofLevel(server.overworld());
            var p=com.reality.core.id.VariableId.parse("globaldelaybrowser:p");var w=com.reality.core.id.VariableId.parse("globaldelaybrowser:w");
            if(!player.has(p)||!world.has(w))return;
            globalDelayTicks++;
            if(globalDelayTicks==1){player.set(p,0);world.set(w,0);}
            if(globalDelayTicks==20||globalDelayTicks==40)server.overworld().setDayTime(server.overworld().getDayTime()+24000);
            if(globalDelayTicks==30)check(player.get(p)==0&&world.get(w)==0,"first real day alone does not complete ordered combination");
            if(globalDelayTicks==45)check(player.get(p)==0&&world.get(w)==0,"second day starts configured delay, not immediate output: player="+player.get(p)+", world="+world.get(w));
            if(globalDelayTicks==85){check(player.get(p)==1&&world.get(w)==1,"published rule outputs exactly once after real days and delay");globalDelayDone=true;RealityMod.LOGGER.info("EXTERNAL_GLOBAL_DELAY_BROWSER_GAME_PASS actual published rule, two native day changes, no early effect, one delayed player/world output");}
        }catch(Throwable error){failure=error;}
    }
    private static void rangeTick(Minecraft mc){
        if(rangeDone)return;
        mc.getSingleplayerServer().execute(()->{try{
            if(rangeDone)return;
            var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");var stack=player.getMainHandItem();
            var item=BlueprintItem.definition(stack,player.level()).orElse(null);if(item==null||!item.name().equals("范围浏览器测试"))return;
            rangeTicks++;var commands=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            if(rangeTicks==20)mc.getSingleplayerServer().getCommands().performPrefixedCommand(commands,"tp @s 500.5 64 500.5");
            if(rangeTicks==60)mc.getSingleplayerServer().getCommands().performPrefixedCommand(commands,"tp @s 500.5 66 490.5");
            if(rangeTicks==100){var holder=RealityMod.getInstance().getHolderBridge().ofItemStack(stack);
                check(holder.get(com.reality.core.id.VariableId.parse("rangebrowser:enter"))==1&&holder.get(com.reality.core.id.VariableId.parse("rangebrowser:leave"))==1&&holder.get(com.reality.core.id.VariableId.parse("rangebrowser:food"))==0,"real published spatial item crosses independently of eat");
                rangeDone=true;RealityMod.LOGGER.info("EXTERNAL_RANGE_BROWSER_GAME_PASS real UI publication, actual player movement, enter/leave once and no invented eating");}
        }catch(Throwable error){failure=error;}});
    }
    private static int diamonds(net.minecraft.world.item.ItemStack stack){return stack.is(net.minecraft.world.item.Items.DIAMOND)?stack.getCount():0;}
    private static void inventory(String stage,net.minecraft.world.entity.player.Player player,int box,int cursor,int own){
        var menu=player.containerMenu;check(menu instanceof net.minecraft.world.inventory.ChestMenu,stage+" menu still open: "+menu.containerId);
        int stored=0,held=0;for(int i=0;i<27;i++)stored+=diamonds(menu.getSlot(i).getItem());for(int i=0;i<player.getInventory().getContainerSize();i++)held+=diamonds(player.getInventory().getItem(i));
        check(stored==box&&diamonds(menu.getCarried())==cursor&&held==own,stage+" chest="+stored+", cursor="+menu.getCarried()+", own="+held+", menu="+menu.containerId);
    }
    private static void clientInventory(String stage,int box,int cursor,int own){inventory("client "+stage,Minecraft.getInstance().player,box,cursor,own);}
    private static void serverInventory(String stage,int box,int cursor,int own){
        var server=Minecraft.getInstance().getSingleplayerServer();server.execute(()->{try{
            var player=server.getPlayerList().getPlayerByName("CanvasQA");inventory("server "+stage,player,box,cursor,own);
            var block=(BlueprintBlockEntity)player.level().getBlockEntity(new net.minecraft.core.BlockPos(500,64,494));
            // Read independently of the runtime cache: prediction alone cannot pass this test.
            var store=new com.reality.common.container.CanvasContainerStore(RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir());
            var snapshot=store.find(block.existingContainerInstance()).orElseThrow();
            int durable=snapshot.inventories().stream().flatMap(i->i.items().stream()).filter(i->i.itemId().equals("minecraft:diamond")).mapToInt(com.reality.core.container.ContainerItem::count).sum();
            check(durable==box,"durable "+stage+" expected="+box+", actual="+durable);
            RealityMod.LOGGER.info("EXTERNAL_CONTAINER_TRANSACTION_PASS {} box={}, cursor={}, own={}, durable={}",stage,box,cursor,own,durable);
        }catch(Throwable error){failure=error;}});
    }
    private static void click(int slot,int button,net.minecraft.world.inventory.ClickType type){var mc=Minecraft.getInstance();mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,slot,button,type,mc.player);}
    private static void shot(String name){var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,"canvas-"+name+".png",mc.getMainRenderTarget(),message->{});}
    private static void checkMesh(String expected){
        var mc=Minecraft.getInstance();var pos=new net.minecraft.core.BlockPos(500,64,500);var state=mc.level.getBlockState(pos);var model=mc.getBlockRenderer().getBlockModel(state);
        var data=model.getModelData(mc.level,pos,state,net.neoforged.neoforge.client.model.data.ModelData.EMPTY);
        var quads=model.getQuads(state,net.minecraft.core.Direction.NORTH,net.minecraft.util.RandomSource.create(1),data,net.minecraft.client.renderer.RenderType.solid());
        var textures=quads.stream().map(q->q.getSprite().contents().name().toString()).toList();
        var front=new net.minecraft.core.BlockPos(500,64,496);
        RealityMod.LOGGER.info("EXTERNAL_CANVAS_MESH model={}, override={}, sprites={}, actualWorkerFront={}, route={}, frontState={}, frontVisual={}, pendingRefresh={}",model.getClass().getName(),data.get(com.reality.neoforge.client.render.block.RealityVisualBakedModelWrapper.OVERRIDDEN_STATE),textures,com.reality.neoforge.client.render.block.RealityVisualBakedModelWrapper.qaSprite(front),com.reality.neoforge.client.render.block.RealityVisualBakedModelWrapper.qaData(front),mc.level.getBlockState(front),ClientBlueprintBlocks.visual(front),com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().getQueueSize());
        check(textures.contains(expected),"actual baked quads use "+expected);
        check(expected.equals(com.reality.neoforge.client.render.block.RealityVisualBakedModelWrapper.qaSprite(new net.minecraft.core.BlockPos(500,64,496))),"actual terrain worker used "+expected);
    }
    private static void checkPixels(boolean dirt){
        if(Boolean.getBoolean("reality.externalShaderSmoke")){ExternalShaderSmoke.requireShaders();return;}
        try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            long red=0,green=0,blue=0,count=0;
            // Fixed QA camera, default shaders and framebuffer-relative front-face sample; not an FPS benchmark.
            for(int x=image.getWidth()/10;x<image.getWidth()/3;x++)for(int y=image.getHeight()*46/100;y<image.getHeight()*51/100;y++){
                int pixel=image.getPixelRGBA(x,y);red+=pixel&255;green+=(pixel>>>8)&255;blue+=(pixel>>>16)&255;count++;
            }
            RealityMod.LOGGER.info("EXTERNAL_CANVAS_PIXELS dirt={}, rgb={},{},{}",dirt,red/count,green/count,blue/count);
            check(dirt?red-green>10*count:Math.abs(red-green)<8*count,"rendered terrain pixels match "+(dirt?"dirt":"stone"));
        }
    }
    private static void check(boolean result,String reason){if(!result)throw new AssertionError(reason);}
}
