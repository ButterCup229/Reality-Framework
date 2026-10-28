package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.player.ExternalPlayerViewGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.peek.*;
import com.reality.neoforge.client.render.block.ClientBlueprintBlocks;
import com.reality.neoforge.client.render.item.ClientBlueprintView;
import com.reality.neoforge.client.resource.*;
import com.reality.neoforge.client.state.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Fixed two-process, cold-cache and load QA. Opt-in, isolated directories, excluded from the JAR. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ExternalScaleSmoke {
    private static final int PORT=59173,SETTLE=100,SAMPLE=120;
    private static final BlockPos FIRST=new BlockPos(488,64,497);
    private static final VariableId VIEW=VariableId.parse("scaleqa:view");
    private static final String[] SCENES={"empty","native100","configured100","native1000","configured1000","native32mobs","configured32mobs","peek1000","route1","route2","peek-off"};
    private static int stage=-1,ticks,total,guestTicks;private static boolean started,guestConnected,assetDrawn;
    private static volatile boolean ready;private static volatile Throwable failure;
    private static Path guestRoot;private static Process guestProcess;
    private static ItemStack blockSource;private static UUID mobBlueprint;
    private static final List<Double> frames=new ArrayList<>();private static long lastFrame,assetReloads,builtAt,uploadsAt;
    private static int[] firstPose;private static boolean animated;
    public static boolean enabled(){return Boolean.getBoolean("reality.externalScaleSmoke");}
    private static boolean guest(){return Boolean.getBoolean("reality.externalScaleGuestSmoke");}
    public static void tick(Minecraft mc){
        if(failure!=null)throw new AssertionError("Scale QA server failure",failure);
        if(stage==-3){if(guestProcess!=null&&!guestProcess.isAlive()){check(guestProcess.exitValue()==0,"guest exited cleanly");mc.stop();}else if(++ticks>200)throw new AssertionError("Guest did not stop");return;}
        if(guestProcess!=null&&!guestProcess.isAlive())throw new AssertionError("QA guest exited early; see "+guestRoot.resolve("launch.log"));
        if(++total>9000)throw new AssertionError("Scale QA timeout stage="+stage);
        mc.options.pauseOnLostFocus=false;mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);mc.options.bobView().set(false);
        if(!started){started=true;server(()->setup(mc));return;}
        if(!ready||mc.getOverlay()!=null)return;
        mc.player.setYRot(0);mc.player.setXRot(10);
        try{
            if(stage==-1){
                var second=mc.getSingleplayerServer().getPlayerList().getPlayerByName("ClosureGuest");if(second==null)return;
                stage=-2;server(()->assets(second));return;
            }
            if(stage==-2){
                if(!Files.exists(guestRoot.resolve("assets.ready")))return;
                RealityMod.LOGGER.info("P4_SECOND_CLIENT_ASSETS_PASS {}",Files.readString(guestRoot.resolve("assets.ready")));
                stage=Integer.getInteger("reality.externalScaleFrom",0);check(stage==0||stage==6,"QA resume starts at baseline or paired entity/peek comparison");prepare();return;
            }
            ticks++;
            if(stage>=8&&stage<=9&&ticks<=SETTLE+SAMPLE){
                double x=500.5+Math.sin(ticks*Math.PI*4/(SETTLE+SAMPLE))*3;
                mc.player.setPos(x,64,490.5);if(ticks%5==0)server(()->player().connection.teleport(x,64,490.5,0,10));
            }
            if(ticks==SETTLE){frames.clear();lastFrame=0;assetReloads=ClientPublishedItemAssets.reloads();builtAt=peekCount("builtSections");uploadsAt=peekCount("regionBuilds");}
            if(ticks<SETTLE+SAMPLE)return;
            if(stage==2){
                check(Blocks.STONE.equals(ClientBlueprintBlocks.visual(FIRST).getBlock()),"host sees own stone state");
                check(Files.exists(guestRoot.resolve("view.ready")),"guest sees different state on same block");
                RealityMod.LOGGER.info("TWO_REAL_CLIENT_VIEWS_PASS same position; A stone, B diamond; separate actual processes");
            }
            report(mc);
            if(stage==7){
                check(peekCount("builtSections")==builtAt&&peekCount("regionBuilds")==uploadsAt,"static peek does not recompile/reupload");
                if(Boolean.getBoolean("reality.sodiumCompletionMulti")){
                    check(PublishedPeek.active()&&peekBlock(FIRST)==Blocks.DIAMOND_BLOCK,"host alternate view is diamond");
                    check(ClientBlueprintBlocks.visual(FIRST).is(Blocks.STONE),"host main view remains stone");
                    check(Files.exists(guestRoot.resolve("peek.ready")),"guest alternate view simultaneously rendered independently");
                    RealityMod.LOGGER.info("TWO_REAL_CLIENT_PEEK_PASS A main=stone peek=diamond; B main=diamond peek=stone; separate GPU scenes");
                }
            }
            if(stage==9){check(peekCount("bytes")<256L*1024*1024,"peek cache within configured memory budget");}
            check(ClientPublishedItemAssets.reloads()==assetReloads,"steady scene never reloads asset packs");
            if(++stage==SCENES.length){Files.writeString(guestRoot.resolve("done.signal"),"PASS");RealityMod.LOGGER.info("EXTERNAL_SCALE_PASS fixed two-client baseline/native/configured 100/1000 blocks, 32 mobs, peek stationary/repeated route; server p95 < 50 ms");stage=-3;ticks=0;return;}
            prepare();
        }catch(Exception error){throw new AssertionError(error);}
    }
    private static void setup(Minecraft mc)throws Exception{
        var p=player();for(var row:ExternalRuleService.rows())ExternalRuleService.setEnabled(row.getAsJsonObject().get("id").getAsString(),false);
        p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4).withSuppressedOutput(),"gamerule doMobSpawning false");
        p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4).withSuppressedOutput(),"gamerule doDaylightCycle false");
        p.connection.teleport(500.5,64,490.5,0,10);
        // Loopback only: no LAN advertisement and no externally reachable offline test server.
        mc.getSingleplayerServer().setUsesAuthentication(false);
        mc.getSingleplayerServer().getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"),PORT);
        guestRoot=Files.createTempDirectory(mc.gameDirectory.toPath().toAbsolutePath().getParent(),"run-scale-guest-");
        for(String dir:List.of("mods","config","shaderpacks")){
            Files.createDirectories(guestRoot.resolve(dir));var source=mc.gameDirectory.toPath().resolve(dir);
            if(Files.isDirectory(source))try(var files=Files.list(source)){for(var file:files.filter(Files::isRegularFile).toList())Files.copy(file,guestRoot.resolve(dir).resolve(file.getFileName()));}
        }
        Files.copy(mc.gameDirectory.toPath().resolve("options.txt"),guestRoot.resolve("options.txt"));
        // The empty guest directory deliberately has no reality/cache or client authoring data.
        var args=new ArrayList<String>();args.add(Path.of(System.getProperty("java.home"),"bin","java.exe").toString());
        args.addAll(ManagementFactory.getRuntimeMXBean().getInputArguments());args.addAll(List.of("-Dreality.externalCanvasSmoke=false","-Dreality.externalScaleSmoke=false","-Dreality.externalScaleGuestSmoke=true","-cp",System.getProperty("java.class.path"),"net.neoforged.devlaunch.Main"));
        var program=mc.gameDirectory.toPath().resolve("../build/moddev/externalCanvasSmokeRunProgramArgs.txt").normalize();
        var lines=Files.readAllLines(program,java.nio.charset.Charset.forName(System.getProperty("native.encoding","GBK"))).stream().map(String::strip).filter(s->!s.isEmpty()&&!s.startsWith("#")).map(s->s.replace("\\\\","\\")).toList();
        for(String line:lines)args.add(line.equals("CanvasQA")?"ClosureGuest":line.startsWith("\"")&&line.endsWith("\"")?line.substring(1,line.length()-1):line);
        // Expanded dev classpaths can exceed Windows' process command-line limit.
        var arguments=guestRoot.resolve("launch-arguments.txt");
        Files.writeString(arguments,args.subList(1,args.size()).stream().map(a->"\""+a.replace("\\","\\\\").replace("\"","\\\"")+"\"").collect(java.util.stream.Collectors.joining("\n")),java.nio.charset.Charset.forName(System.getProperty("native.encoding","GBK")));
        guestProcess=new ProcessBuilder(args.getFirst(),"@"+arguments).directory(guestRoot.toFile()).redirectErrorStream(true).redirectOutput(guestRoot.resolve("launch.log").toFile()).start();
        Runtime.getRuntime().addShutdownHook(new Thread(()->{if(guestProcess!=null&&guestProcess.isAlive())guestProcess.destroy();},"QA guest cleanup"));
        RealityMod.LOGGER.info("SCALE_QA_SETTINGS 1280x720 distance={} shader={} guestCap=30 hostCap=260 settleTicks={} sampleTicks={} guestDir={}; PASS limits fixed: server p95<50ms; static builds/uploads=0; resource reloads=0; cache<=256MiB",mc.options.renderDistance().get(),net.neoforged.fml.ModList.get().isLoaded("iris"),SETTLE,SAMPLE,guestRoot);
    }
    private static void assets(net.minecraft.server.level.ServerPlayer g)throws Exception{
        var p=player();g.setGameMode(GameType.CREATIVE);g.connection.teleport(500.5,64,490.5,0,10);
        var model=ExternalModelAssetSmoke.document();ExternalContentDelivery.give(p,model,"mesh-item");var held=p.getMainHandItem().copy();
        check(!g.hasPermissions(2),"ordinary guest receives assets without creator permission");
        boolean denied=false;try{ExternalContentDelivery.publish(g,model,"mesh-item");}catch(IllegalStateException expected){denied=true;}check(denied,"ordinary player cannot publish creator content");
        var product=ExternalContentDelivery.publish(p,model,"mesh-entity");spawnMob(EntityType.PIG,UUID.fromString(product.get("id").getAsString()),502,64,497);
        ExternalContentDelivery.give(p,model,"mesh-block");var stack=p.getMainHandItem();place(new BlockPos(499,65,495),stack);
        var layered=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"assets\":[],\"canvas\":{\"boards\":[{\"id\":\"layered\",\"name\":\"Cold-cache wool\",\"nodes\":[{\"id\":\"root\",\"type\":\"object\",\"kind\":\"entity\",\"props\":{\"appearance\":\"minecraft:sheep\",\"layerTexture_wool\":\"green\"}}],\"edges\":[]}]}}}}").getAsJsonObject();
        addTexture(layered,"green",64,32,0xff00ff00);var wool=ExternalContentDelivery.publish(p,layered,"layered");spawnMob(EntityType.SHEEP,UUID.fromString(wool.get("id").getAsString()),501,64,495);
        var players=ExternalPlayerViewGameTests.document();addTexture(players,"blue-skin",64,64,0xff0000ff);
        var board=players.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"skin\",\"type\":\"effect\",\"effect\":\"appearance\",\"skinSource\":\"custom\",\"textureAsset\":\"blue-skin\",\"skinModel\":\"slim\",\"target\":\"target\",\"range\":\"loaded\",\"requireSight\":false}"));board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"observer\",\"to\":\"skin\",\"port\":\"yes\"}"));ExternalRuleService.publish(p,players,"player-view-qa");
        var bridge=RealityMod.getInstance().getHolderBridge();bridge.ofPlayer(g).set(VariableId.parse("playerviewqa:sight"),1);bridge.ofPlayer(p).set(VariableId.parse("playerviewqa:san"),20);
        p.connection.teleport(498.5,64,496.5,180,0);g.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,held);g.containerMenu.broadcastChanges();
    }
    private static void prepare(){ticks=0;frames.clear();server(()->{
        var p=player();p.connection.teleport(500.5,64,490.5,0,10);if(stage<8||stage==10){p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);p.containerMenu.broadcastChanges();}
        if(stage<=6){
            for(var row:ExternalRuleService.rows())ExternalRuleService.setEnabled(row.getAsJsonObject().get("id").getAsString(),false);
            for(var e:p.serverLevel().getEntities((Entity)null,new net.minecraft.world.phys.AABB(480,63,480,540,100,540),e->!(e instanceof net.minecraft.world.entity.player.Player)))e.discard();
            for(var pos:BlockPos.betweenClosed(487,64,494,526,67,537))p.serverLevel().setBlock(pos,Blocks.AIR.defaultBlockState(),3);
            int count=stage==0?0:stage<=2?100:1000;boolean custom=stage==2||stage==4||stage==6||stage==10;
            if(blockSource==null){ExternalContentDelivery.give(p,blockDocument(),"scale-block");blockSource=p.getMainHandItem().copy();p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);p.containerMenu.broadcastChanges();}
            var bridge=RealityMod.getInstance().getHolderBridge();bridge.ofPlayer(p).set(VIEW,0);var g=p.server.getPlayerList().getPlayerByName("ClosureGuest");check(g!=null,"second real client remains connected");bridge.ofPlayer(g).set(VIEW,1);
            for(int i=0;i<count;i++){var pos=FIRST.offset(i%32,0,i/32);if(custom)place(pos,blockSource);else p.serverLevel().setBlock(pos,Blocks.STONE.defaultBlockState(),3);}
            if(stage==5||stage==6){
                if(mobBlueprint==null){var d=blockDocument();var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();b.addProperty("id","scale-mob");b.getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("kind","entity");b.getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("appearance","minecraft:pig");b.getAsJsonArray("nodes").get(2).getAsJsonObject().addProperty("kind","entity");b.getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("props").addProperty("appearance","minecraft:cow");mobBlueprint=UUID.fromString(ExternalContentDelivery.publish(p,d,"scale-mob").get("id").getAsString());}
                for(int i=0;i<32;i++)spawnMob(EntityType.PIG,stage==6?mobBlueprint:null,489+(i%8)*4,65,499+(i/8)*4);
            }
        }
        if(stage==7){
            ExternalContentDelivery.give(p,peekDocument(),"scale-lens");
            if(Boolean.getBoolean("reality.sodiumCompletionMulti")){
                var doc=peekDocument();var b=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
                b.addProperty("id","scale-guest-lens");b.getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonArray("peekOverrides").get(0).getAsJsonObject().addProperty("value",0);
                ExternalContentDelivery.give(p,doc,"scale-guest-lens");var g=p.server.getPlayerList().getPlayerByName("ClosureGuest");
                g.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,p.getMainHandItem().copy());g.containerMenu.broadcastChanges();ExternalContentDelivery.give(p,peekDocument(),"scale-lens");
            }
        }
        RealityMod.LOGGER.info("SCALE_SCENE_BEGIN {}",SCENES[stage]);
    });}
    private static void report(Minecraft mc){
        double[] times=Arrays.stream(mc.getSingleplayerServer().getTickTimesNanos()).mapToDouble(x->x/1_000_000d).sorted().toArray();double[] samples=frames.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        double p95=percentile(times,.95);check(samples.length>30,"enough rendered frame samples");check(p95<50,"steady server tick p95 below 50 ms in "+SCENES[stage]);
        var connection=mc.getConnection().getConnection();long heap=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        RealityMod.LOGGER.info("SCALE_RESULT scene={} frames={} frameIntervalMedianMs={} frameIntervalP95Ms={} serverMedianMs={} serverP95Ms={} heapMiB={} receivedPacketsPerSecond={} sentPacketsPerSecond={} assetsReloadDelta={} peekBuildDelta={} peekUploadDelta={} blockStats={} peek={}",SCENES[stage],samples.length,percentile(samples,.5),percentile(samples,.95),percentile(times,.5),p95,heap/1048576,connection.getAverageReceivedPackets(),connection.getAverageSentPackets(),ClientPublishedItemAssets.reloads()-assetReloads,peekCount("builtSections")-builtAt,peekCount("regionBuilds")-uploadsAt,ClientBlueprintBlocks.stats(),PeekRenderer.status());
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Pre event){if(enabled()&&stage>=0&&ticks>=SETTLE){long now=System.nanoTime();if(lastFrame!=0)frames.add((now-lastFrame)/1_000_000d);lastFrame=now;}}
    @SubscribeEvent public static void guestTick(ClientTickEvent.Post event){
        if(!guest())return;var mc=Minecraft.getInstance();check(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().startsWith("run-scale-guest-"),"isolated guest directory");mc.options.pauseOnLostFocus=false;mc.options.hideGui=false;mc.options.enableVsync().set(false);mc.options.framerateLimit().set(30);mc.options.bobView().set(false);
        if(++guestTicks>9000)throw new AssertionError("Guest QA timeout");
        if(guestConnected&&mc.screen instanceof DisconnectedScreen)throw new AssertionError("QA guest disconnected; inspect its connection log");
        if(!guestConnected&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){guestConnected=true;ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString("127.0.0.1:"+PORT),new ServerData("Isolated local QA","127.0.0.1:"+PORT,ServerData.Type.LAN),false,null);}
        if(mc.player==null||mc.level==null||mc.getOverlay()!=null)return;mc.player.setYRot(0);mc.player.setXRot(10);
        try{
            var root=mc.gameDirectory.toPath();if(Files.exists(root.resolve("done.signal"))){RealityMod.LOGGER.info("SCALE_GUEST_PASS");mc.stop();return;}
            var state=ClientBlueprintBlocks.visual(FIRST);if(state!=null&&state.is(Blocks.DIAMOND_BLOCK)&&!Files.exists(root.resolve("view.ready")))Files.writeString(root.resolve("view.ready"),"A different observer sees diamond at "+FIRST);
            if(Boolean.getBoolean("reality.sodiumCompletionMulti")&&PublishedPeek.active()&&peekBlock(FIRST)==Blocks.STONE
                    &&state!=null&&state.is(Blocks.DIAMOND_BLOCK)&&peekFrames()>10&&!Files.exists(root.resolve("peek.ready"))){
                Files.writeString(root.resolve("peek.ready"),"guest main diamond; alternate stone; rendered frames="+peekFrames());
                Screenshot.grab(mc.gameDirectory,"guest-peek-isolation.png",mc.getMainRenderTarget(),m->{});
                RealityMod.LOGGER.info("SCALE_GUEST_PEEK_PASS main diamond; alternate stone; actual frames={}",peekFrames());
            }
            if(!assetDrawn){
                var view=ClientBlueprintView.resolve(mc.player.getMainHandItem()).orElse(null);if(view!=null&&ClientPublishedItemAssets.model(view.visualAsset()) instanceof PublishedMeshBakedModel mesh){int[] pose=mesh.getQuads(null,null,net.minecraft.util.RandomSource.create()).getFirst().getVertices();if(firstPose==null)firstPose=pose.clone();else animated|=!Arrays.equals(firstPose,pose);}
            }
        }catch(Exception e){throw new AssertionError(e);}
    }
    @SubscribeEvent public static void guestDraw(RenderGuiEvent.Post event){
        if(!guest()||assetDrawn||!animated)return;var mc=Minecraft.getInstance();if(mc.player==null||mc.getOverlay()!=null||!ClientPublishedItemAssets.idle())return;
        var view=ClientBlueprintView.resolve(mc.player.getMainHandItem()).orElse(null);if(view==null||!(ClientPublishedItemAssets.model(view.visualAsset()) instanceof PublishedMeshBakedModel mesh))return;
        boolean entity=false,layer=false,skin=false;
        for(var target:mc.level.entitiesForRendering()){
            var projection=ClientEntityProjectionCache.get(target);if(projection!=null){entity|=ClientPublishedItemAssets.model(projection.visualAsset()) instanceof PublishedMeshBakedModel;if(projection.visual()!=null)layer|=projection.visual().layerTextures().values().stream().anyMatch(a->ClientPublishedEntityTextures.texture(a)!=null);}
            skin|=ClientPlayerViewCache.get(target).stream().anyMatch(e->e.kind().equals("skin")&&e.skinAsset()!=null&&ClientPublishedEntityTextures.texture(e.skinAsset())!=null);
        }
        if(!entity||!layer||!skin||ClientBlueprintBlocks.visual(new BlockPos(499,65,495))==null)return;
        check(!mesh.getQuads(null,null,net.minecraft.util.RandomSource.create()).getFirst().getSprite().contents().name().toString().contains("missingno"),"guest atlas registered real mesh material");
        var gui=event.getGuiGraphics();gui.fill(10,10,150,140,0xff202020);gui.pose().pushPose();gui.pose().translate(35,35,0);gui.pose().scale(6,6,6);gui.renderItem(mc.player.getMainHandItem(),0,0);gui.pose().popPose();gui.flush();
        try(var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
            int red=0,green=0,blue=0;for(int y=0;y<pixels.getHeight();y++)for(int x=0;x<pixels.getWidth();x++){int c=pixels.getPixelRGBA(x,y),r=c&255,g=c>>8&255,b=c>>16&255;if(x<450&&y<420&&r>120&&g<70&&b<70)red++;if(g>100&&r<60&&b<60)green++;if(b>100&&r<60&&g<60)blue++;}
            if(red<100||green<20||blue<20)return;Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));pixels.writeToFile(mc.gameDirectory.toPath().resolve("screenshots/cold-assets.png"));
            String result="cold cache -> actual server transfers -> animated red mesh item/block/entity, green wool layer and blue custom player skin; GPU red="+red+" green="+green+" blue="+blue;
            Files.writeString(mc.gameDirectory.toPath().resolve("assets.ready"),result);RealityMod.LOGGER.info("SCALE_GUEST_ASSETS_PASS {}",result);assetDrawn=true;
        }catch(Exception e){throw new AssertionError(e);}
    }
    private static JsonObject blockDocument(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"scaleqa:view","domain":"player","initial":0}],"canvas":{"boards":[{"id":"scale-block","name":"Scale block","nodes":[
        {"id":"root","type":"object","kind":"block","props":{"appearance":"minecraft:stone"}},
        {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"observer","ref":"scaleqa:view","op":">","right":"number","value":0}]},
        {"id":"changed","type":"object","kind":"block","props":{"appearance":"minecraft:diamond_block"}}],"edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"changed","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    private static JsonObject peekDocument(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"scaleqa:view","domain":"player","initial":0}],"canvas":{"boards":[{"id":"scale-lens","name":"Scale lens","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:spyglass"}},
        {"id":"peek","type":"function","ability":"peek","enabled":true,"parentId":"root","params":{},"peekOverrides":[{"source":"observer","ref":"scaleqa:view","value":1}]}],"edges":[{"from":"root","to":"peek","port":"next","mount":true}]}]}}}}
        """).getAsJsonObject();}
    private static void addTexture(JsonObject doc,String id,int width,int height,int rgb)throws Exception{
        var image=new java.awt.image.BufferedImage(width,height,java.awt.image.BufferedImage.TYPE_INT_ARGB);for(int y=0;y<height;y++)for(int x=0;x<width;x++)image.setRGB(x,y,rgb);var bytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"PNG",bytes);
        var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");if(!studio.has("assets"))studio.add("assets",new JsonArray());var asset=new JsonObject();asset.addProperty("id",id);asset.addProperty("kind","texture");asset.addProperty("name",id+".png");asset.addProperty("data","data:image/png;base64,"+Base64.getEncoder().encodeToString(bytes.toByteArray()));studio.getAsJsonArray("assets").add(asset);
    }
    private static void place(BlockPos pos,ItemStack stack){var level=player().serverLevel();var item=BlueprintItem.definition(stack,level).orElseThrow();level.setBlock(pos,BlueprintBlocks.BLOCK.get().defaultBlockState(),3);((BlueprintBlockEntity)level.getBlockEntity(pos)).initialize(item,item.placements().values().iterator().next(),stack);level.sendBlockUpdated(pos,level.getBlockState(pos),level.getBlockState(pos),3);}
    private static void spawnMob(EntityType<? extends Mob> type,UUID blueprint,double x,double y,double z){var level=player().serverLevel();var mob=type.create(level);mob.setNoAi(true);mob.setNoGravity(true);mob.setPos(x,y,z);if(blueprint!=null)mob.getPersistentData().putUUID(com.reality.neoforge.entity.BlueprintEntityRuntime.ID,blueprint);level.addFreshEntity(mob);}
    private static long peekCount(String field){try{var f=PeekRenderer.class.getDeclaredField("terrain");f.setAccessible(true);var terrain=f.get(null);var v=terrain.getClass().getDeclaredField(field);v.setAccessible(true);return v.getLong(terrain);}catch(Exception e){throw new AssertionError(e);}}
    private static long peekFrames(){try{var f=PeekRenderer.class.getDeclaredField("renderedFrames");f.setAccessible(true);return f.getLong(null);}catch(Exception e){throw new AssertionError(e);}}
    private static net.minecraft.world.level.block.Block peekBlock(BlockPos pos){try{var f=PublishedPeek.class.getDeclaredField("blockSnapshot");f.setAccessible(true);var state=(net.minecraft.world.level.block.state.BlockState)((Map<?,?>)f.get(null)).get(pos);return state==null?null:state.getBlock();}catch(Exception e){throw new AssertionError(e);}}
    private static double percentile(double[] sorted,double percent){return sorted.length==0?0:sorted[Math.min(sorted.length-1,(int)(sorted.length*percent))];}
    private static net.minecraft.server.level.ServerPlayer player(){return Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");}
    private interface Work{void run()throws Exception;}
    private static void server(Work work){ready=false;Minecraft.getInstance().getSingleplayerServer().execute(()->{try{work.run();ready=true;}catch(Throwable error){failure=error;}});}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private ExternalScaleSmoke(){}
}
