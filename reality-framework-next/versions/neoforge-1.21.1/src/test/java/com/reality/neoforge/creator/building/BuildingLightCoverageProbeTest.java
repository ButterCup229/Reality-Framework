package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assumptions.*;

class BuildingLightCoverageProbeTest{
    @Test void actualImmutableCoverage()throws Exception{
        String source=System.getenv("RF_LIGHT_COVERAGE_MANIFEST"),output=System.getenv("RF_LIGHT_COVERAGE_REPORT");assumeTrue(source!=null&&output!=null);
        Path manifest=Path.of(source).toRealPath();if(!manifest.toString().contains("run-outer-god-benchmark"))throw new AssertionError("Only marked fixture");
        var disk=new BuildingHybridStorage(manifest.getParent(),BuildingMcaDeltas::new);var entry=disk.read(manifest);var recording=entry.published();
        var cards=new ArrayList<String>();cards.add("base");for(var phase:recording.config().phases())cards.add(phase.id());var report=new ArrayList<Map<String,Object>>();
        for(String card:cards){
            var rows=recording.projectionSlices(card);var full=new HashSet<BuildingScene.Pos>();long cells=0;var names=new HashSet<String>();
            for(var row:rows.entrySet()){
                var p=BuildingScene.Pos.parse(row.getKey());var data=row.getValue().localCells(p);int count=0;for(var cell:data)if(cell!=null){count++;names.add(cell.block());}cells+=count;if(count==4096)full.add(p);
            }
            int eligible=0;for(var p:full){boolean complete=true;for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++)if(!full.contains(new BuildingScene.Pos(p.x()+dx,p.y()+dy,p.z()+dz)))complete=false;if(complete)eligible++;}
            report.add(Map.of("card",card,"sections",rows.size(),"completeSections",full.size(),"eligible",eligible,"cells",cells,"states",names));
        }
        Files.writeString(Path.of(output),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report));
    }
}
