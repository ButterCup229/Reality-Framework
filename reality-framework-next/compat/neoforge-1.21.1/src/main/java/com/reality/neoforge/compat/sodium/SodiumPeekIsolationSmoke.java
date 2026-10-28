package com.reality.neoforge.compat.sodium;

import com.reality.neoforge.RealityMod;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Vector3d;

/** Dev-only integration probe. Uses the actual Sodium executor/mesher, never installs a renderer.
 * Reflection is confined here so a local optional JAR is not a required build dependency.
 * Results are inspected and freed; four are drawn in a separate native GPU region,
 * NEVER submitted to the main world's region manager.
 */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class SodiumPeekIsolationSmoke {
    private static final String PREFIX = "net.caffeinemc.mods.sodium.client.";
    private static final Queue<Result> results = new ConcurrentLinkedQueue<>();
    private static boolean opened, submitted;
    private static volatile boolean done;
    private static int ticks, passes;
    private static long startedAt;
    private static String lastScreen = "";
    private static BlockPos origin, sample;
    private static BlockState original;
    private static Object builder;
    private static SodiumPeekGpuSmoke gpu;
    private static long workers;
    private static final Map<String,Result> received = new HashMap<>();
    private record Result(String name, long bytes, String digest, String thread, Throwable failure, Object output) {}

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("reality.sodiumPeekSmoke") || done) return;
        var mc = Minecraft.getInstance();
        try {
            checkOutput(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .equals("run-sodium-peek-smoke"),"disposable directory");
            if (startedAt == 0) startedAt = System.nanoTime();
            if (System.nanoTime() - startedAt > 180_000_000_000L)
                throw new AssertionError("Probe exceeded 180 seconds, screen=" + lastScreen);
            String screen = mc.screen == null ? "none" : mc.screen.getClass().getSimpleName();
            if (!screen.equals(lastScreen)) {
                lastScreen = screen;
                RealityMod.LOGGER.info("SODIUM_PEEK_SCREEN {}",screen);
            }
            mc.options.pauseOnLostFocus = false;
            if (!opened && mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen onboarding
                    && mc.getOverlay() == null) onboarding.onClose();
            if (!opened && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
                opened = true;
                mc.createWorldOpenFlows().openWorld("CanvasQA", () -> { throw new AssertionError("Missing isolated fixture"); });
            }
            if (mc.level == null || mc.player == null) return;
            if (++ticks > 600) throw new AssertionError("Sodium isolation probe exceeded 600 client ticks");
            if (ticks < 100) return;
            if (!submitted) { begin(mc); submitted = true; }
            Result result;
            while ((result = results.poll()) != null) {
                try {
                if (result.failure() != null) throw new AssertionError("Mesher job " + result.name(),result.failure());
                check(result.thread().startsWith("Chunk Render Task Executor #"),"Sodium background worker: " + result.thread());
                if (result.output() != null) gpu.draw(result.name(),result.output());
                received.put(result.name(),result);
                RealityMod.LOGGER.info("SODIUM_PEEK_MESH name={} bytes={} hash={} thread={}",
                        result.name(),result.bytes(),result.digest(),result.thread());
                } finally { destroy(result.output()); }
            }
            if (received.size() == 8) {
                check(received.get("air").bytes() == 0 && received.get("air-again").bytes() == 0,"empty views stay empty");
                check(received.get("stone").bytes() > 0 && received.get("diamond").bytes() > 0,"nonempty native meshes");
                check(!received.get("stone").digest().equals(received.get("diamond").digest()),"same-coordinate different material gives different vertices");
                check(received.get("stone").digest().equals(received.get("stone-again").digest()),"same state reproducible across jobs");
                check(received.get("halo").bytes() == 0,"two-block halo culls enclosed center geometry");
                check(received.get("glass").bytes()>0 && received.get("water").bytes()>0,"transparent and fluid native meshes");
                check(mc.level.getBlockState(sample) == original,"main world remains unchanged");
                check(workerCount() == workers,"no extra worker pool was created");
                gpu.verify(); gpu.close(); gpu = null;
                RealityMod.LOGGER.info("SODIUM_PEEK_ISOLATION_PASS assertions={} jobs=8 workers={} display_backend=legacy prototype_gpu_uploads=4",passes,workers);
                finish(mc);
            }
        } catch (Throwable failure) {
            RealityMod.LOGGER.error("SODIUM_PEEK_ISOLATION_FAIL",failure);
            finish(mc);
        }
    }

    private static void begin(Minecraft mc) throws Exception {
        origin = SectionPos.of(mc.player.blockPosition()).origin();
        sample = origin.offset(8,8,8);
        original = mc.level.getBlockState(sample);
        gpu = new SodiumPeekGpuSmoke(origin);
        var renderer = cls("render.SodiumWorldRenderer").getMethod("instance").invoke(null);
        var field = renderer.getClass().getDeclaredField("renderSectionManager");
        field.setAccessible(true);
        var manager = field.get(renderer);
        builder = manager.getClass().getMethod("getBuilder").invoke(manager);
        workers = workerCount();
        check(workers > 0,"existing native executor");
        var cache = cls("world.cloned.ClonedChunkSectionCache")
                .getConstructor(net.minecraft.world.level.Level.class).newInstance(mc.level);
        var sections = Array.newInstance(cls("world.cloned.ClonedChunkSection"),27);
        var acquire = cache.getClass().getMethod("acquire",int.class,int.class,int.class);
        var sectionPos = SectionPos.of(origin);
        for (int y=0;y<3;y++) for (int z=0;z<3;z++) for (int x=0;x<3;x++)
            Array.set(sections,(y*3+z)*3+x,acquire.invoke(cache,sectionPos.x()+x-1,sectionPos.y()+y-1,sectionPos.z()+z-1));
        Object emptyModel = cls("services.SodiumModelData").getField("EMPTY").get(null);
        var air = snapshot(Blocks.AIR.defaultBlockState(),false,emptyModel);
        var stone = snapshot(Blocks.STONE.defaultBlockState(),false,emptyModel);
        var diamond = snapshot(Blocks.DIAMOND_BLOCK.defaultBlockState(),false,emptyModel);
        var halo = snapshot(Blocks.STONE.defaultBlockState(),true,emptyModel);
        check(stone.state(sample.getX(),sample.getY(),sample.getZ()).is(Blocks.STONE),"constructor owns copied arrays");
        check(stone.state(Integer.MIN_VALUE,64,Integer.MAX_VALUE).isAir(),"out of bounds cannot wrap into snapshot");
        check(stone.brightness(LightLayer.SKY,sample)==12 && stone.rawBrightness(sample,4)==8,"immutable light samples");
        check(stone.rawBrightness(origin.offset(-3,0,0),-8)==0,"out-of-snapshot light stays zero");
        var context = context(sections,stone);
        boolean rejected = false;
        try { ((SodiumPeekCarrier)context).reality$attachPeekSection(diamond); }
        catch (IllegalStateException expected) { rejected = true; }
        check(rejected,"cannot replace a published task snapshot");
        var otherContext = cls("world.cloned.ChunkRenderContext")
                .getConstructor(SectionPos.class,sections.getClass(),BoundingBox.class,List.class)
                .newInstance(SectionPos.of(origin.offset(16,0,0)),sections,new BoundingBox(origin),List.of());
        rejected=false;
        try { ((SodiumPeekCarrier)otherContext).reality$attachPeekSection(stone); }
        catch (IllegalArgumentException expected) { rejected=true; }
        check(rejected && ((SodiumPeekCarrier)otherContext).reality$peekSection()==null,"wrong-coordinate snapshot rejected without binding");
        var slice = cls("world.LevelSlice").getConstructor(net.minecraft.client.multiplayer.ClientLevel.class).newInstance(mc.level);
        Method copy = slice.getClass().getMethod("copyData",cls("world.cloned.ChunkRenderContext"));
        Method reset = slice.getClass().getMethod("reset");
        var view = (BlockAndTintGetter)slice;
        copy.invoke(slice,context);
        check(view.getBlockState(sample).is(Blocks.STONE),"native slice sees alternate state");
        check(view.getBrightness(LightLayer.SKY,sample)==12 && view.getRawBrightness(sample,4)==8,"native slice sees alternate light");
        check(view.getBlockEntity(sample)==null,"no main observer block entity leaks");
        check(slice.getClass().getMethod("getPlatformModelData",BlockPos.class).invoke(slice,sample)==emptyModel,"no main observer model data leaks");
        var stoneState=Blocks.STONE.defaultBlockState();
        var stoneModel=mc.getBlockRenderer().getBlockModel(stoneState);
        check(SodiumPeekModels.supports(stoneModel,stoneState,123),"all vanilla stone random variants supported");
        var unknown=new net.neoforged.neoforge.client.model.BakedModelWrapper<net.minecraft.client.resources.model.BakedModel>(stoneModel){};
        check(!SodiumPeekModels.supports(unknown,stoneState,123),"unknown model wrapper stays legacy");
        var mixed=new net.minecraft.client.resources.model.WeightedBakedModel.Builder().add(stoneModel,100).add(unknown,1).build();
        check(!SodiumPeekModels.supports(mixed,stoneState,123),"rare unsupported weighted child cannot be hidden by a sampled seed");
        var transparent=Blocks.WHITE_STAINED_GLASS.defaultBlockState();
        var glassModel=mc.getBlockRenderer().getBlockModel(transparent);
        check(!SodiumPeekModels.supports(glassModel,transparent,123),"sorted translucent model stays legacy");
        var mixedGlass=new net.minecraft.client.resources.model.WeightedBakedModel.Builder().add(stoneModel,100).add(glassModel,1).build();
        check(!SodiumPeekModels.supports(mixedGlass,transparent,123),"weighted translucent child stays legacy");
        var contaminated=net.neoforged.neoforge.client.model.data.ModelData.builder()
                .with(com.reality.neoforge.client.render.block.RealityVisualBakedModelWrapper.OVERRIDDEN_STATE,Blocks.DIAMOND_BLOCK.defaultBlockState()).build();
        check(mc.getBlockRenderer().getBlockModel(Blocks.STONE.defaultBlockState()).getModelData(view,sample,Blocks.STONE.defaultBlockState(),contaminated)
                ==net.neoforged.neoforge.client.model.data.ModelData.EMPTY,"Reality wrapper cannot reintroduce main-player model data");
        reset.invoke(slice);
        check(((SodiumPeekSlice)slice).reality$peekSection()==null,"cleanup drops alternate snapshot");
        copy.invoke(slice,context(sections,null));
        check(((SodiumPeekSlice)slice).reality$peekSection()==null,"ordinary task does not inherit prior view");
        check(mc.getBlockRenderer().getBlockModel(Blocks.STONE.defaultBlockState()).getModelData(view,sample,Blocks.STONE.defaultBlockState(),contaminated)
                .get(com.reality.neoforge.client.render.block.RealityVisualBakedModelWrapper.OVERRIDDEN_STATE)==Blocks.DIAMOND_BLOCK.defaultBlockState(),
                "ordinary model-data behavior is preserved");
        // Two fences straddle the section edge, with no main-observer override involved.
        var fenceStates = new BlockState[SodiumPeekSection.CELLS]; Arrays.fill(fenceStates,Blocks.AIR.defaultBlockState());
        fenceStates[(10*20+10)*20+17]=Blocks.OAK_FENCE.defaultBlockState();
        fenceStates[(10*20+10)*20+18]=Blocks.OAK_FENCE.defaultBlockState();
        var fences = new SodiumPeekSection(origin,2,fenceStates,new byte[fenceStates.length],new byte[fenceStates.length],emptyModel);
        copy.invoke(slice,context(sections,fences));
        check(view.getBlockState(origin.offset(15,8,8)).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST),"fence connects across positive section boundary");
        check(view.getBlockState(origin.offset(16,8,8)).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST),"halo neighbor connects back without recursion");
        reset.invoke(slice);
        // Eight jobs only, normal priority, same builder as the main world. No world/chunk writes.
        submit("air",context(sections,air)); submit("stone",context(sections,stone));
        submit("diamond",context(sections,diamond)); submit("air-again",context(sections,air));
        submit("stone-again",context(sections,stone)); submit("halo",context(sections,halo));
        submit("glass",context(sections,snapshot(Blocks.GLASS.defaultBlockState(),false,emptyModel)));
        submit("water",context(sections,snapshot(Blocks.WATER.defaultBlockState(),false,emptyModel)));
    }

    private static SodiumPeekSection snapshot(BlockState center, boolean filledHalo, Object emptyModel) {
        var states = new BlockState[SodiumPeekSection.CELLS];
        var sky = new byte[states.length]; var block = new byte[states.length];
        Arrays.fill(states,filledHalo?center:Blocks.AIR.defaultBlockState()); Arrays.fill(sky,(byte)12); Arrays.fill(block,(byte)3);
        for (int y=2;y<18;y++) for (int z=2;z<18;z++) for (int x=2;x<18;x++) states[(y*20+z)*20+x]=center;
        var snapshot = new SodiumPeekSection(origin,1,states,sky,block,emptyModel);
        Arrays.fill(states,Blocks.BEDROCK.defaultBlockState()); Arrays.fill(sky,(byte)0);
        return snapshot;
    }
    private static Object context(Object sections, SodiumPeekSection snapshot) throws Exception {
        var context = cls("world.cloned.ChunkRenderContext")
                .getConstructor(SectionPos.class,sections.getClass(),BoundingBox.class,List.class)
                .newInstance(SectionPos.of(origin),sections,new BoundingBox(origin.getX()-2,origin.getY()-2,origin.getZ()-2,
                        origin.getX()+17,origin.getY()+17,origin.getZ()+17),List.of());
        check(context instanceof SodiumPeekCarrier,"exact-version context mixin loaded");
        if (snapshot != null) ((SodiumPeekCarrier)context).reality$attachPeekSection(snapshot);
        return context;
    }
    private static void submit(String name,Object context) throws Exception {
        var render = gpuCase(name) ? gpu.section() : cls("render.chunk.RenderSection")
                .getConstructor(cls("render.chunk.region.RenderRegion"),int.class,int.class,int.class)
                .newInstance(null,origin.getX()>>4,origin.getY()>>4,origin.getZ()>>4);
        var sortType = cls("render.chunk.translucent_sorting.SortBehavior");
        var task = cls("render.chunk.compile.tasks.ChunkBuilderMeshingTask")
                .getConstructor(render.getClass(),int.class,org.joml.Vector3dc.class,context.getClass(),sortType,boolean.class)
                .newInstance(render,1,new Vector3d(origin.getX()+8,origin.getY()+8,origin.getZ()-24),context,sortType.getField("STATIC").get(null),false);
        Consumer<Object> callback = result -> {
            Object output = null;
            Result report;
            try {
                output = result.getClass().getMethod("unwrap").invoke(result);
                checkOutput(output != null,"unexpected cancelled task");
                Map<?,?> meshes = (Map<?,?>)output.getClass().getField("meshes").get(output);
                // Each fixture is single-material: no unstable map iteration across multiple passes.
                checkOutput(meshes.size() <= 1,"unexpected extra mesh pass");
                long bytes = 0; var digest = MessageDigest.getInstance("SHA-256");
                for (Object mesh : meshes.values()) {
                    Object nativeBuffer = mesh.getClass().getMethod("getVertexData").invoke(mesh);
                    ByteBuffer data = ((ByteBuffer)nativeBuffer.getClass().getMethod("getDirectBuffer").invoke(nativeBuffer)).duplicate();
                    bytes += data.remaining(); digest.update(data);
                }
                report = new Result(name,bytes,HexFormat.of().formatHex(digest.digest()),Thread.currentThread().getName(),null,
                        gpuCase(name)?output:null);
            } catch (Throwable error) { report = new Result(name,0,"",Thread.currentThread().getName(),error,null); }
            try { if (report.output() == null) destroy(output); }
            catch (Throwable error) { report = new Result(name,0,"",Thread.currentThread().getName(),error,null); }
            synchronized (results) {
                if (!done) results.add(report);
                else try { destroy(report.output()); } catch(Exception error) { RealityMod.LOGGER.error("Late probe result cleanup failed",error); }
            }
        };
        builder.getClass().getMethod("scheduleTask",cls("render.chunk.compile.tasks.ChunkBuilderTask"),boolean.class,Consumer.class,boolean.class)
                .invoke(builder,task,false,callback,false);
    }
    private static Class<?> cls(String name) throws ClassNotFoundException { return Class.forName(PREFIX+name); }
    private static boolean gpuCase(String name) { return Set.of("stone","diamond","glass","water").contains(name); }
    private static void destroy(Object output) throws Exception { if(output!=null)output.getClass().getMethod("destroy").invoke(output); }
    private static void finish(Minecraft mc) {
        synchronized(results) {
            done=true;
            for(Result pending; (pending=results.poll())!=null;)
                try {destroy(pending.output());} catch(Exception error){RealityMod.LOGGER.error("Probe result cleanup failed",error);}
        }
        if(gpu!=null)try{gpu.close();}catch(Exception error){RealityMod.LOGGER.error("SODIUM_PEEK_ISOLATION_FAIL cleanup",error);}finally{gpu=null;}
        mc.stop();
    }
    private static long workerCount() { return Thread.getAllStackTraces().keySet().stream().filter(t->t.isAlive()&&t.getName().startsWith("Chunk Render Task Executor #")).count(); }
    private static void check(boolean value,String message) { if(!value)throw new AssertionError(message); passes++; }
    private static void checkOutput(boolean value,String message) { if(!value)throw new AssertionError(message); }
}
