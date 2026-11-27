package com.reality.neoforge.client.render.block;

import com.reality.common.creator.building.storage.BuildingPreparedPak;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.phys.AABB;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;

/** An optical key covers the whole column, including nonempty sections and the current
 * direct-sky entrance of each ray. It can be computed on an immutable worker snapshot.
 * Unknown or position-dependent optics have no reusable key. */
public final class SkyLightGeometry {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final ThreadLocal<Symbols> SYMBOLS = ThreadLocal.withInitial(Symbols::new);

    private static final class Symbols {
        final IdentityHashMap<BlockState, byte[]> states = new IdentityHashMap<>();
        final HashMap<String, byte[]> shared = new HashMap<>();

        byte[] get(BlockState state) {
            if (states.containsKey(state)) return states.get(state);
            byte[] value = describe(state);
            states.put(state, value);
            return value;
        }

        private byte[] describe(BlockState state) {
            if (!state.getBlock().getClass().getPackageName().equals("net.minecraft.world.level.block")
                    || state.getBlock().hasDynamicShape() || state.getClass() != BlockState.class) return null;
            try {
                var bytes = new ByteArrayOutputStream();
                var output = new DataOutputStream(bytes);
                output.writeInt(state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                for (Direction face : Direction.values()) {
                    var boxes = LightEngine.getOcclusionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, state, face).toAabbs();
                    output.writeInt(boxes.size());
                    for (AABB box : boxes) {
                        output.writeDouble(box.minX); output.writeDouble(box.minY); output.writeDouble(box.minZ);
                        output.writeDouble(box.maxX); output.writeDouble(box.maxY); output.writeDouble(box.maxZ);
                    }
                }
                String key = BuildingPreparedPak.hash(bytes.toByteArray());
                return shared.computeIfAbsent(key, HexFormat.of()::parseHex);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private final MessageDigest digest;
    private final byte[] indices = new byte[8192];
    private boolean known = true;

    private SkyLightGeometry(ChunkSkyLightSources entrances) {
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int y = entrances.getLowestSourceY(x, z);
            digest.update((byte)(y >>> 24)); digest.update((byte)(y >>> 16));
            digest.update((byte)(y >>> 8)); digest.update((byte)y);
        }
    }

    private void section(boolean nonEmpty, BlockState uniform, PalettedContainer<BlockState> states) {
        digest.update((byte)(nonEmpty ? 1 : 0));
        var symbols = SYMBOLS.get();
        var first = symbols.get(states == null ? uniform : states.get(0, 0, 0));
        if (first == null) { known = false; return; }
        if (states == null || !states.maybeHas(state -> symbols.get(state) != first)) {
            digest.update((byte)0);
            digest.update(first);
            return;
        }
        var ids = new IdentityHashMap<byte[], Integer>();
        var palette = new ArrayList<byte[]>();
        var byState = new IdentityHashMap<BlockState, Integer>();
        int cursor = 0;
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var state = states.get(x, y, z);
            var id = byState.get(state);
            if (id == null) {
                byte[] symbol = symbols.get(state);
                if (symbol == null) { known = false; return; }
                id = ids.get(symbol);
                if (id == null) { id = palette.size(); ids.put(symbol, id); palette.add(symbol); }
                byState.put(state, id);
            }
            indices[cursor++] = (byte)(id >>> 8);
            indices[cursor++] = id.byteValue();
        }
        // Palettes may retain unused entries after edits.
        if (palette.size() == 1) {
            digest.update((byte)0);
            digest.update(palette.getFirst());
            return;
        }
        digest.update((byte)1);
        digest.update((byte)(palette.size() >>> 8));
        digest.update((byte)palette.size());
        palette.forEach(digest::update);
        digest.update(indices);
    }

    public static String of(ChunkAccess chunk, ChunkSkyLightSources entrances) {
        var proof = new SkyLightGeometry(entrances);
        for (var section : chunk.getSections()) {
            proof.section(!section.hasOnlyAir(), AIR, section.getStates());
            if (!proof.known) return null;
        }
        return HexFormat.of().formatHex(proof.digest.digest());
    }

    static String frozen(BuildingLightVolume.Column column) {
        var proof = new SkyLightGeometry(column.getSkyLightSources());
        for (int i = 0; i < column.sections.length; i++) {
            var part = column.sections[i];
            proof.section(column.nonEmpty[i], part == null ? AIR : part.uniform, part == null ? null : part.palette);
            if (!proof.known) return null;
        }
        return HexFormat.of().formatHex(proof.digest.digest());
    }
}
