package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingHybridStorage;
import com.reality.common.creator.building.BuildingScene;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Replay actual sparse Outer God sections whose full ownership excludes native-world reads. */
class BuildingEncoderWidthProbeTest {
    record Input(SectionPos section,List<BuildingScene.ProjectionSlice> layers){}

    @Test void replaySameSectionCompilation() throws Exception {
        String directory=System.getenv("RF_ENCODER_REPLAY");
        assumeTrue(directory!=null,"Explicit isolated Outer God fixture only");
        var root=Path.of(directory).toRealPath();
        assertTrue(Files.isRegularFile(root.resolve("memory-fixture.marker")));
        var scenes=root.resolve("building-scenes");
        var storage=new BuildingHybridStorage(scenes,BuildingMcaDeltas::new);
        var rec=storage.read(scenes.resolve("6fe58b05-e42c-4e6e-8a82-5a847ed6f3dd.json")).draft();
        String phase="13b3b4e6-eab9-482e-9d45-256151f83ace";
        var observed=rec.projectionSlices(phase).keySet().stream().map(BuildingScene.Pos::parse).toList();
        var entries=new ArrayList<>(rec.projectionSlices(phase,observed).entrySet());
        entries.sort(Map.Entry.comparingByKey());Collections.shuffle(entries,new Random(21874));
        var inputs=new ArrayList<Input>();
        for(var e:entries){
            var p=BuildingScene.Pos.parse(e.getKey());
            var source=e.getValue().preparedForClient(p);
            if(source==null||source.coverage().cardinality()==4096)continue;
            inputs.add(new Input(SectionPos.of(p.x(),p.y(),p.z()),List.of(e.getValue())));
            if(inputs.size()==1024)break;
        }
        assertEquals(1024,inputs.size());
        List<String> expected=null;
        var rows=new ArrayList<String>(List.of("round,workers,sections,wall_ms"));
        var jobs=inputs.stream().<Callable<String>>map(in->()->BuildingBulkSection.prepare(in.layers,null,in.section).hash()).toList();
        int[] widths={1,2,6};var pools=new ArrayList<ExecutorService>();
        try{
            for(int n:widths)pools.add(Executors.newFixedThreadPool(n));
            for(int round=0;round<7;round++)for(int step=0;step<3;step++){
                int which=(round+step)%3;
                long start=System.nanoTime();
                var hashes=new ArrayList<String>(jobs.size());
                for(var job:pools.get(which).invokeAll(jobs))hashes.add(job.get());
                double ms=(System.nanoTime()-start)/1e6;
                if(expected==null)expected=hashes;else assertEquals(expected,hashes);
                if(round>0)rows.add(round+","+widths[which]+","+inputs.size()+","+ms);
            }
        }finally{for(var pool:pools)pool.shutdownNow();}
        Files.write(root.resolve("encoder-width.csv"),rows,StandardOpenOption.CREATE_NEW);
    }
}
