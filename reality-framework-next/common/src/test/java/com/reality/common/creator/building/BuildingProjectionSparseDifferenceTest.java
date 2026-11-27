package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Compare optimized candidates to the actual projection, including owned air. */
class BuildingProjectionSparseDifferenceTest {
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air");
    private static final BuildingScene.Cell STONE=new BuildingScene.Cell("minecraft:stone");
    private static final BuildingScene.Cell GLASS=new BuildingScene.Cell("minecraft:glass");
    private static final String A=UUID.randomUUID().toString(),B=UUID.randomUUID().toString();

    private static BuildingScene.Box box(int min,int max){
        return new BuildingScene.Box(new BuildingScene.Pos(min,64,min),new BuildingScene.Pos(max,66,max));
    }
    private static BuildingScene.Config config(BuildingScene.Box first,boolean firstEmpty,BuildingScene.Box selected){
        return new BuildingScene.Config(UUID.randomUUID().toString(),"blank-difference","minecraft:overworld",first,0,
                List.of(new BuildingScene.Phase(A,"A",0,"all",List.of(),selected,true),
                        new BuildingScene.Phase(B,"B",0,"all",List.of(),selected,true)),
                new BuildingScene.Flow(List.of(),List.of()),firstEmpty);
    }
    private static List<BuildingScene.Pos> sections(){
        var result=new ArrayList<BuildingScene.Pos>();
        for(int x=-1;x<=2;x++)for(int z=-1;z<=2;z++)result.add(new BuildingScene.Pos(x,4,z));
        return result;
    }
    private static Map<BuildingScene.Pos,BuildingScene.Cell> visited(BuildingScene.ProjectionSlice slice){
        var result=new HashMap<BuildingScene.Pos,BuildingScene.Cell>();
        slice.visit((pos,cell)->assertNull(result.put(pos,cell)));
        return result;
    }
    private static Set<BuildingScene.Pos> expected(BuildingScene.ProjectionSlice next,BuildingScene.ProjectionSlice old){
        var after=visited(next);var before=visited(old);
        var keys=new HashSet<>(after.keySet());keys.addAll(before.keySet());
        keys.removeIf(key->Objects.equals(after.get(key),before.get(key)));
        return keys;
    }
    private static void assertExact(BuildingScene.ProjectionSlice next,BuildingScene.ProjectionSlice old){
        var changes=next.sparseChanges(old);
        assertNotNull(changes,"fixture should use the proven sparse path");
        assertEquals(expected(next,old),changes);
    }

    @Test void blankEntryAndResultsCompareSavedBlocksAndExplicitAirInBothDirections(){
        var range=box(-1,17);
        var actual=Map.of("-1,64,0",STONE,"1,64,1",STONE,"2,64,2",STONE,"3,64,3",STONE,"17,64,4",STONE);
        var data=new BuildingScene.Recording(config(range,true,range),actual,
                Map.of("-1,64,0",GLASS,"1,64,1",AIR,"2,64,2",STONE,"3,64,3",AIR),
                Map.of(A,Map.of("1,64,1",GLASS,"2,64,2",STONE,"17,64,4",AIR),
                        B,Map.of("-1,64,0",STONE,"2,64,2",AIR)));
        for(String from:List.of("base",A,B))for(String to:List.of("base",A,B)){
            var before=data.projectionSlices(from,sections());var after=data.projectionSlices(to,sections());
            assertEquals(before.keySet(),after.keySet());
            for(String section:before.keySet())assertExact(after.get(section),before.get(section));
        }
        assertTrue(data.projectionSlices(A,List.of(new BuildingScene.Pos(80,4,80))).keySet().stream()
                .noneMatch(key->key.equals("80,4,80")),"an unrelated unobserved column adds no air ownership");
    }

