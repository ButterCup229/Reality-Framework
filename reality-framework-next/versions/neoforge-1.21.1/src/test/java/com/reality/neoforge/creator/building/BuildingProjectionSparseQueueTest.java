package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Queue regressions use real projection visits as the display/ownership oracle. */
class BuildingProjectionSparseQueueTest {
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air");
    private static final BuildingScene.Cell STONE=new BuildingScene.Cell("minecraft:stone");
    private static final BuildingScene.Cell GLASS=new BuildingScene.Cell("minecraft:glass");
    private static final String A=UUID.randomUUID().toString(),B=UUID.randomUUID().toString();

    private static BuildingScene.Config config(BuildingScene.Box entry,boolean entryEmpty,BuildingScene.Box selected){
        return new BuildingScene.Config(UUID.randomUUID().toString(),"queue","minecraft:overworld",entry,0,
                List.of(new BuildingScene.Phase(A,"A",0,"all",List.of(),selected,true),
                        new BuildingScene.Phase(B,"B",0,"all",List.of(),selected,true)),
                new BuildingScene.Flow(List.of(),List.of()),entryEmpty);
    }
    private static BuildingProjectionMap projection(List<Map<String,BuildingScene.ProjectionSlice>> sources){
        return new BuildingProjectionMap(sources,Collections.nCopies(sources.size(),false),
                value->{throw new AssertionError("difference must not resolve block states");},state->false);
    }
    private static Map<BlockPos,BuildingScene.Cell> visited(List<Map<String,BuildingScene.ProjectionSlice>> layers){
        var result=new HashMap<BlockPos,BuildingScene.Cell>();
        for(var layer:layers)for(var source:layer.values())source.visit((p,cell)->result.putIfAbsent(new BlockPos(p.x(),p.y(),p.z()),cell));
        return result;
    }
    private static Set<BlockPos> expected(List<Map<String,BuildingScene.ProjectionSlice>> after,List<Map<String,BuildingScene.ProjectionSlice>> before){
        var next=visited(after);var old=visited(before);var points=new HashSet<>(next.keySet());points.addAll(old.keySet());
        points.removeIf(point->Objects.equals(next.get(point),old.get(point)));return points;
    }
    private static void assertCovers(BuildingPendingSet queue,Set<BlockPos> actual){
        for(var point:actual)assertTrue(queue.contains(point),"missing changed position "+point);
    }

    @Test void hugeBlankRangeDoesNotReplayNinetyThreeMillionUnchangedAirCells(){
        var range=new BuildingScene.Box(new BuildingScene.Pos(-282,4,-267),new BuildingScene.Pos(375,246,319));
        var data=new BuildingScene.Recording(config(range,true,range),
                Map.of("1,64,1",AIR,"300,200,300",AIR),Map.of("1,64,1",STONE),
                Map.of(A,Map.of("1,64,1",GLASS,"300,200,300",STONE)));
        var observed=new ArrayList<BuildingScene.Pos>();
        for(int x=-18;x<=23;x++)for(int y=0;y<=15;y++)for(int z=-17;z<=19;z++)observed.add(new BuildingScene.Pos(x,y,z));
        var beforeSource=data.projectionSlices("base",observed);var afterSource=data.projectionSlices(A,observed);
        var before=projection(List.of(beforeSource));var after=projection(List.of(afterSource));
        // Every old entry/result descriptor differs in same/empty source layout,
        // so the prior conservative path would replay this complete mask.
        assertEquals(beforeSource.size(),beforeSource.keySet().stream().filter(key->!beforeSource.get(key).equals(afterSource.get(key))).count());
        assertEquals(range.volume(),before.difference(null).size());
        var queue=after.difference(before);
        assertEquals(Set.of(new BlockPos(1,64,1),new BlockPos(300,200,300)),new HashSet<>(queue));
        assertEquals(0,before.resolvedSections());assertEquals(0,after.resolvedSections());

        // Exhaustively visit representative full, face, edge, corner and edited
        // slices. The independent common tests exhaust all cells of small ranges;
        // this large fixture intentionally does not materialize 93M map entries.
        var checked=new HashSet<String>();
        for(int x:new int[]{-18,0,23})for(int y:new int[]{0,4,15})for(int z:new int[]{-17,0,19})checked.add(new BuildingScene.Pos(x,y,z).key());
        checked.add("18,12,18");
        for(String key:checked){
            var expected=expected(List.of(Map.of(key,afterSource.get(key))),List.of(Map.of(key,beforeSource.get(key))));
            var sparse=afterSource.get(key).sparseChanges(beforeSource.get(key));assertNotNull(sparse);
            var actual=new HashSet<BlockPos>();for(var pos:sparse)actual.add(new BlockPos(pos.x(),pos.y(),pos.z()));
            assertEquals(expected,actual);
            assertCovers(queue,expected);
        }
        System.out.printf(Locale.ROOT,"AIR_QUEUE sections=%d prior_full_mask=%d changed_positions=%d visited_fixture_sections=%d%n",
                observed.size(),range.volume(),queue.size(),checked.size());
    }

