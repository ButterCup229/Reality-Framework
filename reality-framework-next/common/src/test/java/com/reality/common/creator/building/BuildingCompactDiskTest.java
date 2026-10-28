package com.reality.common.creator.building;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCompactDiskTest {
    @TempDir Path path;
    @Test void independentDecoderChecksAllAxesNegativeCoordinatesAndMultiplePalettes()throws Exception{
        var box=new BuildingScene.Box(new BuildingScene.Pos(-32,-32,-32),new BuildingScene.Pos(31,31,31));
        var cfg=new BuildingScene.Config(UUID.randomUUID().toString(),"编码","minecraft:overworld",box,0,List.of());
        var expected=new HashMap<String,BuildingScene.Cell>();
        for(int x=-32;x<32;x++)for(int y=-20;y<20;y++)for(int z=-18;z<18;z++){if((x+y+z)%7==0)continue;expected.put(x+","+y+","+z,new BuildingScene.Cell((x+y+z)%3==0?"minecraft:stone":"minecraft:glass"));}
        try(var store=new BuildingSceneStore(path)){
            var row=store.publish(BuildingScene.Recording.empty(cfg).capture("base",expected,expected),0);var root=path.resolve("building-scenes");var manifest=JsonParser.parseString(Files.readString(root.resolve(cfg.id()+".json"))).getAsJsonObject();
            var decoded=new HashMap<String,String>();var refs=manifest.getAsJsonObject("draft").getAsJsonObject("base");
            for(var entry:refs.entrySet()){
                var xyz=Arrays.stream(entry.getKey().split(",")).mapToInt(Integer::parseInt).toArray();var part=JsonParser.parseString(Files.readString(root.resolve(cfg.id()+".slices").resolve(entry.getValue().getAsString()+".json"))).getAsJsonObject();var palette=part.getAsJsonArray("palette");
                var positions=part.getAsJsonArray("positions");int count=positions==null?4096:positions.size();var indices=new ArrayList<Integer>();
                if(part.has("values"))part.getAsJsonArray("values").forEach(v->indices.add(v.getAsInt()));
                else if(part.has("runs")){var runs=part.getAsJsonArray("runs");for(int i=0;i<runs.size();i+=2)for(int n=0;n<runs.get(i).getAsInt();n++)indices.add(runs.get(i+1).getAsInt());}
                else for(int i=0;i<count;i++)indices.add(0);
                assertEquals(count,indices.size());
                for(int i=0;i<count;i++){int local=positions==null?i:positions.get(i).getAsInt();String key=(xyz[0]*16+local/256)+","+(xyz[1]*16+local/16%16)+","+(xyz[2]*16+local%16);assertNull(decoded.put(key,palette.get(indices.get(i)).getAsString()));}
            }
            assertEquals(expected.size(),decoded.size());expected.forEach((k,v)->assertEquals(v.block(),decoded.get(k)));try(var read=new BuildingSceneStore(path)){assertEquals(row,read.get(cfg.id()));}
            var ref=refs.entrySet().iterator().next().getValue().getAsString();var file=root.resolve(cfg.id()+".slices").resolve(ref+".json");Files.writeString(file,"{\"sliceFormat\":1,\"palette\":[\"minecraft:air\"],\"positions\":[1,1]}");assertThrows(java.io.IOException.class,()->new BuildingSceneStore(path));
        }
    }
    @Test void existingVersionTwoCoordinateSlicesStillLoad()throws Exception{
        String id=UUID.randomUUID().toString(),ref=UUID.randomUUID().toString();var root=path.resolve("building-scenes");Files.createDirectories(root.resolve(id+".slices"));Files.writeString(root.resolve(id+".slices").resolve(ref+".json"),"{\"-1,64,2\":{\"block\":\"minecraft:chest\"}}");
        var box=new BuildingScene.Box(new BuildingScene.Pos(-1,64,2),new BuildingScene.Pos(-1,64,2));var cfg=new BuildingScene.Config(id,"旧分片","minecraft:overworld",box,0,List.of());var snapshot=new JsonObject();snapshot.add("config",new Gson().toJsonTree(cfg));var refs=new JsonObject();refs.addProperty("-1,4,0",ref);snapshot.add("original",refs);snapshot.add("base",refs);snapshot.add("states",new JsonObject());snapshot.add("initialized",new JsonObject());var manifest=new JsonObject();manifest.addProperty("storageFormat",2);manifest.addProperty("revision",1);manifest.add("draft",snapshot);manifest.addProperty("enabled",false);Files.writeString(root.resolve(id+".json"),manifest.toString());
        try(var store=new BuildingSceneStore(path)){assertEquals("minecraft:chest",store.get(id).draft().base().get("-1,64,2").block());}
    }
}
