package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.creator.building.*;
import com.reality.common.creator.building.storage.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

class BuildingHybridStorageNativeTest {
    @TempDir Path directory;
    @Test void realRegionFileDeltaRestartsWithoutChangingPak()throws Exception{
        var box=new BuildingScene.Box(new BuildingScene.Pos(-32,0,-32),new BuildingScene.Pos(32,15,32));
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"Native MCA","minecraft:overworld",box,0,List.of());
        var before=BuildingScene.Recording.empty(config).edit("base",new BuildingScene.Pos(-17,3,-17),"minecraft:air","minecraft:stone");
        var initial=new BuildingSceneStore.Entry(1,before,before,true);var storage=new BuildingHybridStorage(directory,BuildingMcaDeltas::new);storage.write(initial);
        var after=before.edit("base",new BuildingScene.Pos(-17,3,-17),"minecraft:air","minecraft:glass").edit("base",new BuildingScene.Pos(32,4,32),"minecraft:dirt","minecraft:stone");
        var updated=new BuildingSceneStore.Entry(2,after,after,true);storage.write(updated);
        assertEquals(updated,new BuildingHybridStorage(directory,BuildingMcaDeltas::new).read(directory.resolve(config.id()+".json")));
        try(var paths=Files.walk(directory)){var all=paths.toList();assertEquals(1,all.stream().filter(p->p.toString().endsWith(".pak")).count());assertEquals(3,all.stream().filter(p->p.toString().endsWith(".mca")).count());}
        var restarted=new BuildingHybridStorage(directory,BuildingMcaDeltas::new);restarted.read(directory.resolve(config.id()+".json"));
        assertTrue(restarted.preparePending());assertFalse(restarted.preparePending());
        assertEquals(updated,new BuildingHybridStorage(directory,BuildingMcaDeltas::new).read(directory.resolve(config.id()+".json")));
    }
    @Test void actualSavedBuildingLoadAndMigration()throws Exception{
        String source=System.getenv("RF_HYBRID_LIVE_SOURCE"),output=System.getenv("RF_HYBRID_LIVE_OUTPUT");
        assumeTrue(source!=null&&output!=null,"Explicit isolated fixture only");
        Path sourcePath=Path.of(source).toAbsolutePath().normalize(),out=Path.of(output).toAbsolutePath().normalize();
        assertTrue(sourcePath.toString().contains("run-outer-god-benchmark"));assertTrue(out.toString().contains("deliverables"));assertFalse(Files.exists(out));Files.createDirectories(out);
        var report=new LinkedHashMap<String,Object>();long started=System.nanoTime();
        BuildingSceneStore.Entry entry;
        try(var legacy=new BuildingSceneStore(sourcePath)){entry=legacy.all().stream().max(Comparator.comparingInt(e->e.draft().original().size())).orElseThrow();}
        report.put("legacyLoadMs",ms(started));report.put("source",sourcePath.toString());report.put("cells",entry.draft().original().size());report.put("sections",entry.draft().storedSections().size());
        var storage=new BuildingHybridStorage(out,BuildingMcaDeltas::new);started=System.nanoTime();storage.write(entry);report.put("mcaDurableSaveMs",ms(started));
        started=System.nanoTime();assertTrue(storage.preparePending());report.put("automaticPakPreparationMs",ms(started));
        var file=out.resolve(entry.draft().config().id()+".json");started=System.nanoTime();var loaded=new BuildingHybridStorage(out,BuildingMcaDeltas::new).read(file);report.put("preparedLoadMs",ms(started));
        assertEquals(entry.draft().config(),loaded.draft().config());assertEquals(entry.draft().original().size(),loaded.draft().original().size());assertEquals(entry.draft().base().size(),loaded.draft().base().size());
        // Deterministic source samples include every stored section without materializing
        // a second whole-world coordinate map solely for the measurement.
        long checked=0;
        for(String section:entry.draft().storedSections()){
            var s=BuildingScene.Pos.parse(section);
            for(int i:new int[]{0,17,257,1777,4095}){
                String key=((s.x()<<4)+(i>>8))+","+((s.y()<<4)+(i&15))+","+((s.z()<<4)+((i>>4)&15));
                assertEquals(entry.draft().original().get(key),loaded.draft().original().get(key));assertEquals(entry.draft().base().get(key),loaded.draft().base().get(key));
                for(String card:entry.draft().states().keySet())assertEquals(entry.draft().states().get(card).get(key),loaded.draft().states().get(card).get(key));checked++;
            }
        }
        report.put("sampledCoordinates",checked);report.put("passed",true);report.put("scope","Production PAK read/write and native MCA adapter; no world apply, network or rendered-frame timing.");
        Files.writeString(out.resolve("results.txt"),new GsonBuilder().setPrettyPrinting().create().toJson(report));System.out.println("HYBRID_NATIVE_FIXTURE "+new Gson().toJson(report));
    }
    private static double ms(long start){return (System.nanoTime()-start)/1e6;}
}
