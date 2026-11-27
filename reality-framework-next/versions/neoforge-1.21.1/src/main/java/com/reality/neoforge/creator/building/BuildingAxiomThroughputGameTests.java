package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Native queue benchmark for identical old/new production builds. The test world
 * and snapshots are isolated. GameTest server ticks may advance faster than normal
 * gameplay, so wall time and measured tick counts are reported independently. */
@GameTestHolder("reality_axiom_throughput_qa")
@PrefixGameTestTemplate(false)
public final class BuildingAxiomThroughputGameTests {
    private static final int SECTIONS_X = 4;
    private static final int SECTIONS_Z = 4;
    private static final int MEASURED_LAYERS = 12;
    private static final int MEASURED_ROUNDS = 3;
    private static final TicketType<UUID> FIXTURE_TICKET = TicketType.create(
            "reality_axiom_throughput_fixture", Comparator.<UUID>naturalOrder());
    private static final BlockState[] PALETTE = {
            Blocks.GRAY_CONCRETE.defaultBlockState(), Blocks.GLASS.defaultBlockState(),
            Blocks.IRON_BLOCK.defaultBlockState(), Blocks.SMOOTH_STONE.defaultBlockState()
    };

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    private static BuildingScene.Pos point(BlockPos pos) {
        return new BuildingScene.Pos(pos.getX(), pos.getY(), pos.getZ());
    }

    /** One source section per cursor call, matching the Axiom buffer adapter. */
    private static final class Cursor implements BuildingExternalEdits.Cursor {
        private final BlockPos origin;
        private final int layers;
        private int next;

        Cursor(BlockPos origin, int layers) {
            this.origin = origin;
            this.layers = layers;
        }

        @Override
        public boolean hasNext() {
            return next < SECTIONS_X * SECTIONS_Z * layers;
        }