    @Test void blankResultsShareTheirAirInsideRangeAndTheUnchangedNonemptyEntryOutsideIt(){
        var first=box(0,20);var selected=box(4,17);
        var actual=Map.of("0,64,0",STONE,"5,64,5",STONE,"6,64,6",STONE,"20,64,20",STONE);
        var data=new BuildingScene.Recording(config(first,false,selected),actual,
                Map.of("0,64,0",GLASS,"5,64,5",STONE,"20,64,20",GLASS),
                Map.of(A,Map.of("5,64,5",GLASS,"6,64,6",AIR),B,Map.of("5,64,5",AIR,"6,64,6",STONE)));
        var before=data.projectionSlices(A,sections());var after=data.projectionSlices(B,sections());
        for(String section:before.keySet())assertExact(after.get(section),before.get(section));
        var cells=visited(after.get("0,4,0"));
        assertEquals(GLASS,cells.get(new BuildingScene.Pos(0,64,0)),"entry outside selected range remains visible");
        assertEquals(AIR,cells.get(new BuildingScene.Pos(5,64,5)),"blank result hides entry inside its range");
    }

    @Test void wholeExplicitAirSlicesAreRedundantButCaveAndVoidAirKeepTheirExactStates(){
        var range=new BuildingScene.Box(new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(15,79,15));
        var explicitAir=new HashMap<String,BuildingScene.Cell>();
        for(int x=0;x<16;x++)for(int y=64;y<80;y++)for(int z=0;z<16;z++)explicitAir.put(new BuildingScene.Pos(x,y,z).key(),AIR);
        var data=new BuildingScene.Recording(config(range,true,range),explicitAir,Map.of(),
                Map.of(A,explicitAir,B,Map.of("1,64,1",STONE)));
        var before=data.projectionSlices(A,sections()).get("0,4,0");
        var after=data.projectionSlices(B,sections()).get("0,4,0");
        assertEquals(4096,before.selected().size());
        assertExact(after,before);assertExact(before,after);
        assertEquals(Set.of(new BuildingScene.Pos(1,64,1)),after.sparseChanges(before));
        assertExact(data.projectionSlices("base",sections()).get("0,4,0"),before);
        for(String special:List.of("minecraft:cave_air","minecraft:void_air")){
            var changed=new HashMap<>(explicitAir);changed.put("0,64,0",new BuildingScene.Cell(special));
            var specific=data.capture(A,explicitAir,changed).projectionSlices(A,sections()).get("0,4,0");
            assertNull(after.sparseChanges(specific),"a mixed dense slice keeps the conservative fallback");
            assertTrue(expected(after,specific).contains(new BuildingScene.Pos(0,64,0)));
        }
    }

    @Test void nonemptyEntryAndChangedCoverageRetainRequiredClearsAndOwnership(){
        var range=box(0,7);
        var data=new BuildingScene.Recording(config(range,false,range),Map.of("0,64,0",STONE),Map.of(),Map.of());
        var entry=data.projectionSlices("base",sections()).get("0,4,0");
        var blank=data.projectionSlices(A,sections()).get("0,4,0");
        assertNull(blank.sparseChanges(entry));assertNull(entry.sparseChanges(blank));
        assertTrue(expected(blank,entry).contains(new BuildingScene.Pos(0,64,0)));

        var larger=box(0,10);var cfg=data.config();
        var expanded=data.configure(new BuildingScene.Config(cfg.id(),cfg.name(),cfg.dimension(),cfg.box(),cfg.priority(),
                List.of(new BuildingScene.Phase(A,"A",0,"all",List.of(),larger,true),cfg.phases().get(1)),cfg.flow(),cfg.empty()));
        var wider=expanded.projectionSlices(A,sections()).get("0,4,0");
        assertNull(wider.sparseChanges(blank));assertNull(blank.sparseChanges(wider));
        assertTrue(expected(wider,blank).contains(new BuildingScene.Pos(10,64,10)),"unowned null and owned air differ");
    }

