package com.reality.neoforge.client.render.block;

import com.reality.neoforge.creator.building.PortableDarkSky;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.lighting.LayerLightEventListener;

/** Partition SKY output after native storage topology exists. Missing DataLayers
 * retain native inheritance. A seed column is skipped only when no unresolved
 * output within a full horizontal section depends on it. */
public final class PortableSkyReplay {
    public interface Geometry extends PortableDarkSky.Columns {
        int proof(long section);
        boolean sealed(int cx, int sy, int cz);
    }
    private final Long2ByteOpenHashMap values = new Long2ByteOpenHashMap();
    private final Long2ObjectOpenHashMap<java.util.BitSet> needed = new Long2ObjectOpenHashMap<>();
    public int candidates, dark, rejected, fullColumns;
    private PortableSkyReplay() { values.defaultReturnValue((byte)-1); }
    public int value(long section) { return values.get(section); }
    public boolean needsInput(long column) { return needed.containsKey(column); }
    public java.util.BitSet inputSlices(long column) { return needed.get(column); }
    static boolean certifiedDark(Geometry geometry,int flags,int x,int y,int z,int ceiling){
        return ((flags&PortableDarkSky.ROOF)!=0 && (y<<4)+15<=ceiling)
                || ((flags&PortableDarkSky.SHELL)!=0 && geometry.sealed(x,y,z));
    }
    public static PortableSkyReplay classify(Geometry geometry, LongSet output, int low, int high,
                                             LayerLightEventListener sky) {
        return classify(geometry, output, low, high, key -> sky.getDataLayerData(SectionPos.of(key)) != null);
    }
    static PortableSkyReplay classify(Geometry geometry, LongSet output, int low, int high,
                                     java.util.function.LongPredicate allocated) {
        var result = new PortableSkyReplay();
        var unresolved = new Long2ObjectOpenHashMap<java.util.BitSet>();
        for (long column : output) {
            int cx = ChunkPos.getX(column), cz = ChunkPos.getZ(column);
            int ceiling = 0; boolean knownCeiling = false;
            var work = new java.util.BitSet(high-low);
            int[] rays = geometry.sources(cx,cz);
            if (rays == null) { work.set(0,high-low); unresolved.put(column,work); continue; }
            int highest = Integer.MIN_VALUE;
            for (int ray : rays) highest = Math.max(highest,ray);
            for (int y = low; y < high; y++) {
                long key = SectionPos.asLong(cx,y,cz);
                int flags = geometry.proof(key);
                if (!allocated.test(key)) continue;
                if (flags != 0) {
                    result.candidates++;
                    if (!knownCeiling && (flags & PortableDarkSky.ROOF) != 0) {
                        ceiling = PortableDarkSky.darkThrough(cx,cz,geometry);
                        knownCeiling = true;
                    }
                    if (certifiedDark(geometry,flags,cx,y,cz,ceiling)) {
                        result.values.put(key,(byte)0); result.dark++;
                        continue;
                    }
                    result.rejected++;
                }
                // This is a current, world-relative direct source, never stored in a card.
                if ((y<<4) >= highest) result.values.put(key,(byte)15);
                else work.set(Math.max(0,y-low-1),Math.min(high-low,y-low+2));
            }
            if (work.isEmpty()) result.fullColumns++; else unresolved.put(column,work);
        }
        // Direct-15 comes from the complete frozen column. Diffuse light cannot
        // travel across a full 16-block halo at positive intensity.
        for (var row : unresolved.long2ObjectEntrySet()) {
            long column=row.getLongKey();
            int cx = ChunkPos.getX(column), cz = ChunkPos.getZ(column);
            for (int dz=-1;dz<=1;dz++) for (int dx=-1;dx<=1;dx++)
                result.needed.computeIfAbsent(ChunkPos.asLong(cx+dx,cz+dz),key->new java.util.BitSet(high-low)).or(row.getValue());
        }
        return result;
    }
}
