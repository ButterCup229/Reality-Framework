package com.reality.neoforge.creator.render;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.render.block.ClientBlueprintBlocks;
import com.reality.neoforge.client.state.ClientBlueprintWorldValues;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Opt-in real client input/packet/terrain reproduction; excluded from distributable JARs. */
@EventBusSubscriber(modid="reality", value=Dist.CLIENT)
public final class WorldBlockSwitchClientSmoke {
    private static final BlockPos POS = new BlockPos(500,64,496);
    private static final VariableId VALUE = VariableId.parse("switchqa:rebirth");
    private static final VariableId PLAYER_VALUE = VariableId.parse("grantqa:restriction");
    private static boolean opened, setup, finished;
    private static volatile boolean ready;
    private static volatile Throwable failure;
    private static int ticks, failures, readyTicks;
    private static UUID placedItem;
    private static CompletableFuture<Snapshot> read;
    private static final String[] NAMES = {"placement", "unbound-right", "item-grant-world-zero", "right-air-one", "right-air-two", "shift-air-one", "shift-air-zero", "right-block-one", "shift-block-zero", "middle-pick", "grant-missing-target", "grant-actor", "grant-actor-preserve"};
    private static final Double[] EXPECTED = {null,null,0d,1d,2d,1d,0d,1d,0d,0d,0d,0d,0d};
    private record Snapshot(Double value, Double playerValue, String visual, String hand) {}

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("reality.worldBlockSwitchSmoke") || finished) return;
        var mc=Minecraft.getInstance();
        try {
            if (!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-world-block-switch-smoke")) throw new AssertionError("Unsafe QA directory");
            mc.options.pauseOnLostFocus=false;
            mc.options.framerateLimit().set(60);
            mc.options.renderDistance().set(6);
            if (!opened && mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen && mc.getOverlay()==null) {
                opened=true; mc.createWorldOpenFlows().openWorld("WorldSwitchQA",()->{throw new AssertionError("QA world missing");});
            }
            if (mc.player==null || mc.level==null) return;
            if (failure!=null) throw new AssertionError("Server setup failed",failure);
            if (!setup) {
                setup=true;
                mc.getSingleplayerServer().execute(()->{try{setup(actor(mc));ready=true;}catch(Throwable error){failure=error;}});
            }
            if (!ready) return;
            // Server setup completes before the teleport/chunk/inventory packets reach the client.
            // Reusing the QA world must not aim from the previous run's saved camera position.
            if (++readyTicks<=40) return;
            if (ticks==0) {
                if (mc.player.position().distanceTo(new Vec3(500.5,64,493))>0.25
                        || !mc.level.getBlockState(POS.below()).is(net.minecraft.world.level.block.Blocks.STONE)
                        || BlueprintItem.id(mc.player.getMainHandItem()).filter(placedItem::equals).isEmpty()) {
                    if (readyTicks>200) throw new AssertionError("QA setup packets did not settle");
                    return;
                }
            }
            int stage=ticks/90, phase=ticks++%90;
            if (stage>=NAMES.length) {
                RealityMod.LOGGER.info("WORLD_BLOCK_SWITCH_CLIENT_{} failures={} {}", failures==0?"PASS":"FAIL",failures,ClientBlueprintBlocks.stats());
                finished=true;mc.options.keyShift.setDown(false);mc.stop();return;
            }
            if (phase==0) {
                mc.setScreen(null);
                mc.options.keyShift.setDown(stage==5||stage==6||stage==8);
                aim(mc,stage==0?new Vec3(500.5,64,496.5):stage>=7&&stage<=9?new Vec3(500.5,64.5,496):new Vec3(500.5,80,496.5));
                if(stage==1||stage==2||stage==3||stage==10||stage==11)mc.getSingleplayerServer().execute(()->{try{
                    ExternalContentDelivery.give(actor(mc),document(),stage==2?"grant-world":stage==10?"grant-target":stage==11?"grant-actor":"controller");
                }catch(Throwable error){failure=error;}});
                if(stage==12)mc.getSingleplayerServer().execute(()->{try{
                    ExternalVariableService.execute(actor(mc),document(),JsonParser.parseString("{\"operation\":\"set\",\"variable\":\"grantqa:restriction\",\"value\":2}").getAsJsonObject());
                }catch(Throwable error){failure=error;}});
            }
            if (phase<=20) aim(mc,stage==0?new Vec3(500.5,64,496.5):stage>=7&&stage<=9?new Vec3(500.5,64.5,496):new Vec3(500.5,80,496.5));
            if (phase==20) {
                var expectedHit=stage==0?POS.below():stage>=7&&stage<=9?POS:null;
                if (expectedHit!=null && (!(mc.hitResult instanceof BlockHitResult hit)
                        || hit.getType()!=HitResult.Type.BLOCK || !hit.getBlockPos().equals(expectedHit)))
                    throw new AssertionError("QA input aimed at wrong block: stage="+NAMES[stage]+" hit="+mc.hitResult+" expected="+expectedHit);
                if (expectedHit==null && mc.hitResult.getType()!=HitResult.Type.MISS)
                    throw new AssertionError("QA air input has unexpected target: stage="+NAMES[stage]+" hit="+mc.hitResult);
                RealityMod.LOGGER.info("WORLD_BLOCK_SWITCH_INPUT stage={} hit={} shift={} item={}",NAMES[stage],mc.hitResult.getType(),mc.player.isShiftKeyDown(),mc.player.getMainHandItem());
                KeyMapping.click((stage==9?mc.options.keyPickItem:mc.options.keyUse).getKey());
            }
            if (phase==45) {
                read=mc.getSingleplayerServer().submit(()->{
                    var player=actor(mc);
                    var values=ExternalVariableService.execute(player,document(),new JsonObject()).getAsJsonObject("world");
                    var block=player.level().getBlockEntity(POS);
                    String visual=block instanceof BlueprintBlockEntity b?b.resolve(player).appearance():"missing";
                    var playerValue=RealityMod.getInstance().getHolderBridge().ofPlayer(player).getRaw(PLAYER_VALUE);
                    return new Snapshot(values.has(VALUE.toString())?values.get(VALUE.toString()).getAsDouble():null,playerValue.isPresent()?playerValue.getAsDouble():null,visual,BlueprintItem.id(player.getMainHandItem()).map(UUID::toString).orElse("none"));
                });
                aim(mc,new Vec3(500.5,64.5,496));
            }
            if (phase==60) {
                if (!read.isDone()) throw new AssertionError("Server inspection timed out");
                var server=read.join();
                var client=ClientBlueprintWorldValues.snapshot().get(VALUE.toString());
                var visual=ClientBlueprintBlocks.visual(POS);
                String expectedVisual=EXPECTED[stage]!=null&&EXPECTED[stage]>=1?"minecraft:dirt":"minecraft:white_concrete";
                String actualVisual=visual==null?"missing":net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(visual.getBlock()).toString();
                boolean ok=Objects.equals(server.value,EXPECTED[stage])&&Objects.equals(client,EXPECTED[stage])&&expectedVisual.equals(server.visual)&&expectedVisual.equals(actualVisual);
                Double expectedPlayer=stage==11?Double.valueOf(4):stage==12?Double.valueOf(2):null;
                ok&=Objects.equals(server.playerValue,expectedPlayer);
                if(stage==9)ok&=server.hand.equals(placedItem.toString())&&BlueprintItem.id(mc.player.getMainHandItem()).filter(placedItem::equals).isPresent();
                if(!ok)failures++;
                RealityMod.LOGGER.info("WORLD_BLOCK_SWITCH_RESULT stage={} ok={} expected={} server={} client={} player={} serverVisual={} clientVisual={} mesh={} hand={}",NAMES[stage],ok,EXPECTED[stage],server.value,client,server.playerValue,server.visual,actualVisual,mesh(mc),server.hand);
                if (stage==0 && !ok) throw new AssertionError("QA placement did not succeed; later block tests cannot run");
                mc.player.displayClientMessage(Component.literal("QA "+NAMES[stage]+" | world="+server.value+" | player="+server.playerValue+" | "+actualVisual+" | "+(ok?"PASS":"FAIL")),true);
            }
            if (phase==70) Screenshot.grab(mc.gameDirectory,"world-switch-"+NAMES[stage]+".png",mc.getMainRenderTarget(),m->{});
        } catch(Throwable error) {
            finished=true;mc.options.keyShift.setDown(false);RealityMod.LOGGER.error("WORLD_BLOCK_SWITCH_CLIENT_FAIL",error);mc.stop();
        }
    }

    private static ServerPlayer actor(Minecraft mc) { return mc.getSingleplayerServer().getPlayerList().getPlayerByName("WorldSwitchQA"); }
    private static void aim(Minecraft mc,Vec3 at) {
        var delta=at.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z))));
    }
    private static List<String> mesh(Minecraft mc) {
        var state=mc.level.getBlockState(POS);var model=mc.getBlockRenderer().getBlockModel(state);
        var data=model.getModelData(mc.level,POS,state,net.neoforged.neoforge.client.model.data.ModelData.EMPTY);
        return model.getQuads(state,Direction.NORTH,net.minecraft.util.RandomSource.create(1),data,net.minecraft.client.renderer.RenderType.solid()).stream().map(q->q.getSprite().contents().name().toString()).distinct().toList();
    }
    private static void setup(ServerPlayer player) {
        var server=player.getServer();server.getPlayerList().op(player.getGameProfile());player.setGameMode(GameType.CREATIVE);
        player.getInventory().clearContent();com.reality.neoforge.network.NeoForgeNetworkHandler.sendCreatorPermission(player,true);
        var commands=player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        for(var command:List.of("fill 492 63 488 508 63 504 stone","fill 492 64 488 508 72 504 air","time set noon","weather clear","gamerule doMobSpawning false","tp @s 500.5 64 493.0 0 25"))server.getCommands().performPrefixedCommand(commands,command);
        ExternalVariableService.execute(player,document(),JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
        ExternalVariableService.execute(player,document(),JsonParser.parseString("{\"operation\":\"remove\",\"variable\":\"switchqa:rebirth\"}").getAsJsonObject());
        ExternalVariableService.execute(player,document(),JsonParser.parseString("{\"operation\":\"remove\",\"variable\":\"grantqa:restriction\"}").getAsJsonObject());
        ExternalContentDelivery.give(player,document(),"concrete");
        placedItem=BlueprintItem.id(player.getMainHandItem()).orElseThrow();
    }
    private static JsonObject document() {
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"switchqa:rebirth","name":"重生次数","domain":"world","initial":0}],"canvas":{"boards":[
          {"id":"concrete","name":"白色混凝土","values":{},"nodes":[
            {"id":"held","type":"object","kind":"item","props":{"appearance":"minecraft:white_concrete"}},
            {"id":"place","type":"function","ability":"place","parentId":"held","enabled":true,"params":{}},
            {"id":"block","type":"object","kind":"block","props":{"appearance":"minecraft:white_concrete"}},
            {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"world","ref":"switchqa:rebirth","op":">=","right":"number","value":1}]},
            {"id":"dirt","type":"object","kind":"block","props":{"appearance":"minecraft:dirt"}},
            {"id":"empty","type":"check","mode":"all","priority":20,"conditions":[],"draftChildren":[{"id":"blank"}]},
            {"id":"model","type":"function","ability":"model","parentId":"block","enabled":true,"params":{"inventory":"","held":"$inherit","ground":"$inherit"}},
            {"id":"texture","type":"function","ability":"texture","parentId":"dirt","enabled":true,"params":{"inventory":"","held":"$inherit","ground":"$inherit"}}
          ],"edges":[
            {"from":"held","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"},
            {"from":"block","to":"check","port":"next"},{"from":"check","to":"dirt","port":"yes"},{"from":"block","to":"empty","port":"next"},
            {"from":"block","to":"model","port":"next","mount":true},{"from":"dirt","to":"texture","port":"next","mount":true}
          ]},
          {"id":"controller","name":"重生次数切换","values":{},"nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:dirt"}},
            {"id":"right","type":"function","ability":"use","parentId":"root","enabled":true,"params":{}},
            {"id":"shift","type":"function","ability":"sneak_use","parentId":"root","enabled":true,"params":{}},
            {"id":"add","type":"effect","effect":"add","target":"world","ref":"switchqa:rebirth","value":1},
            {"id":"subtract","type":"effect","effect":"add","target":"world","ref":"switchqa:rebirth","value":-1}
          ],"edges":[
            {"from":"root","to":"right","port":"next","mount":true},{"from":"root","to":"shift","port":"next","mount":true},
            {"from":"right","to":"add","port":"next"},{"from":"shift","to":"subtract","port":"next"}
          ]}]}}}}
          """).getAsJsonObject();
        var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");
        studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"grantqa:restriction\",\"name\":\"R1规则（食用限制）\",\"domain\":\"player\",\"initial\":0}"));
        for(String target:List.of("world","actor","target"))studio.getAsJsonObject("canvas").getAsJsonArray("boards").add(JsonParser.parseString("""
          {"id":"grant-%s","name":"主角使用 %s","values":{},"nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:dirt"}},
            {"id":"right","type":"function","ability":"use","parentId":"root","enabled":true,"params":{}},
            {"id":"out","name":"效果卡","type":"effect","effect":"grant","target":"%s","ref":"%s","value":%s,"temporary":false}
          ],"edges":[{"from":"root","to":"right","port":"next","mount":true},{"from":"right","to":"out","port":"next"}]}
          """.formatted(target,target,target,target.equals("world")?VALUE:PLAYER_VALUE,target.equals("world")?0:4)));
        return doc;
    }
}