    @Test void changedOriginalIdentityAndNewlyCapturedPointsRemainConservative(){
        var range=box(0,7);
        var data=BuildingScene.Recording.empty(config(range,true,range));
        var old=data.projectionSlices(A,sections()).get("0,4,0");
        var changed=data.edit(A,new BuildingScene.Pos(1,64,1),"minecraft:stone","minecraft:glass")
                .projectionSlices(A,sections()).get("0,4,0");
        assertNull(changed.sparseChanges(old));assertNull(old.sparseChanges(changed));
        assertEquals(Set.of(new BuildingScene.Pos(1,64,1)),expected(changed,old));
        var capturedAir=new BuildingScene.Recording(data.config(),Map.of("1,64,1",STONE),data.base(),data.states())
                .projectionSlices(A,sections()).get("0,4,0");
        assertNull(capturedAir.sparseChanges(old));
        assertTrue(expected(capturedAir,old).isEmpty(),"changed original identity is conservative even when display stays air");
    }

    @Test void slicesFromDifferentSectionsCannotShareTheirLocalCoverageBits(){
        var range=box(0,31);var data=BuildingScene.Recording.empty(config(range,true,range));
        var slices=data.projectionSlices(A,sections());
        var left=slices.get("0,4,0");var right=slices.get("1,4,0");
        assertEquals(left.positionMask(),right.positionMask());
        assertNull(left.sparseChanges(right));
        assertFalse(expected(left,right).isEmpty());
    }

    @Test void changedSharedEntryOutsideBlankResultsCannotBeSkipped(){
        var data=BuildingScene.Recording.empty(config(box(0,20),false,box(4,17)))
                .capture("base",Map.of("0,64,0",STONE),Map.of("0,64,0",STONE));
        var old=data.projectionSlices(A,sections()).get("0,4,0");
        var changed=data.edit("base",new BuildingScene.Pos(0,64,0),"minecraft:stone","minecraft:glass")
                .projectionSlices(B,sections()).get("0,4,0");
        assertNull(changed.sparseChanges(old));
        assertEquals(Set.of(new BuildingScene.Pos(0,64,0)),expected(changed,old));
    }

    @Test void randomizedSparseResultsAlwaysEqualFullVisitIncludingNegativeBoundaries(){
        var random=new Random(0x511CE);
        int sparseCases=0,fallbackCases=0;
        for(int trial=0;trial<48;trial++){
            var first=box(-3,trial%3==0?5:18);var selected=trial%2==0?first:box(2,19);
            var actual=new HashMap<String,BuildingScene.Cell>();var base=new HashMap<String,BuildingScene.Cell>();
            var a=new HashMap<String,BuildingScene.Cell>();var b=new HashMap<String,BuildingScene.Cell>();
            for(int n=0;n<24;n++){
                var pos=new BuildingScene.Pos(random.nextInt(23)-3,64+random.nextInt(3),random.nextInt(23)-3);
                String key=pos.key();actual.put(key,random.nextBoolean()?STONE:AIR);
                if(first.contains(pos)&&random.nextBoolean())base.put(key,random.nextBoolean()?GLASS:AIR);
                if(selected.contains(pos)&&random.nextBoolean())a.put(key,random.nextBoolean()?STONE:AIR);
                if(selected.contains(pos)&&random.nextBoolean())b.put(key,random.nextBoolean()?GLASS:AIR);
            }
            var data=new BuildingScene.Recording(config(first,trial%3!=0,selected),actual,base,Map.of(A,a,B,b));
            for(String from:List.of("base",A))for(String to:List.of(A,B)){
                var before=data.projectionSlices(from,sections());var after=data.projectionSlices(to,sections());
                for(String key:before.keySet())if(after.containsKey(key)){
                    var next=after.get(key);var old=before.get(key);var delta=next.sparseChanges(old);
                    if(delta==null){fallbackCases++;continue;}
                    sparseCases++;assertEquals(expected(next,old),delta,"trial="+trial+", section="+key);
                }
            }
        }
        assertTrue(sparseCases>100);assertTrue(fallbackCases>0);
    }
}
