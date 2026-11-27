package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class PortableSkyPresetTest {
    @Test void directRayAtFourteenCanEnterButAtFifteenCannot() {
        int[] covered=new int[256],east=new int[256];Arrays.fill(covered,100);Arrays.fill(east,100);
        PortableDarkSky.Columns columns=(x,z)->x==1&&z==0?east:covered;
        assertEquals(85,PortableDarkSky.darkThrough(0,0,columns));
        east[14+16*3]=Integer.MIN_VALUE; // x=30, exactly 15 from x=15
        assertEquals(85,PortableDarkSky.darkThrough(0,0,columns));
        east[13+16*3]=Integer.MIN_VALUE; // a direct shaft can reach the neighboring face
        assertEquals(Integer.MIN_VALUE,PortableDarkSky.darkThrough(0,0,columns));
    }

    @Test void missingInputAndEitherSideOfASealKeepUncertainCellsLive() {
        assertEquals(Integer.MIN_VALUE,PortableDarkSky.darkThrough(-2,7,(x,z)->null));
        assertTrue(PortableDarkSky.sealed((x,y,z)->x==0||x==15||y==0||y==15||z==0||z==15));
        assertFalse(PortableDarkSky.sealed((x,y,z)->!(x==15&&y==3&&z==7)));
        assertFalse(PortableDarkSky.sealed((x,y,z)->!(x==4&&y==0&&z==6)));
    }

    @Test void olderOptionalFramesAreRebuiltAndCookedEmptyBoardIsRecognized() throws IOException {
        var point = new BuildingScene.Pos(0, 32, 0);
        var box = new BuildingScene.Box(point, point);
        var cfg = new BuildingScene.Config(java.util.UUID.randomUUID().toString(), "empty", "minecraft:overworld", box, 0, java.util.List.of());
        var recording = BuildingScene.Recording.empty(cfg);
        var entry = new BuildingSceneStore.Entry(1, recording, recording, true);
        var provider = new BuildingDarkSkyPresets();
        assertThrows(IOException.class, () -> provider.loaded(entry, java.util.Map.of()));
        assertThrows(IOException.class, () -> provider.loaded(entry, java.util.Map.of("light-v1", new byte[0])));
        var frames = provider.prepare(entry);
        provider.loaded(entry, frames);
        assertEquals(0, provider.flags(recording, "base", 0));
        assertEquals(1, provider.generation());
    }

    @Test void pakIndexRoundTripsAndRejectsAmbiguousRows() throws IOException {
        var index=new BuildingDarkSkyPresets.Index(new long[]{-7,9},new byte[]{1,3});
        var decoded=BuildingDarkSkyPresets.Index.decode(index.encode());
        assertEquals(1,decoded.get(-7));assertEquals(3,decoded.get(9));assertEquals(0,decoded.get(8));
        byte[] invalid=index.encode();invalid[invalid.length-1]=(byte)0x80;
        assertThrows(IOException.class,()->BuildingDarkSkyPresets.Index.decode(invalid));
        assertThrows(IOException.class,()->BuildingDarkSkyPresets.Index.decode(Arrays.copyOf(invalid,12)));
        var duplicate=new BuildingDarkSkyPresets.Index(new long[]{9,9},new byte[]{1,2}).encode();
        assertThrows(IOException.class,()->BuildingDarkSkyPresets.Index.decode(duplicate));
    }
}
