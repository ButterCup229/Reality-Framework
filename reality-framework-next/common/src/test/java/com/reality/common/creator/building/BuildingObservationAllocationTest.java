package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingObservationAllocationTest {
    // Previous production expression, retained as a behavior oracle (see
    // light-frame-budget-20261113/before-allocation/BuildingScene.java).
    private static List<String> oldStarts(BuildingScene.Flow flow,List<BuildingScene.Phase> phases){
        var buildings=new ArrayList<String>();buildings.add("root");phases.forEach(p->buildings.add(p.id()));
        return buildings.stream().filter(id->flow.links().stream().anyMatch(l->l.from().equals(id))
                &&flow.links().stream().noneMatch(l->l.to().equals(id))).toList();
    }
    @Test void entryMatchesPreviousOrderingWithDisconnectedAndEmptyGraphs(){
        var random=new Random(10713);var phases=new ArrayList<BuildingScene.Phase>();
        for(int n=1;n<=32;n++)phases.add(new BuildingScene.Phase(new UUID(0,n).toString(),"card",0,"all",List.of()));
        var nodes=new ArrayList<String>();nodes.add("root");phases.forEach(p->nodes.add(p.id()));
        for(int trial=0;trial<200;trial++){
            Collections.shuffle(phases,random);var links=new ArrayList<BuildingScene.Link>();
            int count=trial%100;
            for(int i=0;i<count;i++)links.add(new BuildingScene.Link(new UUID(1,i).toString(),nodes.get(random.nextInt(nodes.size())),nodes.get(random.nextInt(nodes.size()))));
            var flow=new BuildingScene.Flow(List.of(),links);var expected=oldStarts(flow,phases);
            assertEquals(expected,flow.starts(phases));
            for(boolean removed:List.of(false,true))assertEquals(expected.isEmpty()?(removed?"":"root"):expected.getFirst(),flow.entry(phases,removed));
            assertThrows(UnsupportedOperationException.class,()->flow.starts(phases).add("bad"));
        }
        var flow=new BuildingScene.Flow(List.of(),List.of(new BuildingScene.Link(new UUID(1,0).toString(),"root",nodes.get(1))));
        assertThrows(NullPointerException.class,()->flow.entry(Arrays.asList((BuildingScene.Phase)null)));
        assertThrows(NullPointerException.class,()->flow.entry(null));
    }
    @Test void rectangleQueryMatchesPreviousAirCoverageAndDoesNotMutateMasks(){
        var random=new Random(113);var cell=new BuildingScene.Cell("minecraft:stone");
        for(var origin:List.of(new BuildingScene.Pos(-32,-16,-16),new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(30_000_000,2032,-30_000_000))){
            var section=new BuildingScene.Pos(origin.x()>>4,origin.y()>>4,origin.z()>>4);
            for(int stride:List.of(1,2,17,511)){
                var cells=new HashMap<String,BuildingScene.Cell>();
                for(int i=0;i<4096;i+=stride){int x=origin.x()+(i>>8),y=origin.y()+(i&15),z=origin.z()+((i>>4)&15);
                    if(x<=30_000_000&&y<=2047&&z<=30_000_000)cells.put(new BuildingScene.Pos(x,y,z).key(),cell);}
                var slice=BuildingCellMap.copyOf(cells).storageSlices().get(section.key());var before=slice.positionMask();
                for(int n=0;n<80;n++){
                    var a=new BuildingScene.Pos(Math.min(30_000_000,origin.x()+random.nextInt(24)-4),Math.min(2047,origin.y()+random.nextInt(24)-4),Math.max(-30_000_000,origin.z()+random.nextInt(24)-4));
                    var b=new BuildingScene.Pos(Math.min(30_000_000,origin.x()+random.nextInt(24)-4),Math.min(2047,origin.y()+random.nextInt(24)-4),Math.max(-30_000_000,origin.z()+random.nextInt(24)-4));
                    var box=new BuildingScene.Box(a,b);
                    assertEquals(BuildingProjectionCells.cover(slice,section,box,null)==slice,slice.containsBox(section,box),box.toString());
                }
                assertEquals(before,slice.positionMask());
            }
        }
    }
}