    @Test void sharedPriorityLayersKeepRequiredChangesEvenWhenAnotherLayerHidesThem(){
        var range=new BuildingScene.Box(new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(7,66,7));
        var observed=List.of(new BuildingScene.Pos(0,4,0));
        var lower=new BuildingScene.Recording(config(range,true,range),Map.of("1,64,1",AIR),Map.of("1,64,1",STONE),Map.of());
        var upper=new BuildingScene.Recording(config(range,true,range),Map.of("1,64,1",AIR,"2,64,2",AIR),Map.of(),
                Map.of(A,Map.of("1,64,1",GLASS),B,Map.of("2,64,2",STONE)));
        var low=lower.projectionSlices("base",observed);var a=upper.projectionSlices(A,observed);var b=upper.projectionSlices(B,observed);
        var before=List.of(a,low);var after=List.of(b,low);
        var queue=projection(after).difference(projection(before));
        assertEquals(expected(after,before),new HashSet<>(queue));
        assertEquals(AIR,visited(after).get(new BlockPos(1,64,1)),"higher-layer implicit air hides the lower stone");

        var reversed=List.of(low,b);var reordered=projection(reversed).difference(projection(after));
        assertCovers(reordered,expected(reversed,after));
        assertTrue(reordered.contains(new BlockPos(1,64,1)),"changing priority reveals the correct lower state");

        var hiddenChange=projection(List.of(a,b)).difference(projection(List.of(a,low)));
        assertCovers(hiddenChange,expected(List.of(a,b),List.of(a,low)));
    }

    @Test void entryExitNewOriginalAndLegacyChangesKeepTheCompleteNecessaryMask(){
        var range=new BuildingScene.Box(new BuildingScene.Pos(-2,64,-2),new BuildingScene.Pos(3,66,3));
        var observed=new ArrayList<BuildingScene.Pos>();for(int x=-1;x<=0;x++)for(int z=-1;z<=0;z++)observed.add(new BuildingScene.Pos(x,4,z));
        var data=BuildingScene.Recording.empty(config(range,true,range));var sources=data.projectionSlices(A,observed);
        var active=projection(List.of(sources));var empty=projection(List.of());
        var entering=active.difference(empty);var exiting=empty.difference(active);
        assertEquals(expected(List.of(sources),List.of()),new HashSet<>(entering));
        assertEquals(expected(List.of(),List.of(sources)),new HashSet<>(exiting));
        var edited=data.edit(A,new BuildingScene.Pos(1,64,1),"minecraft:stone","minecraft:glass").projectionSlices(A,observed);
        assertCovers(projection(List.of(edited)).difference(active),expected(List.of(edited),List.of(sources)));
        var legacy=new BuildingProjectionMap(List.of(sources),List.of(true),
                value->{throw new AssertionError("legacy flag change must not expand blocks");},state->false);
        assertEquals(range.volume(),legacy.difference(active).size());
    }

    @Test void shiftedResultRangeAndSmallEntryMaintainOwnedAirAtBoundaries(){
        var entry=new BuildingScene.Box(new BuildingScene.Pos(0,64,0),new BuildingScene.Pos(0,64,0));
        var range=new BuildingScene.Box(new BuildingScene.Pos(-2,64,-2),new BuildingScene.Pos(3,66,3));
        var shifted=new BuildingScene.Box(new BuildingScene.Pos(1,64,1),new BuildingScene.Pos(6,66,6));
        var observed=new ArrayList<BuildingScene.Pos>();for(int x=-1;x<=0;x++)for(int z=-1;z<=0;z++)observed.add(new BuildingScene.Pos(x,4,z));
        var data=new BuildingScene.Recording(config(entry,false,range),Map.of("0,64,0",STONE,"1,64,1",AIR),Map.of("0,64,0",STONE),
                Map.of(A,Map.of("1,64,1",GLASS),B,Map.of()));
        var before=data.projectionSlices(A,observed);var after=data.projectionSlices(B,observed);
        assertEquals(expected(List.of(after),List.of(before)),new HashSet<>(projection(List.of(after)).difference(projection(List.of(before)))));
        var cfg=data.config();var next=data.configure(new BuildingScene.Config(cfg.id(),cfg.name(),cfg.dimension(),cfg.box(),cfg.priority(),
                List.of(new BuildingScene.Phase(A,"A",0,"all",List.of(),shifted,true),cfg.phases().get(1)),cfg.flow(),cfg.empty()));
        var moved=next.projectionSlices(A,observed);var queue=projection(List.of(moved)).difference(projection(List.of(before)));
        assertCovers(queue,expected(List.of(moved),List.of(before)));
        assertTrue(queue.contains(new BlockPos(-2,64,-2)),"leaving owned air requires restoring the original view");
        assertTrue(queue.contains(new BlockPos(6,64,6)),"entering owned air requires applying the new view");
    }
}