        @Override
        public Map<BlockPos,BlockState> next() {
            int section = next++;
            int sectionX = section % SECTIONS_X;
            int sectionZ = section / SECTIONS_X % SECTIONS_Z;
            int sectionY = section / (SECTIONS_X * SECTIONS_Z);
            var result = new LinkedHashMap<BlockPos,BlockState>(4096);
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        int localX = sectionX * 16 + x;
                        int localY = sectionY * 16 + y;
                        int localZ = sectionZ * 16 + z;
                        result.put(origin.offset(localX,localY,localZ),
                                PALETTE[paletteIndex(localX,localY,localZ)]);
                    }
                }
            }
            return result;
        }
    }

    private static int paletteIndex(int x, int y, int z) {
        return (x + y + z) & 3;
    }

    private static final class Run implements AutoCloseable {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final Path originalDirectory;
        private final Path directory;
        private final ExternalEditorGameTests.Actor editor;
        private final ExternalEditorGameTests.Actor viewer;
        private final Runnable offline;
        private final BlockPos origin;
        private final UUID ticketId = UUID.randomUUID();
        private final List<ChunkPos> chunks = new ArrayList<>();
        private final Map<BlockPos,BlockState> originals = new LinkedHashMap<>();
        private final Consumer<ServerTickEvent.Post> startPost;
        private final Consumer<ServerTickEvent.Post> finishPost;
        private int round;
        private int layers;
        private int startedTick;
        private int preparedTick;
        private int completedTick;
        private int idleUntil;
        private long startedNanos;
        private long completedNanos;
        private long postStartedNanos;
        private long maxPostNanos;
        private long sumPostNanos;
        private int measuredPosts;
        private String scene;
        private boolean measuring;
        private boolean complete;
        private boolean closed;

        Run(GameTestHelper helper) throws Exception {
            this.helper = helper;
            level = helper.getLevel();
            var server = level.getServer();
            originalDirectory = RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
            directory = originalDirectory.resolve("axiom-throughput-" + UUID.randomUUID());
            editor = new ExternalEditorGameTests.Actor(level);
            editor.admin = true;
            editor.setGameMode(GameType.CREATIVE);
            viewer = new ExternalEditorGameTests.Actor(level);
            offline = ExternalEditorGameTests.onlineForTest(server,editor,viewer);
            var anchor = helper.absolutePos(new BlockPos(2,2,2));
            origin = new BlockPos((anchor.getX() & ~15) + 256,64,(anchor.getZ() & ~15) + 256);
            startPost = event -> {
                if (measuring && event.getServer() == server) postStartedNanos = System.nanoTime();
            };
            finishPost = event -> {
                if (!measuring || event.getServer() != server) return;
                long finished = System.nanoTime();
                long elapsed = finished - postStartedNanos;
                maxPostNanos = Math.max(maxPostNanos,elapsed);
                sumPostNanos += elapsed;
                measuredPosts++;
                var status = BuildingExternalEdits.status(editor);
                if (status != null && status.get("phase").getAsString().equals("applying") && preparedTick == 0) {
                    preparedTick = server.getTickCount();
                }
                if (status == null) {
                    if (preparedTick == 0) preparedTick = server.getTickCount();
                    completedTick = server.getTickCount();
                    completedNanos = finished;
                    complete = true;
                    measuring = false;
                }
            };
        }

        void setup() throws Exception {
            check(origin.getY() >= level.getMinBuildHeight()
                    && origin.getY() + MEASURED_LAYERS * 16 <= level.getMaxBuildHeight(),"fixture height fits dimension");
            for (int x = 0; x < SECTIONS_X; x++) {
                for (int z = 0; z < SECTIONS_Z; z++) {
                    var chunk = new ChunkPos((origin.getX() >> 4) + x,(origin.getZ() >> 4) + z);
                    chunks.add(chunk);
                    level.getChunkSource().addRegionTicket(FIXTURE_TICKET,chunk,0,ticketId);
                    level.getChunk(chunk.x,chunk.z);
                    for (int y : new int[]{0,80,191}) {
                        var pos = origin.offset(x * 16 + 3,y,z * 16 + 7);
                        originals.put(pos,level.getBlockState(pos));
                    }
                }
            }
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,startPost);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,finishPost);
            startRound();
        }

        private void startRound() throws Exception {
            layers = round == 0 ? 1 : MEASURED_LAYERS;
            scene = UUID.randomUUID().toString();
            BuildingSceneService.start(level.getServer(),directory.resolve("round-" + round));
            var maximum = origin.offset(SECTIONS_X * 16 - 1,layers * 16 - 1,SECTIONS_Z * 16 - 1);
            var box = new BuildingScene.Box(point(origin),point(maximum));
            var config = new BuildingScene.Config(scene,"Axiom throughput",level.dimension().location().toString(),
                    box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
            var document = JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
            document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes")
                    .add(new Gson().toJsonTree(config));
            BuildingAxiomGameTests.act(editor,"record",scene,document);
            complete = false;
            preparedTick = 0;
            completedTick = 0;
            postStartedNanos = 0;
            maxPostNanos = 0;
            sumPostNanos = 0;
            measuredPosts = 0;
            startedTick = level.getServer().getTickCount();
            startedNanos = System.nanoTime();
            measuring = true;
            BuildingExternalEdits.submit(editor,new Cursor(origin,layers));
        }

        void advance() throws Exception {
            if (closed) return;
            if (complete) {
                verifyRound();
                complete = false;
                round++;
                if (round > MEASURED_ROUNDS) {
                    RealityMod.LOGGER.info("BUILDING_AXIOM_THROUGHPUT_PASS one warmup, three measured 786432-cell native batches, persisted output, original samples and viewer isolation");
                    close();
                    helper.succeed();
                    return;
                }
                idleUntil = level.getServer().getTickCount() + 2;
            }
            if (!measuring && !complete && level.getServer().getTickCount() >= idleUntil) startRound();
            var status = BuildingExternalEdits.status(editor);
            check(status == null || !status.get("phase").getAsString().equals("correcting"),"benchmark batch failed and entered correction");
        }

        private void verifyRound() throws Exception {
            int cells = SECTIONS_X * SECTIONS_Z * layers * 4096;
            long checksum = 0;
            var expected = new String[PALETTE.length];
            for (int i = 0; i < expected.length; i++) expected[i] = BlockStateParser.serialize(PALETTE[i]);
            BuildingSceneService.flushPendingSaves();
            try (var saved = new BuildingSceneStore(directory.resolve("round-" + round))) {
                var data = saved.get(scene).draft();
                check(data.original().size()==cells && data.base().size()==cells,"saved snapshot contains every requested cell");
                for (var entry : data.base().entrySet()) {
                    var position = BuildingScene.Pos.parse(entry.getKey());
                    int x = position.x()-origin.getX(), y = position.y()-origin.getY(), z = position.z()-origin.getZ();
                    int index = paletteIndex(x,y,z);
                    check(entry.getValue().block().equals(expected[index]),"persisted cell matches source palette");
                    checksum += (long)(x+1)*(y+1)*(z+1)*(index+1);
                }
            }
            BuildingSceneService.refresh(viewer);
            for (var entry : originals.entrySet()) {
                check(level.getBlockState(entry.getKey()).equals(entry.getValue()),"original world sample remains unchanged");
                check(BuildingSceneService.visual(viewer,entry.getKey(),entry.getValue()).equals(entry.getValue()),"unpublished draft does not leak to viewer");
            }
            check(BuildingSceneService.visual(editor,origin,level.getBlockState(origin)).equals(PALETTE[0]),"editor sees committed card");
            RealityMod.LOGGER.info("BUILDING_AXIOM_THROUGHPUT round={} measured={} cells={} wall_ms={} total_ticks={} prepare_ticks={} apply_ticks={} max_server_post_ms={} mean_server_post_ms={} checksum={}",
                    round,round>0,cells,(completedNanos-startedNanos)/1e6,completedTick-startedTick,
                    preparedTick-startedTick,completedTick-preparedTick,maxPostNanos/1e6,
                    measuredPosts==0?0:sumPostNanos/1e6/measuredPosts,checksum);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            measuring = false;
            NeoForge.EVENT_BUS.unregister(startPost);
            NeoForge.EVENT_BUS.unregister(finishPost);
            BuildingSceneService.start(level.getServer(),originalDirectory);
            for (var chunk : chunks) level.getChunkSource().removeRegionTicket(FIXTURE_TICKET,chunk,0,ticketId);
            offline.run();
            editor.discard();
            viewer.discard();
        }
    }

    @GameTest(template="empty", timeoutTicks=5000)
    public static void loaded_three_dimensional_paste_throughput(GameTestHelper helper) throws Exception {
        var run = new Run(helper);
        try {
            run.setup();
            helper.onEachTick(() -> {
                try {
                    run.advance();
                } catch (Exception error) {
                    run.close();
                    throw new RuntimeException(error);
                }
            });
            helper.runAtTickTime(4999,run::close);
        } catch (Throwable error) {
            run.close();
            throw error;
        }
    }
}
