package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCaptureBufferTest {
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air"),STONE=new BuildingScene.Cell("minecraft:stone");
    static BuildingScene.Recording empty(BuildingScene.Box box){return BuildingScene.Recording.empty(new BuildingScene.Config(UUID.randomUUID().toString(),"capture","minecraft:overworld",box,0,List.of()));}
    @Test void clippedNegativeSectionsPreserveEveryCoordinateAndProtectedHoles(){
        var box=new BuildingScene.Box(new BuildingScene.Pos(-19,-3,-17),new BuildingScene.Pos(18,19,2));
        var before=empty(box);var buffer=new BuildingCaptureBuffer(box);var expected=new HashMap<String,BuildingScene.Cell>();var originals=new HashMap<String,BuildingScene.Cell>();var visited=new HashSet<String>();
        while(!buffer.complete()){
            var p=buffer.position();assertTrue(box.contains(p));assertTrue(visited.add(p.key()));
            if((p.x()+p.y()+p.z())%13==0)buffer.accept(null,null);
            else {var cell=(p.x()&1)==0?AIR:STONE;originals.put(p.key(),cell);expected.put(p.key(),AIR);buffer.accept(cell,AIR);}
        }
        assertEquals(box.volume(),visited.size());var result=buffer.finish(before,"base");
        assertEquals(originals,result.original());assertEquals(expected,result.base());assertTrue(before.original().isEmpty());assertFalse(result.initialized("base"));
        assertThrows(IllegalStateException.class,()->buffer.finish(before,"base"));
    }
    @Test void cancelAndInvalidPairsCannotMutateThePublishedRecording(){
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(31,31,31));
        var before=empty(box);var buffer=new BuildingCaptureBuffer(box);
        for(int i=0;i<4097;i++)buffer.accept(AIR,STONE);
        var pos=buffer.position();assertThrows(IllegalArgumentException.class,()->buffer.accept(AIR,null));assertEquals(pos,buffer.position());
        assertThrows(IllegalStateException.class,()->buffer.finish(before,"base"));assertTrue(before.base().isEmpty());
    }
    @Test void completeAirCaptureStaysCompactAndSharesOriginalUntilEdited(){
        var box=new BuildingScene.Box(new BuildingScene.Pos(-16,0,-16),new BuildingScene.Pos(31,31,31));
        var buffer=new BuildingCaptureBuffer(box);while(!buffer.complete())buffer.accept(AIR,AIR);
        var result=buffer.finish(empty(box),"base");assertEquals(box.volume(),result.base().size());
        var a=(BuildingCellMap)result.original();var b=(BuildingCellMap)result.base();
        for(var e:a.storageSlices().entrySet())assertSame(e.getValue(),b.storageSlices().get(e.getKey()));
        var changed=result.edit("base",new BuildingScene.Pos(0,0,0),STONE,STONE);
        assertEquals(AIR,changed.original().get("0,0,0"));assertEquals(STONE,changed.base().get("0,0,0"));assertEquals(AIR,result.base().get("0,0,0"));
        assertSame(b.storageSlices().get("-1,0,-1"),((BuildingCellMap)changed.base()).storageSlices().get("-1,0,-1"));
        assertSame(changed,changed.edit("base",new BuildingScene.Pos(0,0,0),STONE,STONE));
    }
    @Test void compactMergeRetainsMissingVersusExplicitAirAndValidatesBounds(){
        var a=BuildingCellMap.sparseSection(0,0,0,List.of(STONE),new int[]{1,2},null);
        var b=BuildingCellMap.sparseSection(0,0,0,List.of(AIR),new int[]{2,3},null);
        assertEquals(Map.of("0,0,1",STONE,"0,0,2",STONE,"0,0,3",AIR),a.with(b,true));
        assertEquals(Map.of("0,0,1",STONE,"0,0,2",AIR,"0,0,3",AIR),a.with(b,false));
        var recording=empty(new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(0,0,2)));
        assertThrows(IllegalArgumentException.class,()->recording.capture("base",a,b));
        assertThrows(IllegalArgumentException.class,()->recording.capture("base",b,b));
    }

    @Test void sectionReaderMatchesIndividualCellsAcrossClippedAndNegativeSections() {
        var box = new BuildingScene.Box(new BuildingScene.Pos(-18,-17,-2),new BuildingScene.Pos(17,19,33));
        var individual = new BuildingCaptureBuffer(box);
        var batched = new BuildingCaptureBuffer(box);
        assertEquals(4*4*4,box.sectionCount());
        int visited = 0;
        while (!batched.complete()) {
            var start = batched.position();
            final boolean uniform = ((start.x()>>4)+(start.y()>>4)) % 2 == 0;
            BuildingCaptureBuffer.SectionReader reader = (x,y,z) ->
                    (x*7+y*3+z)%11==0 ? null : (x%2==0 ? AIR : STONE);
            var solid = (start.z()>>4)==0 ? STONE : null;
            var replacement = start.y()<0 ? AIR : null;
            int n = uniform ? batched.acceptUniform(solid,solid==null?null:replacement)
                    : batched.acceptSection(reader,replacement);
            for (int i=0; i<n; i++) {
                var at=individual.position();
                assertEquals(start.x()>>4,at.x()>>4);assertEquals(start.y()>>4,at.y()>>4);assertEquals(start.z()>>4,at.z()>>4);
                var cell = uniform ? solid : reader.get(at.x()&15,at.y()&15,at.z()&15);
                individual.accept(cell, cell==null || replacement==null ? cell : replacement);
            }
            visited += n;
        }
        var before=empty(box);
        assertEquals(box.volume(),visited);
        assertTrue(individual.complete());
        assertEquals(box.sectionCount(),individual.completedSections());
        assertEquals(box.sectionCount(),batched.completedSections());
        assertEquals(individual.finish(before,"base"),batched.finish(before,"base"));
        assertThrows(IllegalStateException.class,()->batched.acceptUniform(AIR,null));
    }

    @Test void edgeValidationRejectsOccupiedCellsOutsideEachFace() {
        var corner=new BuildingScene.Pos(-16,-16,-16);
        var limit=new BuildingScene.Box(new BuildingScene.Pos(-14,-14,-14),new BuildingScene.Pos(-3,-3,-3));
        for(var outside:List.of("-15,-8,-8","-2,-8,-8","-8,-15,-8","-8,-2,-8","-8,-8,-15","-8,-8,-2")){
            var rows=new BuildingCaptureBuffer(new BuildingScene.Box(corner,new BuildingScene.Pos(-1,-1,-1)));
            var pos=BuildingScene.Pos.parse(outside);
            rows.acceptSection((x,y,z)->(x==8 && y==8 && z==8 || x==pos.x()+16 && y==pos.y()+16 && z==pos.z()+16)?STONE:null,null);
            var base=rows.finish(empty(new BuildingScene.Box(corner,new BuildingScene.Pos(-1,-1,-1))),"base").base();
            assertThrows(IllegalArgumentException.class,()->empty(limit).capture("base",base,base),outside);
        }
    }

    @Test void nativeWordsAreOwnedAndOnlyUsedLocalPaletteEntriesAreResolved(){
        // Five bits produce 12 entries per word, leaving four real lanes in the last word.
        int bits=5, per=64/bits;
        var words=new long[(4095/per)+1];var expected=new BuildingScene.Cell[4096];
        for(int i=0;i<4096;i++){
            int x=i&15,y=i>>>8,z=(i>>>4)&15;
            int id=(x+3*y+z)%7==0?16:2;expected[i]=id==16?STONE:AIR;
            words[i/per]|=(long)id<<((i%per)*bits);
        }
        words[words.length-1]|=31L<<(4*bits); // unused padding is not a palette entry
        var box=new BuildingScene.Box(new BuildingScene.Pos(-16,0,32),new BuildingScene.Pos(-1,15,47));
        for(boolean clipped:new boolean[]{false,true}){
            var range=clipped?new BuildingScene.Box(new BuildingScene.Pos(-13,2,35),new BuildingScene.Pos(-2,15,47)):box;
            var buffer=new BuildingCaptureBuffer(range);
            var input=words.clone();var calls=new HashSet<Integer>();
            buffer.acceptPacked(bits,input,17,id->{
                assertTrue(calls.add(id));return id==16?STONE:clipped?null:AIR;
            },clipped?AIR:null);
            assertEquals(Set.of(2,16),calls);
            assertEquals(1,buffer.packedSections());
            assertEquals(clipped?0:1,buffer.copiedPackedSections());
            Arrays.fill(input,-1); // subsequent live chunk edits must not affect the recording
            var recording=buffer.finish(empty(range),"base");
            for(int i=0;i<4096;i++){
                var at=new BuildingScene.Pos(-16+(i&15),i>>>8,32+((i>>>4)&15));
                var cell=range.contains(at) && (!clipped || expected[i]!=AIR)?expected[i]:null;
                assertEquals(cell,recording.original().get(at.key()));
                assertEquals(clipped && cell!=null?AIR:cell,recording.base().get(at.key()));
            }
            var map=(BuildingCellMap)recording.original();
            var slice=map.storageSlices().values().iterator().next();
            var cells=slice.localCells(slice.section());
            slice.preparedSource();
            assertArrayEquals(cells,slice.localCells(slice.section()));
        }
        var tiny=new BuildingCaptureBuffer(new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(0,0,0)));
        tiny.acceptPacked(bits,words,17,id->{assertEquals(16,id,"outside palette entry was resolved");return STONE;},null);
        assertEquals(1,tiny.completedSections());
        var bad=words.clone();bad[5]=31;
        var rejected=new BuildingCaptureBuffer(box);
        assertThrows(IllegalArgumentException.class,()->rejected.acceptPacked(5,bad,17,ignored->STONE,null));
        assertEquals(0,rejected.completedSections());
    }

    @Test void mayResumeBulkReadingOnlyAfterTheCurrentPartialSectionFinishes() {
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(31,15,15));
        var buffer=new BuildingCaptureBuffer(box);
        buffer.accept(AIR,AIR);
        assertThrows(IllegalStateException.class,()->buffer.acceptUniform(STONE,null));
        for(int i=1;i<4096;i++)buffer.accept(null,null);
        assertTrue(buffer.atSectionStart());
        assertEquals(4096,buffer.acceptUniform(STONE,null));
        var result=buffer.finish(empty(box),"base");
        assertEquals(2,buffer.completedSections());
        assertEquals(4097,result.base().size());
        assertEquals(1,new BuildingCaptureBuffer(box).existingInSection(result.base()));
        assertEquals(STONE,result.base().get("31,15,15"));
        assertNull(result.base().get("1,0,0"));
    }
}
