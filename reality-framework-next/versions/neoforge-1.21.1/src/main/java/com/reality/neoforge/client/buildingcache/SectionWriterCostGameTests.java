package com.reality.neoforge.client.buildingcache;

import com.mojang.brigadier.StringReader;
import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingDiskCache;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;

/** Isolates just the production write of native section images on real switch inputs. */
@GameTestHolder("reality_section_writer_cost_qa")
@PrefixGameTestTemplate(false)
public final class SectionWriterCostGameTests {
    private record Input(BuildingCacheBlob blob, BlockState[] palette) {}

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void compareOneAndSixWriters(GameTestHelper helper) throws Exception {
        Path evidence = Path.of(System.getenv("RF_SECTION_WRITER_REPORT")).toRealPath();
        Path cache = Path.of(System.getenv("RF_SECTION_WRITER_CACHE")).toRealPath();
        var disk = new BuildingDiskCache(cache.getParent().getParent(), cache.getParent().getFileName().toString(),
                cache.getFileName().toString());
        var registry = helper.getLevel().holderLookup(Registries.BLOCK);
        var resolved = new HashMap<String, BlockState>();
        var inputs = new ArrayList<Input>();
        for (var hash : Files.readAllLines(evidence.resolve("sample-hashes.txt"))) {
            var file = disk.readEntry(hash);
            if (file == null) continue;
            var blob = BuildingCacheBlob.decodeCached(file.content(), file.compiled());
            if (blob.cellCount() != 4096) continue;
            var palette = new BlockState[blob.palette().size() + 1];
            boolean eligible = true;
            for (int i = 1; i < palette.length; i++) {
                var name = blob.palette().get(i - 1);
                if (!resolved.containsKey(name)) {
                    BlockState value = null;
                    try { value = BlockStateParser.parseForBlock(registry, new StringReader(name), false).blockState(); }
                    catch (com.mojang.brigadier.exceptions.CommandSyntaxException missingMod) { /* Available registry only. */ }
                    resolved.put(name, value);
                }
                palette[i] = resolved.get(name);
                if (palette[i] == null || palette[i].hasBlockEntity()) { eligible = false; break; }
            }
            if (eligible) inputs.add(new Input(blob, palette));
            if (inputs.size() == 1024) break;
        }
        helper.assertTrue(inputs.size() == 1024, "requires 1,024 complete, independently placeable real inputs");
        var section = new LevelChunk(helper.getLevel(), new ChunkPos(0, 0)).getSection(1);
        // Read exactly the bytes the previous commit path would have received.
        // No production visibility changes are needed for this isolated comparison.
        var nativeBytes = java.lang.invoke.MethodHandles.privateLookupIn(ClientSectionReplacement.Prepared.class,
                java.lang.invoke.MethodHandles.lookup()).findVarHandle(ClientSectionReplacement.Prepared.class,
                "encoded", byte[].class);
        var rows = new ArrayList<>(List.of("round,writers,sections,write_ms,publish_ms,native_read_recount_ms,checked_cells"));
        try (var single = (ThreadPoolExecutor) Executors.newFixedThreadPool(1);
             var six = (ThreadPoolExecutor) Executors.newFixedThreadPool(6)) {
            single.prestartAllCoreThreads();
            six.prestartAllCoreThreads();
            for (int round = 0; round <= 6; round++) {
                Collections.shuffle(inputs, new Random(21874L + round));
                for (var pool : round % 2 == 0 ? List.of(single, six) : List.of(six, single)) {
                    var work = new ArrayList<Callable<ClientSectionReplacement.Prepared>>();
                    for (var sample : inputs) {
                        work.add(() -> ClientSectionReplacement.Prepared.fromPalette(sample.blob(), sample.palette()));
                    }
                    long start = System.nanoTime();
                    var futures = pool.invokeAll(work);
                    var images = new ArrayList<ClientSectionReplacement.Prepared>();
                    for (var future : futures) images.add(future.get());
                    long written = System.nanoTime();
                    var payloads = new ArrayList<byte[]>();
                    for (var image : images) payloads.add((byte[])nativeBytes.get(image));
                    long published = 0, nativeRead = 0;
                    for (int pass = 0; pass < 2; pass++) {
                        long mark = System.nanoTime();
                        if ((round + pass) % 2 == 0) {
                            for (var image : images) image.applyTo(section);
                            published = System.nanoTime() - mark;
                        } else {
                            for (var bytes : payloads) {
                                var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(bytes));
                                try {
                                    section.getStates().read(buf);
                                    section.recalcBlockCounts();
                                } finally { buf.release(); }
                            }
                            nativeRead = System.nanoTime() - mark;
                        }
                    }
                    // Outside both timed intervals. Verify every cell against its specific input.
                    for (int s = 0; s < inputs.size(); s++) {
                        var input = inputs.get(s);
                        images.get(s).applyTo(section);
                        for (int n = 0; n < 4096; n++) {
                            if (section.getBlockState(n >> 8, n & 15, n >> 4 & 15) != input.palette()[input.blob().paletteIndex(n)])
                                throw new AssertionError("wrong state at sample " + s + " cell " + n);
                        }
                    }
                    if (round != 0) rows.add(String.format(Locale.ROOT,"%d,%d,%d,%.6f,%.6f,%.6f,%d", round,
                            pool.getCorePoolSize(), inputs.size(), (written - start) / 1e6, published / 1e6, nativeRead / 1e6,
                            inputs.size() * 4096));
                }
            }
        }
        Files.write(evidence.resolve("native-section-cost.csv"), rows);
        helper.succeed();
    }
}
