package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingProjectionSlicesTest {
    @Test void lazySectionsMatchOldSelectionForRangesAirAndNegativeCoordinates(){
        var box=new BuildingScene.Box(new BuildingScene.Pos(-20,-17,-2),new BuildingScene.Pos(20,17,2));
        String other=UUID.randomUUID().toString(),third=UUID.randomUUID().toString();
        var partial=new BuildingScene.Box(new BuildingScene.Pos(-4,0,-2),new BuildingScene.Pos(19,17,2));
        var c=new BuildingScene.Config(UUID.randomUUID().toString(),"sections","minecraft:overworld",box,0,List.of(new BuildingScene.Phase(other,"air",0,"all",List.of(),partial,true),new BuildingScene.Phase(third,"overlay",0,"all",List.of(),box,false)),new BuildingScene.Flow(List.of(),List.of()),false);
        var cells=new HashMap<String,BuildingScene.Cell>();for(int x=-20;x<=20;x++)for(int y=-17;y<=17;y++)for(int z=-2;z<=2;z++)cells.put(new BuildingScene.Pos(x,y,z).key(),new BuildingScene.Cell("minecraft:stone"));
        var r=BuildingScene.Recording.empty(c).capture("base",cells,cells).edit(other,new BuildingScene.Pos(0,0,0),"minecraft:stone","minecraft:glass").edit(third,new BuildingScene.Pos(0,0,0),"minecraft:stone","minecraft:glass");
        for(String phase:List.of("base",other,third)){
            var projected=new HashMap<String,BuildingScene.Cell>();r.projectionSlices(phase).values().forEach(s->s.visit((p,cell)->projected.put(p.key(),cell)));
            assertEquals(r.selectedCells(phase),projected);
        }
        var before=r.projectionSlices("base");var after=r.projectionSlices(third);
        assertEquals(1,before.keySet().stream().filter(k->!before.get(k).equals(after.get(k))).count());
        var edited=r.edit("base",new BuildingScene.Pos(0,0,0),"minecraft:stone","minecraft:glass").projectionSlices("base");
        assertEquals(1,before.keySet().stream().filter(k->!before.get(k).equals(edited.get(k))).count());
    }
}
