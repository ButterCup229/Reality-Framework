package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in two-process loopback pressure probe. No production client, saves or external server. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class BuildingPressureSmoke {
    private static final int PORT=59184;
    // The legacy fixture uses a world variable; never republish it as a player variable.
    private static final VariableId YEAR=VariableId.parse(Boolean.getBoolean("reality.sodiumCompletionPressure")?"pressure:player_year":"pressure:year");
    private static final String[] LABELS={"baseline","five_cards_idle","local_edit","five_card_switches","settled","warm_switches","rapid_switches","recovered"};
    private static final boolean SHIP=System.getProperty("reality.shipStressData")!=null;
    private static final boolean DISTINCT=Boolean.getBoolean("reality.sodiumCompletionPressure");
    private static boolean finishing;
    private static BlockPos witness=new BlockPos(90,104,0);
    private static final List<Double> frames=new ArrayList<>(),ticks=new ArrayList<>();
    private static long lastFrame,tickStart,stageStart,startedAt;private static int stage=-1,serverSteps;private static boolean opened,setup,connected,finished;private static volatile boolean sampling;
    private static volatile boolean prepared;private static volatile Throwable failure;private static volatile int active=-1;
    private static JsonObject doc;private static String id,editCard="base";private static Path guestDir;private static Process guest;private static CompletableFuture<Boolean> poll;
    private static boolean host(){return Boolean.getBoolean("reality.buildingStressSmoke");}
    private static int waitTicks;
    private static boolean guest(){return Boolean.getBoolean("reality.buildingStressGuest");}
    @SubscribeEvent public static void frame(RenderFrameEvent.Pre e){if((host()||guest())&&sampling){long now=System.nanoTime();if(lastFrame!=0)frames.add((now-lastFrame)/1e6);lastFrame=now;}}
    @SubscribeEvent public static void pre(ServerTickEvent.Pre e){if(host()){tickStart=System.nanoTime();if(setup)try{
        for(var viewer:e.getServer().getPlayerList().getPlayers())if(viewer.getGameProfile().getName().equals("BuildingQA")||viewer.getGameProfile().getName().equals("BuildingGuest"))holdFlight(viewer);
        if(sampling)for(var viewer:e.getServer().getPlayerList().getPlayers())checkLocation(viewer.level().dimension().location().toString(),viewer.getY(),viewer.getGameProfile().getName());
    }catch(Throwable error){failure=error;}}}
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST) public static void post(ServerTickEvent.Post e){if(!host()||!setup)return;
        try{var p=player();if(p==null)return;serverSteps++;
            if(sampling&&active==2&&serverSteps%5==0){var changes=new HashMap<BlockPos,BuildingScene.Cell>();var cell=new BuildingScene.Cell(serverSteps/5%2==0?"minecraft:gold_block":"minecraft:stone");for(int x=88;x<92;x++)for(int y=94;y<98;y++)for(int z=0;z<4;z++)changes.put(new BlockPos(x,y,z),cell);BuildingSceneService.recordCells(p,changes);}
            if(sampling&&(active==3||active==5||active==6)&&serverSteps%(active==6?10:100)==0)setYear(p,(serverSteps/(active==6?10:100))%5);
        }catch(Throwable error){failure=error;}finally{synchronized(ticks){if(sampling)ticks.add((System.nanoTime()-tickStart)/1e6);}}
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){if((!host()&&!guest())||finished)return;var mc=Minecraft.getInstance();
        try{if(startedAt==0)startedAt=System.nanoTime();if(System.nanoTime()-startedAt>600_000_000_000L)throw new AssertionError("pressure probe timeout");
            if(finishing){if(!guest.isAlive()){if(guest.exitValue()!=0)throw new AssertionError("Guest exit failed");finished=true;mc.stop();}return;}
            String directory=mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString();if(!directory.equals("run-building-scene-smoke")&&!directory.startsWith("run-building-pressure-guest-"))throw new AssertionError("Pressure runner outside isolated directory");
            if(mc.player==null&&++waitTicks%200==0){RealityMod.LOGGER.info("BUILDING_PRESSURE_WAIT screen={} children={}",mc.screen==null?null:mc.screen.getClass().getName(),mc.screen==null?List.of():mc.screen.children().stream().filter(child->child instanceof net.minecraft.client.gui.components.AbstractWidget).map(child->((net.minecraft.client.gui.components.AbstractWidget)child).getMessage().getString()).toList());Screenshot.grab(mc.gameDirectory,"pressure-wait.png",mc.getMainRenderTarget(),m->{});}
            mc.options.pauseOnLostFocus=false;mc.options.enableVsync().set(false);mc.options.framerateLimit().set(60);mc.options.renderDistance().set(8);mc.options.bobView().set(false);
            if(SHIP&&mc.screen!=null&&mc.screen.getClass().getName().equals("com.yuushya.gui.CheckScreen")){mc.screen.children().stream().filter(child->child instanceof net.minecraft.client.gui.components.Button button&&button.getMessage().getString().equals("继续")).map(child->(net.minecraft.client.gui.components.Button)child).findFirst().orElseThrow().onPress();return;}
            if(SHIP&&mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen){mc.screen.children().stream().filter(child->child instanceof net.minecraft.client.gui.components.Button button&&button.getMessage().getString().equals("我知道我在做什么！")).map(child->(net.minecraft.client.gui.components.Button)child).findFirst().orElseThrow().onPress();return;}
            if(guest()){guestTick(mc);return;}
            if(!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-building-scene-smoke"))throw new AssertionError("not isolated");
            if(!opened&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){opened=true;mc.createWorldOpenFlows().openWorld(SHIP?"PressureShipQA-flight-20261019":"PressureQA-20261018",()->{throw new AssertionError("isolated world missing");});}
            if(mc.player==null||mc.level==null)return;if(failure!=null)throw new AssertionError("server pressure failed",failure);
            holdClientFlight(mc);
            if(!setup){setup=true;mc.getSingleplayerServer().execute(()->{try{prepare(mc);}catch(Throwable error){failure=error;}});return;}
            if(!prepared)return;if(guest!=null&&!guest.isAlive())throw new AssertionError("guest exited");mc.setScreen(null);mc.player.setYRot(0);mc.player.setXRot(10);mc.player.getAbilities().flying=true;
            if(stage==-1){if(poll==null)poll=mc.getSingleplayerServer().submit(()->mc.getSingleplayerServer().getPlayerList().getPlayerByName("BuildingGuest")!=null);if(!poll.isDone())return;boolean online=poll.join();poll=null;if(!online)return;next(mc);return;}
            if(!sampling){
                if(poll==null)poll=mc.getSingleplayerServer().submit(()->{try{return ready();}catch(Exception error){throw new CompletionException(error);}});if(!poll.isDone())return;boolean ready=poll.join();poll=null;if(!ready){stageStart=System.nanoTime();return;}
                if(System.nanoTime()-stageStart<5_000_000_000L)return;checkVisible(mc,"host",stage);sampling=true;lastFrame=0;frames.clear();synchronized(ticks){ticks.clear();}stageStart=System.nanoTime();signal("sample:"+stage);return;
            }
            if(System.nanoTime()-stageStart<(stage==3||stage==5?30_000_000_000L:stage==6?15_000_000_000L:8_000_000_000L))return;
            sampling=false;stats("host_frames",stage,frames);synchronized(ticks){stats("server_tick_body",stage,new ArrayList<>(ticks));}
            Screenshot.grab(mc.gameDirectory,"building-pressure-"+stage+".png",mc.getMainRenderTarget(),m->{});signal("end:"+stage);
            RealityMod.LOGGER.info("BUILDING_PRESSURE_CACHE role=host stage={} state={} apply={}",LABELS[stage],com.reality.neoforge.client.buildingcache.ClientBuildingCache.diagnostics(),com.reality.neoforge.client.buildingcache.ClientBuildingCache.applyDiagnostics());
            if(stage==7){finishing=true;active=-1;signal("done");RealityMod.LOGGER.info("BUILDING_PRESSURE_HOST_PASS fixture={} five states, loopback guest; both renderers share this physical GPU",SHIP?"actual-ship":"synthetic-180x45x80");return;}
            next(mc);
        }catch(Throwable error){finished=true;RealityMod.LOGGER.error("BUILDING_PRESSURE_FAIL",error);if(guest!=null)guest.destroy();mc.stop();}
    }
    private static void next(Minecraft mc)throws Exception{stage++;active=-1;stageStart=System.nanoTime();signal("prepare:"+stage);mc.getSingleplayerServer().execute(()->{try{
        var p=player();var g=mc.getSingleplayerServer().getPlayerList().getPlayerByName("BuildingGuest");checkLocation(p.level().dimension().location().toString(),p.getY(),"host before stage");for(var viewer:List.of(p,g)){holdFlight(viewer);viewer.getInventory().clearContent();viewer.teleportTo(p.serverLevel(),SHIP?(viewer==p?45:70):(viewer==p?75:105),112,-35,Set.of(),0,10);holdFlight(viewer);}
        if(stage==1){BuildingSceneService.execute(p,request("publish"),doc);setYear(p,0);}
        if(stage==2)BuildingSceneService.execute(p,request("record"),doc);
        if(stage==3){BuildingSceneService.execute(p,request("stop"),null);setYear(p,1);}
        if(stage==4)setYear(p,4);
        if(stage>=5)setYear(p,0);
        serverSteps=0;active=stage;
    }catch(Throwable error){failure=error;}});}
    @SuppressWarnings("unchecked") private static boolean ready()throws Exception{
        if(active!=stage)return false;var p=player();var response=BuildingSceneService.execute(p,request("read"),null);if(response.has("upload")||stage==0&&response.get("savePending").getAsBoolean())return false;
        var field=BuildingSceneService.class.getDeclaredField("views");field.setAccessible(true);for(var v:((Map<?,?>)field.get(null)).values()){var pending=v.getClass().getDeclaredField("pending");pending.setAccessible(true);if(!((Set<?>)pending.get(v)).isEmpty())return false;}return true;
    }
    private static JsonObject request(String op)throws Exception{var r=new JsonObject();r.addProperty("operation",op);r.addProperty("sceneId",id);r.addProperty("cardId",op.equals("record")?editCard:"base");var f=BuildingSceneService.class.getDeclaredField("store");f.setAccessible(true);var store=(BuildingSceneStore)f.get(null);var row=store.get(id);r.addProperty("expectedRevision",row==null?0:row.revision());return r;}
    private static ServerPlayer player(){return Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayerByName("BuildingQA");}
    private static void setYear(ServerPlayer p,int year){var bridge=RealityMod.getInstance().getHolderBridge();if(!DISTINCT){bridge.ofLevel(p.level()).set(YEAR,year);return;}bridge.ofPlayer(p).set(YEAR,year);var g=p.server.getPlayerList().getPlayerByName("BuildingGuest");if(g!=null)bridge.ofPlayer(g).set(YEAR,(year+1)%5);}
    private static void prepare(Minecraft mc)throws Exception{
        var p=player();var server=mc.getSingleplayerServer();server.getPlayerList().op(p.getGameProfile());holdFlight(p);var mod=RealityMod.getInstance();
        if(SHIP){var orbit=server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,net.minecraft.resources.ResourceLocation.parse("ad_astra:earth_orbit")));if(orbit==null)throw new AssertionError("Missing cloned ship dimension");p.teleportTo(orbit,60,112,-35,Set.of(),0,10);}
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,80,0),new BuildingScene.Pos(179,124,79));var phases=new ArrayList<BuildingScene.Phase>();var checks=new ArrayList<BuildingScene.Check>();var links=new ArrayList<BuildingScene.Link>();
        for(int i=1;i<5;i++){String phase=UUID.randomUUID().toString(),check=UUID.randomUUID().toString();phases.add(new BuildingScene.Phase(phase,"船舱"+i,i,"all",List.of(),box,true));checks.add(new BuildingScene.Check(check,"年"+i,i,"all",List.of(new BuildingScene.Condition("world",YEAR.toString(),"==",i))));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),"root",check));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),check,phase));}
        id=UUID.randomUUID().toString();var cfg=new BuildingScene.Config(id,"隔离飞船压测","minecraft:overworld",box,0,phases,new BuildingScene.Flow(checks,links),true);
        var air=new BuildingScene.Cell("minecraft:air");var original=new HashMap<String,BuildingScene.Cell>();var cells=new HashMap<String,BuildingScene.Cell>();
        for(int x=0;x<180;x++)for(int y=0;y<45;y++)for(int z=0;z<80;z++){String key=x+","+(80+y)+","+z;original.put(key,air);cells.put(key,x==0||x==179||z==0&&(x%12<3||y%8<2)||z==79||y%8==0||y==44||x%30==0&&z%16>2?new BuildingScene.Cell("minecraft:stone"):air);}
        var data=BuildingScene.Recording.empty(cfg).capture("base",original,cells).markInitialized("base");int index=0;for(var phase:phases){var material=new BuildingScene.Cell(new String[]{"minecraft:white_concrete","minecraft:glass","minecraft:iron_block","minecraft:gray_concrete"}[index++]);cells.replaceAll((k,v)->v.equals(air)?air:material);data=data.capture(phase.id(),original,cells).markInitialized(phase.id());}
        if(DISTINCT){
            var mapped=checks.stream().map(c->new BuildingScene.Check(c.id(),c.name(),c.priority(),c.mode(),c.conditions().stream().map(q->new BuildingScene.Condition("player",q.variable(),q.op(),q.value())).toList())).toList();
            cfg=new BuildingScene.Config(id,cfg.name(),cfg.dimension(),box,0,phases,new BuildingScene.Flow(mapped,links),true);
            data=data.configure(cfg);
        }
        if(SHIP){id=BuildingShipFixtureSmoke.SOURCE_ID;data=BuildingShipFixtureSmoke.load(id,p.level().dimension().location().toString(),YEAR.toString(),"world");cfg=data.config();editCard=cfg.phases().getFirst().id();var variants=new ArrayList<Map<String,BuildingScene.Cell>>(data.states().values());final var ship=data;
            witness=ship.original().entrySet().stream().filter(entry->!entry.getValue().block().equals("minecraft:air")&&variants.stream().allMatch(map->map.containsKey(entry.getKey())&&!map.get(entry.getKey()).block().equals("minecraft:air"))).map(entry->BuildingScene.Pos.parse(entry.getKey())).min(Comparator.comparingInt(pos->Math.abs(pos.x()-60)+Math.abs(pos.y()-104)+Math.abs(pos.z()+8))).map(pos->new BlockPos(pos.x(),pos.y(),pos.z())).orElseThrow(()->new AssertionError("Ship states have no common visible probe"));
            RealityMod.LOGGER.info("SHIP_FIXTURE_PROBE {}",witness);
        }
        if(!SHIP)BuildingSceneService.start(server,mc.gameDirectory.toPath().resolve("pressure-data-"+UUID.randomUUID()));var f=BuildingSceneService.class.getDeclaredField("store");f.setAccessible(true);var store=(BuildingSceneStore)f.get(null);store.record(data,store.get(id)==null?0:store.get(id).revision());
        doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"pressure:year\",\"domain\":\"world\",\"name\":\"压测年\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(cfg));
        if(DISTINCT){var variable=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(0).getAsJsonObject();variable.addProperty("domain","player");variable.addProperty("id",YEAR.toString());}
        ExternalVariableService.execute(p,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());setYear(p,0);
        // Restarting the isolated service cleared its watch registry. Leave the region before
        // returning in stage zero so the host receives real ChunkWatchEvent.Sent events again.
        p.getAbilities().flying=true;p.onUpdateAbilities();p.teleportTo(p.serverLevel(),4096,112,-4096,Set.of(),0,10);
        server.setUsesAuthentication(false);server.getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"),PORT);startGuest(mc);prepared=true;
    }
    private static void signal(String text)throws Exception{Files.writeString(guestDir.resolve("stage.txt"),text);}
    private static void startGuest(Minecraft mc)throws Exception{
        guestDir=Files.createTempDirectory(mc.gameDirectory.toPath().toAbsolutePath(),"run-building-pressure-guest-");var args=new ArrayList<String>();args.add(Path.of(System.getProperty("java.home"),"bin","java.exe").toString());args.addAll(ManagementFactory.getRuntimeMXBean().getInputArguments());args.addAll(List.of("-Xmx2G","-Dreality.buildingStressSmoke=false","-Dreality.buildingStressGuest=true","-cp",System.getProperty("java.class.path"),"net.neoforged.devlaunch.Main"));
        var charset=java.nio.charset.Charset.forName(System.getProperty("native.encoding","GBK"));var program=mc.gameDirectory.toPath().resolve("../build/moddev/buildingSceneSmokeRunProgramArgs.txt").normalize();for(String line:Files.readAllLines(program,charset)){line=line.strip();if(line.isEmpty()||line.startsWith("#"))continue;line=line.replace("\\\\","\\");if(line.startsWith("\"")&&line.endsWith("\""))line=line.substring(1,line.length()-1);args.add(line.equals("BuildingQA")?"BuildingGuest":line);}
        Files.copy(mc.gameDirectory.toPath().resolve("options.txt"),guestDir.resolve("options.txt"));
        Files.createDirectories(guestDir.resolve("mods"));try(var files=Files.list(mc.gameDirectory.toPath().resolve("mods"))){for(var file:files.filter(Files::isRegularFile).toList())Files.copy(file,guestDir.resolve("mods").resolve(file.getFileName()));}
        Files.writeString(guestDir.resolve("probe.txt"),witness.getX()+","+witness.getY()+","+witness.getZ());
        var arguments=guestDir.resolve("launch-arguments.txt");Files.writeString(arguments,args.subList(1,args.size()).stream().map(a->"\""+a.replace("\\","\\\\").replace("\"","\\\"")+"\"").collect(java.util.stream.Collectors.joining("\n")),charset);guest=new ProcessBuilder(args.getFirst(),"@"+arguments).directory(guestDir.toFile()).redirectErrorStream(true).redirectOutput(guestDir.resolve("launch.log").toFile()).start();Runtime.getRuntime().addShutdownHook(new Thread(()->{if(guest!=null&&guest.isAlive())guest.destroy();}));RealityMod.LOGGER.info("BUILDING_PRESSURE_SETTINGS 1100x700 cap=60 distance=8 guest={} no shaders; same GPU",guestDir);
    }
    private static String lastSignal="";
    private static void guestTick(Minecraft mc)throws Exception{
        if(mc.player!=null)holdClientFlight(mc);
        if(!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().startsWith("run-building-pressure-guest-"))throw new AssertionError("guest not isolated");
        if(!connected&&mc.screen instanceof TitleScreen&&mc.getOverlay()==null){connected=true;ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString("127.0.0.1:"+PORT),new ServerData("建筑隔离测试","127.0.0.1:"+PORT,ServerData.Type.LAN),false,null);}
        if(mc.player==null)return;if(SHIP&&lastSignal.isEmpty()){var xyz=Files.readString(mc.gameDirectory.toPath().resolve("probe.txt")).split(",");witness=new BlockPos(Integer.parseInt(xyz[0]),Integer.parseInt(xyz[1]),Integer.parseInt(xyz[2]));}mc.setScreen(null);mc.player.setYRot(0);mc.player.setXRot(10);mc.player.getAbilities().flying=true;var signal=mc.gameDirectory.toPath().resolve("stage.txt");if(!Files.exists(signal))return;String text=Files.readString(signal);if(text.isBlank()||text.equals(lastSignal))return;
        if(sampling){sampling=false;stats("guest_frames",stage,frames);RealityMod.LOGGER.info("BUILDING_PRESSURE_CACHE role=guest stage={} state={} apply={}",LABELS[stage],com.reality.neoforge.client.buildingcache.ClientBuildingCache.diagnostics(),com.reality.neoforge.client.buildingcache.ClientBuildingCache.applyDiagnostics());Screenshot.grab(mc.gameDirectory,"building-pressure-guest-"+stage+".png",mc.getMainRenderTarget(),m->{});}lastSignal=text;
        if(text.startsWith("sample:")){stage=Integer.parseInt(text.substring(7));checkVisible(mc,"guest",stage);frames.clear();lastFrame=0;sampling=true;}
        if(text.equals("done")){finished=true;RealityMod.LOGGER.info("BUILDING_PRESSURE_GUEST_PASS");mc.stop();}
    }
    private static void holdFlight(ServerPlayer viewer){
        if(!viewer.isCreative())viewer.setGameMode(GameType.CREATIVE);
        boolean changed=!viewer.getAbilities().flying||!viewer.getAbilities().mayfly;
        viewer.getAbilities().mayfly=true;viewer.getAbilities().flying=true;
        viewer.setNoGravity(true);viewer.fallDistance=0;viewer.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        if(changed)viewer.onUpdateAbilities();
    }
    private static void holdClientFlight(Minecraft mc){
        if(mc.player.getAbilities().mayfly&&!mc.player.getAbilities().flying){mc.player.getAbilities().flying=true;mc.player.onUpdateAbilities();}
        mc.player.setNoGravity(true);mc.player.fallDistance=0;mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
    }
    private static void checkLocation(String dimension,double y,String role){
        String expected=SHIP?"ad_astra:earth_orbit":"minecraft:overworld";
        if(!dimension.equals(expected)||Math.abs(y-112)>2)throw new AssertionError(role+" left benchmark location: dimension="+dimension+" y="+y+" expected="+expected+" at y=112");
    }
    private static void checkVisible(Minecraft mc,String role,int stage){checkLocation(mc.level.dimension().location().toString(),mc.player.getY(),role);var state=mc.level.getBlockState(witness);RealityMod.LOGGER.info("BUILDING_PRESSURE_VISIBLE role={} stage={} dimension={} position={} block={}",role,LABELS[stage],mc.level.dimension().location(),mc.player.position(),state);if(stage>0&&state.isAir())throw new AssertionError(role+" has no rendered building; invalid performance sample");
        if(DISTINCT&&stage==4){
            var expected=role.equals("host")?Blocks.GRAY_CONCRETE:Blocks.STONE;if(!state.is(expected))throw new AssertionError("Distinct building view wrong: "+role+" "+state);
            var mesh=com.reality.neoforge.compat.sodium.SodiumMainWorld.section(net.minecraft.core.SectionPos.of(witness));if(!mesh.built()||mesh.busy())throw new AssertionError("Distinct building mesh not ready: "+mesh);
            RealityMod.LOGGER.info("BUILDING_PRESSURE_DISTINCT_VIEWS_PASS role={} state={} actualSodium={}",role,state,mesh);
        }
    }
    private static void stats(String role,int stage,List<Double> samples){if(samples.isEmpty())return;var sorted=new ArrayList<>(samples);Collections.sort(sorted);RealityMod.LOGGER.info(String.format(Locale.ROOT,"BUILDING_PRESSURE_METRIC role=%s stage=%s samples=%d p50_ms=%.3f p95_ms=%.3f max_ms=%.3f heap_used_MiB=%d",role,LABELS[stage],sorted.size(),sorted.get(sorted.size()/2),sorted.get((int)Math.ceil(sorted.size()*.95)-1),sorted.getLast(),(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1048576));}
}
