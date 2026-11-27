package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingUniformProjectionTest {
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air");
    private static final BuildingScene.Cell STONE=new BuildingScene.Cell("minecraft:stone");
    private static final BuildingScene.Cell GLASS=new BuildingScene.Cell("minecraft:glass");
    private static final BuildingScene.Pos SECTION=new BuildingScene.Pos(-2,-1,3);
    private static final BuildingScene.Box BOX=new BuildingScene.Box(new BuildingScene.Pos(-32,-16,48),new BuildingScene.Pos(-17,-1,63));
    private static Map<String,BuildingScene.Cell> slice(Map<String,BuildingScene.Cell> values){var s=BuildingCellMap.copyOf(values).storageSlices().get(SECTION.key());return s==null?Map.of():s;}
    private static BuildingScene.ProjectionSlice blank(Map<String,BuildingScene.Cell> chosen,BuildingScene.Box selected){
        return new BuildingScene.ProjectionSlice(BuildingProjectionCells.cover(Map.of(),SECTION,BOX,selected),Map.of(),chosen,BOX,selected,false,true,true);
    }
    private static void checkClaim(BuildingScene.ProjectionSlice source){
        var uniform=source.uniformCell(SECTION);if(uniform==null)return;
        var count=new int[1];source.visit((p,cell)->{assertEquals(uniform,cell);count[0]++;});assertEquals(4096,count[0]);
    }
    @Test void fullBlankAndExplicitUniformAgreeWithRealProjection(){
        var implicit=blank(Map.of(),BOX);assertEquals(AIR,implicit.uniformCell(SECTION));checkClaim(implicit);
        var cells=new HashMap<String,BuildingScene.Cell>();
        for(int x=-32;x<=-17;x++)for(int y=-16;y<=-1;y++)for(int z=48;z<=63;z++)cells.put(new BuildingScene.Pos(x,y,z).key(),STONE);
        var solid=blank(slice(cells),BOX);assertEquals(STONE,solid.uniformCell(SECTION));checkClaim(solid);
        cells.put("-32,-16,48",GLASS);assertNull(blank(slice(cells),BOX).uniformCell(SECTION));
        var partialAir=blank(slice(Map.of("-31,-15,49",AIR)),BOX);assertEquals(AIR,partialAir.uniformCell(SECTION));checkClaim(partialAir);
        assertNull(blank(slice(Map.of("-31,-15,49",STONE)),BOX).uniformCell(SECTION));
        assertNull(implicit.uniformCell(new BuildingScene.Pos(-1,-1,3)),"coordinates must match the proven section");
    }
    @Test void clippingMissingCoverageAndForeignMapsNeverClaimFullOwnership(){
        var clipped=new BuildingScene.Box(BOX.min(),new BuildingScene.Pos(-18,-1,63));
        assertNull(blank(Map.of(),clipped).uniformCell(SECTION));
        var missing=new BuildingScene.ProjectionSlice(slice(Map.of("-31,-15,49",AIR)),Map.of(),Map.of(),BOX,BOX,true,true,true);
        assertNull(missing.uniformCell(SECTION));
        var arbitrary=new HashMap<String,BuildingScene.Cell>();for(int i=0;i<4096;i++)arbitrary.put("foreign-"+i,AIR);
        assertNull(new BuildingScene.ProjectionSlice(arbitrary,Map.of(),Map.of(),BOX,BOX,true,true,true).uniformCell(SECTION));
    }
    @Test void fullStoredSliceProofDoesNotBuildTheDeferredCoordinateMask()throws Exception{
        var cells=new HashMap<String,BuildingScene.Cell>();
        for(int x=-32;x<=-17;x++)for(int y=-16;y<=-1;y++)for(int z=48;z<=63;z++)cells.put(new BuildingScene.Pos(x,y,z).key(),STONE);
        var stored=slice(cells);
        var positions=BuildingCellMap.Slice.class.getDeclaredField("positions");positions.setAccessible(true);
        assertNull(positions.get(stored));
        var projection=new BuildingScene.ProjectionSlice(stored,stored,stored,BOX,BOX,true,false,false);
        assertEquals(STONE,projection.uniformCell(SECTION));
        assertNull(projection.uniformCell(new BuildingScene.Pos(-1,-1,3)));
        assertNull(positions.get(stored),"a main-thread constant proof must not parse all 4096 positions");
        checkClaim(projection);
    }
    @Test void randomBoundaryAndLayerFlagsOnlyReturnProvenConstants(){
        var random=new Random(55418);
        for(int round=0;round<100;round++){
            var selected=new BuildingScene.Box(new BuildingScene.Pos(-34+random.nextInt(6),-18+random.nextInt(6),46+random.nextInt(6)),new BuildingScene.Pos(-19+random.nextInt(6),-3+random.nextInt(6),61+random.nextInt(6)));
            var first=new HashMap<String,BuildingScene.Cell>();var chosen=new HashMap<String,BuildingScene.Cell>();
            for(int i=0;i<10;i++)if(random.nextBoolean())chosen.put(new BuildingScene.Pos(-32+random.nextInt(16),-16+random.nextInt(16),48+random.nextInt(16)).key(),random.nextBoolean()?AIR:STONE);
            for(int flags=0;flags<8;flags++){
                boolean same=(flags&1)!=0,firstEmpty=(flags&2)!=0,empty=(flags&4)!=0;
                var coverage=BuildingProjectionCells.cover(Map.of(),SECTION,firstEmpty?BOX:null,!same&&empty?selected:null);
                checkClaim(new BuildingScene.ProjectionSlice(coverage,slice(first),slice(chosen),BOX,selected,same,firstEmpty,empty));
            }
        }
    }
}
