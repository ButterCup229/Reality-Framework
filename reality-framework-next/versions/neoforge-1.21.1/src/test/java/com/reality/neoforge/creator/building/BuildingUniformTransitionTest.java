package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingUniformTransitionTest {
    private static final String A=UUID.randomUUID().toString(),B=UUID.randomUUID().toString();
    private static final BuildingScene.Box BOX=new BuildingScene.Box(new BuildingScene.Pos(-16,48,0),new BuildingScene.Pos(-1,63,15));
    private static Map<String,BuildingScene.Cell> cells(String name){var result=new HashMap<String,BuildingScene.Cell>();for(int x=-16;x<0;x++)for(int y=48;y<64;y++)for(int z=0;z<16;z++)result.put(new BuildingScene.Pos(x,y,z).key(),new BuildingScene.Cell(name));return result;}
    private static BuildingProjectionMap projection(List<Map<String,BuildingScene.ProjectionSlice>> sources,List<Boolean> legacy){return new BuildingProjectionMap(sources,legacy,state->{throw new AssertionError("transition comparison must not expand native states");},state->false);}
    private static Map<BlockPos,BuildingScene.Cell> visit(Map<String,BuildingScene.ProjectionSlice> sources){var out=new HashMap<BlockPos,BuildingScene.Cell>();sources.values().forEach(s->s.visit((p,c)->out.put(new BlockPos(p.x(),p.y(),p.z()),c)));return out;}
    @Test void equalFullConstantsSkipDifferentDescriptorsButLeavingOwnershipDoesNot(){
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"constant","minecraft:overworld",BOX,0,List.of(new BuildingScene.Phase(A,"A",0,"all",List.of(),BOX,true),new BuildingScene.Phase(B,"B",0,"all",List.of(),BOX,true)),new BuildingScene.Flow(List.of(),List.of()),true);
        var data=new BuildingScene.Recording(config,cells("minecraft:air"),Map.of(),Map.of(A,cells("minecraft:stone"),B,cells("minecraft:stone")));
        var a=data.projectionSlices(A);var b=data.projectionSlices(B);
        assertEquals(visit(a),visit(b));assertNotEquals(a.values().iterator().next(),b.values().iterator().next());
        var before=projection(List.of(a),List.of(false));var after=projection(List.of(b),List.of(false));
        assertTrue(after.difference(before).isEmpty());assertEquals(0,after.resolvedSections());
        assertEquals(4096,projection(List.of(),List.of()).difference(before).size(),"native restoration still changes ownership");
        assertEquals(4096,projection(List.of(b),List.of(true)).difference(before).size(),"legacy protection cannot reuse nonlegacy ownership");
        var edited=data.edit(B,new BuildingScene.Pos(-3,50,5),"minecraft:air","minecraft:glass").projectionSlices(B);
        assertTrue(projection(List.of(edited),List.of(false)).difference(before).contains(new BlockPos(-3,50,5)));
        var lower=projection(List.of(b,a),List.of(false,false));assertTrue(lower.difference(before).isEmpty(),"a proven full top layer hides added lower layers");
    }
}
