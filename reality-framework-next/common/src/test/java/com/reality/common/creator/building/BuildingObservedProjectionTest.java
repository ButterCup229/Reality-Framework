package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingObservedProjectionTest {
    private static BuildingScene.Config config(BuildingScene.Box box) {
        return new BuildingScene.Config(UUID.randomUUID().toString(),"lazy","minecraft:overworld",box,0,
                List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
    }

    @Test void hugeBlankRangeOnlyDescribesObservedSectionsAndNeverCapturesOriginalAir() {
        var box=new BuildingScene.Box(new BuildingScene.Pos(-282,4,-267),new BuildingScene.Pos(375,246,319));
        var data=BuildingScene.Recording.empty(config(box)).markInitialized("base");
        var sections=List.of(new BuildingScene.Pos(-18,1,-17),new BuildingScene.Pos(0,4,0));
        var projected=data.projectionSlices("base",sections);
        assertEquals(2,projected.size());assertTrue(data.original().isEmpty());assertTrue(data.base().isEmpty());
        assertEquals("minecraft:air",data.selectedCell("base",new BuildingScene.Pos(375,246,319)).block());
        assertNull(data.selectedCell("base",new BuildingScene.Pos(376,246,319)));
        assertEquals(4096,projected.get("0,4,0").original().size());
        assertTrue(data.projectionSlices("base").isEmpty(),"stored-only API does not enumerate the cuboid");
        assertSame(data,data.markInitialized("base"));
    }

    @Test void partialBoundaryAndSavedOverridesMatchCoordinateLookup() {
        var box=new BuildingScene.Box(new BuildingScene.Pos(-2,14,-1),new BuildingScene.Pos(1,17,2));
        var data=BuildingScene.Recording.empty(config(box)).edit("base",new BuildingScene.Pos(0,16,0),"minecraft:stone","minecraft:glass");
        var sections=new ArrayList<BuildingScene.Pos>();
        for(int x=-1;x<=0;x++)for(int y=0;y<=1;y++)for(int z=-1;z<=0;z++)sections.add(new BuildingScene.Pos(x,y,z));
        var cells=new HashMap<String,BuildingScene.Cell>();
        for(var part:data.projectionSlices("base",sections).values()) {
            assertEquals(part.original().size(),part.original().entrySet().stream().count());
            part.visit((p,c)->assertNull(cells.put(p.key(),c),"no duplicate coordinates"));
        }
        assertEquals(box.volume(),cells.size());
        cells.forEach((key,cell)->assertEquals(data.selectedCell("base",BuildingScene.Pos.parse(key)),cell));
        assertEquals("minecraft:glass",cells.get("0,16,0").block());
        assertEquals("minecraft:stone",data.original().get("0,16,0").block());
        assertEquals(1,data.original().size());
        assertTrue(data.projectionSlices("base",List.of(new BuildingScene.Pos(100,0,100))).keySet().stream().noneMatch(k->k.startsWith("100,")));
    }

    @Test void overlappingEntryAndResultRangesPreserveNonEmptyEntryAndSparseResult() {
        var entryBox=new BuildingScene.Box(new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(4,64,4));
        var resultBox=new BuildingScene.Box(new BuildingScene.Pos(2,64,2),new BuildingScene.Pos(6,64,6));
        String card=UUID.randomUUID().toString(),check=UUID.randomUUID().toString();
        var flow=new BuildingScene.Flow(List.of(new BuildingScene.Check(check,"check",0,"all",List.of(),"")),List.of(
                new BuildingScene.Link(UUID.randomUUID().toString(),"root",check),new BuildingScene.Link(UUID.randomUUID().toString(),check,card)));
        for(boolean blank:List.of(false,true)) {
            var cfg=new BuildingScene.Config(UUID.randomUUID().toString(),"overlap","minecraft:overworld",entryBox,0,
                    List.of(new BuildingScene.Phase(card,"result",0,"all",List.of(),resultBox,true)),flow,blank);
            var data=BuildingScene.Recording.empty(cfg).edit("base",new BuildingScene.Pos(1,64,1),"minecraft:dirt","minecraft:stone")
                    .edit(card,new BuildingScene.Pos(3,64,3),"minecraft:dirt","minecraft:glass");
            var actual=new HashMap<String,BuildingScene.Cell>();
            data.projectionSlices(card,List.of(new BuildingScene.Pos(0,4,0))).values().forEach(s->s.visit((p,c)->actual.put(p.key(),c)));
            for(int x=0;x<16;x++)for(int z=0;z<16;z++){var p=new BuildingScene.Pos(x,64,z);assertEquals(data.selectedCell(card,p),actual.get(p.key()));}
            assertEquals("minecraft:stone",actual.get("1,64,1").block());assertEquals("minecraft:glass",actual.get("3,64,3").block());
        }
    }

    @Test void observingAnotherColumnRetainsUnchangedDescriptorsAndCompleteColumnsStayIndependent() {
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(31,79,15));
        var data=BuildingScene.Recording.empty(config(box));
        var first=new BuildingScene.Pos(0,4,0);var second=new BuildingScene.Pos(1,4,0);
        var before=data.projectionSlices("base",List.of(first)).get(first.key());
        var after=data.projectionSlices("base",List.of(first,second)).get(first.key());
        assertEquals(before,after);assertEquals(before.hashCode(),after.hashCode());
        assertTrue(data.needsObservedColumn("base",0,0,-4,20));
        assertFalse(data.needsObservedColumn("base",2,0,-4,20));
        var cells=new HashMap<String,BuildingScene.Cell>();
        for(int x=0;x<16;x++)for(int y=64;y<80;y++)for(int z=0;z<16;z++)cells.put(new BuildingScene.Pos(x,y,z).key(),new BuildingScene.Cell("minecraft:stone"));
        data=data.capture("base",cells,cells);
        assertFalse(data.needsObservedColumn("base",0,0,-4,20));
        assertTrue(data.needsObservedColumn("base",1,0,-4,20));
        assertEquals(data.projectionSlices("base").get(first.key()),data.projectionSlices("base",List.of(first)).get(first.key()));
    }

    @Test void worldBoundaryCoverageIsClippedAndFunctionalCandidatesAreColumnLocal() {
        var point=new BuildingScene.Pos(30_000_000,2047,-30_000_000);
        var data=BuildingScene.Recording.empty(config(new BuildingScene.Box(point,point)));
        var slice=data.projectionSlices("base",List.of(new BuildingScene.Pos(point.x()>>4,point.y()>>4,point.z()>>4))).values().iterator().next();
        assertEquals(1,slice.original().size());assertEquals(Set.of(point.key()),slice.original().keySet());
        data=data.edit("base",point,"minecraft:air","minecraft:chest");
        assertEquals(Set.of(point),data.functionalCandidatesInColumn(point.x()>>4,point.z()>>4,127,128,c->c.block().equals("minecraft:chest")));
        assertTrue(data.functionalCandidatesInColumn((point.x()>>4)-1,point.z()>>4,127,128,c->true).isEmpty());
    }
}
