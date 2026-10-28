package com.reality.common.creator.building;

import com.google.gson.Gson;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Run in a 192 MiB worker: the fixture itself exceeds that heap, without being held in a String. */
@EnabledIfSystemProperty(named="reality.buildingLoadStress",matches="true")
class BuildingLegacyLoadStressTest {
    @TempDir Path data;
    @Test void fiveCardsAndBothSnapshotsLoadWithBoundedHeapAndPreserveEveryCoordinate()throws Exception {
        int count=655360;String id=UUID.randomUUID().toString();var phases=new ArrayList<BuildingScene.Phase>();
        for(int i=0;i<4;i++)phases.add(new BuildingScene.Phase(UUID.randomUUID().toString(),"卡"+i,i,"all",List.of()));
        var config=new BuildingScene.Config(id,"五卡大建筑","minecraft:overworld",new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(255,79,31)),0,phases);
        var root=data.resolve("building-scenes");Files.createDirectories(root);var file=root.resolve(id+".json");
        try(var writer=new JsonWriter(Files.newBufferedWriter(file))){
            writer.beginObject().name("revision").value(7).name("enabled").value(true);
            for(String snapshot:List.of("draft","published")){
                writer.name(snapshot).beginObject().name("config");new Gson().toJson(config,BuildingScene.Config.class,writer);
                writer.name("original");cells(writer,count,0);writer.name("base");cells(writer,count,1);
                writer.name("states").beginObject();for(var phase:phases){writer.name(phase.id());cells(writer,count,phase.priority()+2);}writer.endObject();writer.endObject();
            }writer.endObject();
        }
        long bytes=Files.size(file);assertTrue(bytes>233_629_561L,"larger than the user's failure offset");byte[] before=digest(file);long started=System.nanoTime();
        try(var store=new BuildingSceneStore(data)){
            var entry=store.get(id);assertSame(entry.draft(),entry.published());var r=entry.draft();assertEquals(count,r.original().size());assertEquals(4,r.states().size());
            for(int i=0;i<count;i++){
                String key=key(i);assertEquals("minecraft:stone",r.original().get(key).block());assertEquals(block(i,1),r.base().get(key).block());
                for(var phase:phases)assertEquals(block(i,phase.priority()+2),r.states().get(phase.id()).get(key).block());
            }
            assertArrayEquals(before,digest(file));
            System.out.printf(Locale.ROOT,"BUILDING_LEGACY_LOAD_PASS bytes=%d cellsPerCard=%d cards=5 snapshots=2 heapMaxMiB=%d readAndVerifyMs=%.1f%n",bytes,count,Runtime.getRuntime().maxMemory()/1048576,(System.nanoTime()-started)/1_000_000d);
        }
    }
    private static String key(int i){return (i/2560)+","+(i/32%80)+","+(i%32);}
    private static String block(int i,int phase){return phase!=0&&i==phase?"minecraft:glass":"minecraft:stone";}
    private static void cells(JsonWriter writer,int count,int phase)throws IOException{
        writer.beginObject();for(int i=0;i<count;i++)writer.name(key(i)).beginObject().name("block").value(block(i,phase)).endObject();writer.endObject();
    }
    private static byte[] digest(Path file)throws Exception{
        var hash=MessageDigest.getInstance("SHA-256");try(var in=Files.newInputStream(file)){var buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1)hash.update(buffer,0,n);}return hash.digest();
    }
}
