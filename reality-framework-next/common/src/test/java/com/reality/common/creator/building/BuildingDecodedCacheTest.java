package com.reality.common.creator.building;

import java.util.*;
import java.lang.ref.WeakReference;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingDecodedCacheTest {
    @AfterEach void reset(){BuildingDecodedCache.clear();BuildingDecodedCache.budget(BuildingDecodedCache.DEFAULT_BYTES);}
    @Test void leastRecentlyUsedIndicesAreEvictedWithoutChangingHeldReaders(){
        BuildingDecodedCache.clear();BuildingDecodedCache.budget(2L*(8192+16+256));
        short[] values=new short[4096];for(int i=0;i<values.length;i++)values[i]=(short)(i%3-1);
        var a=new BuildingDecodedCache.Index(values);var b=new BuildingDecodedCache.Index(values);var c=new BuildingDecodedCache.Index(values);
        var held=a.values();b.values();assertSame(held,a.values());c.values();
        assertEquals(1,BuildingDecodedCache.stats().evictions());assertArrayEquals(values,held);assertSame(held,a.values());
        long decodes=BuildingDecodedCache.stats().decodes();assertArrayEquals(values,b.values());assertEquals(decodes+1,BuildingDecodedCache.stats().decodes());
        BuildingDecodedCache.budget(0);assertEquals(0,BuildingDecodedCache.stats().retainedBytes());assertArrayEquals(values,held);assertArrayEquals(values,c.values());assertEquals(0,BuildingDecodedCache.stats().entries());
    }
    @Test void immutableSourceMetadataDoesNotDecodeAndEditsKeepTheOldVersion()throws Exception{
        BuildingDecodedCache.clear();var palette=List.of(new BuildingScene.Cell("minecraft:air"),new BuildingScene.Cell("minecraft:stone"));var values=new int[4096];for(int i=0;i<4096;i++)values[i]=i%2;
        var raw=BuildingCellMap.paletteSection(-1,0,1,palette,values).storageSlices().get("-1,0,1");var lazy=BuildingPreparedSlice.decode("-1,0,1",BuildingPreparedSlice.encode(raw));
        assertEquals(0,BuildingDecodedCache.stats().decodes());assertEquals(4096,lazy.size());assertEquals(raw.kinds(),lazy.kinds());assertEquals(raw.positionMask(),lazy.positionMask());assertEquals(0,BuildingDecodedCache.stats().decodes());
        assertEquals(raw,lazy);assertTrue(BuildingDecodedCache.stats().hits()>0);
        var map=BuildingCellMap.fromSlices(Map.of("-1,0,1",lazy));var changed=map.with(Map.of("-16,0,16",palette.get(1)),false);BuildingDecodedCache.clear();
        assertEquals(palette.get(0),map.get("-16,0,16"));assertEquals(palette.get(1),changed.get("-16,0,16"));assertSame(map,map.with(Map.of("-16,0,16",palette.get(0)),false));
    }
    @Test void multipleReadersAndBudgetChangesOnlyEvictCopies()throws Exception{
        var values=new short[4096];Arrays.fill(values,(short)255);var index=new BuildingDecodedCache.Index(values);
        try(var pool=Executors.newFixedThreadPool(4)){
            var tasks=new ArrayList<Future<?>>();for(int n=0;n<4;n++)tasks.add(pool.submit(()->{for(int i=0;i<100;i++){if(i%7==0)BuildingDecodedCache.budget((i&1)==0?0:16384);assertArrayEquals(values,index.values());}}));for(var task:tasks)task.get();
        }
        assertTrue(BuildingDecodedCache.stats().retainedBytes()<=BuildingDecodedCache.stats().budgetBytes());
    }
    @Test void preparedSparseLargeAndAsymmetricCoordinatesSurviveEviction()throws Exception{
        for(int paletteSize:List.of(1,17,256,300)){
            var cells=new BuildingScene.Cell[4096];for(int i=0;i<4096;i++)if(i%13!=0)cells[i]=new BuildingScene.Cell("test:block_"+(i%paletteSize));
            var raw=BuildingCellMap.Slice.compact(new BuildingScene.Pos(-32,-16,48),cells);
            var lazy=BuildingPreparedSlice.decode("-2,-1,3",BuildingPreparedSlice.encode(raw));
            for(int round=0;round<2;round++){
                BuildingDecodedCache.clear();var local=lazy.localCells(new BuildingScene.Pos(-2,-1,3));
                for(int i=0;i<4096;i++)assertEquals(cells[i],local[(i&0xf00)|((i&15)<<4)|((i>>4)&15)]);
                assertEquals(raw,lazy);assertNull(lazy.localCells(new BuildingScene.Pos(0,0,0)));
            }
        }
    }
    @Test void transmissionReadySliceDoesNotDecodeToDiscoverItsOwnSection()throws Exception{
        var cells=new BuildingScene.Cell[4096];for(int i=0;i<4096;i++)cells[i]=new BuildingScene.Cell(i%2==0?"minecraft:stone":"minecraft:air");
        var raw=BuildingCellMap.Slice.compact(new BuildingScene.Pos(0,0,0),cells);
        var lazy=BuildingPreparedSlice.decode("0,0,0",BuildingPreparedSlice.encode(raw));BuildingDecodedCache.clear();
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(15,15,15));
        var projection=new BuildingScene.ProjectionSlice(lazy,lazy,lazy,box,box,true,false,false);
        assertNotNull(projection.prepared());assertEquals(0,BuildingDecodedCache.stats().decodes());
    }
    @Test void newlySavedCaptureReleasesIndicesAndExistingReadersStillFinish()throws Exception{
        var cells=new BuildingScene.Cell[4096];for(int i=0;i<4096;i++)if(i%7!=0)cells[i]=new BuildingScene.Cell("test:state_"+(i%19));
        var raw=BuildingCellMap.Slice.compact(new BuildingScene.Pos(0,0,0),cells);var reader=raw.entrySet().iterator();
        BuildingPreparedSlice.encode(raw);BuildingDecodedCache.clear();BuildingDecodedCache.budget(0);
        while(reader.hasNext()){var entry=reader.next();var p=BuildingScene.Pos.parse(entry.getKey());assertEquals(cells[p.x()<<8|p.y()<<4|p.z()],entry.getValue());}
        var local=raw.localCells(new BuildingScene.Pos(0,0,0));for(int i=0;i<4096;i++)assertEquals(cells[i],local[(i&0xf00)|((i&15)<<4)|((i>>4)&15)]);
        assertEquals(1,BuildingDecodedCache.stats().decodes());assertEquals(0,BuildingDecodedCache.stats().retainedBytes());
        assertTrue(raw.captureBytes()<8192,"saved capture must release its uncompressed indices");
    }
    @Test void cacheDoesNotPinUnusedCompressedSources()throws Exception{
        BuildingDecodedCache.clear();var index=new BuildingDecodedCache.Index(new short[4096]);index.values();var weak=new WeakReference<>(index);index=null;
        for(int i=0;i<12&&weak.get()!=null;i++){System.gc();Thread.sleep(20);}
        assertNull(weak.get());assertEquals(0,BuildingDecodedCache.stats().retainedBytes());
    }
}
