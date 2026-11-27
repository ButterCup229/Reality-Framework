package com.reality.common.creator.building;

import com.reality.common.creator.building.BuildingScene.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCardCopyTest {
    private static final String BOARD = new UUID(0,1).toString(), PHASE = new UUID(0,2).toString(), TARGET = new UUID(0,3).toString();
    private static final Cell STONE = new Cell("minecraft:stone"), AIR = new Cell("minecraft:air"), GLASS = new Cell("minecraft:glass");

    @Test void copiedCellsMatchTheCoordinateReferenceAcrossEdgesHolesAndOverlappingLayers() {
        var entry = new Box(new Pos(-17,62,-16),new Pos(13,76,12));
        var from = new Box(new Pos(-15,64,-16),new Pos(21,81,9));
        var clipped = new Box(new Pos(-10,65,-12),new Pos(19,80,7));
        var original = new HashMap<String,Cell>(); var base = new HashMap<String,Cell>(); var changed = new HashMap<String,Cell>();
        for (int x=-17;x<=21;x++) for (int y=62;y<=81;y++) for(int z=-16;z<=12;z++) {
            var pos = new Pos(x,y,z);
            int selector = Math.floorMod(x*5 + y*3 - z, 11);
            if (selector==0 || x>=16 && selector!=3) continue;
            original.put(pos.key(),STONE);
            if (entry.contains(pos) && selector<5) base.put(pos.key(),GLASS);
            if (from.contains(pos) && selector==3) changed.put(pos.key(),AIR);
        }
        for (boolean emptyBase : List.of(false,true)) for (boolean emptyPhase : List.of(false,true)) {
            var config = new Config(BOARD,"source","minecraft:overworld",entry,0,List.of(
                    new Phase(PHASE,"phase",0,"all",List.of(),from,emptyPhase),
                    new Phase(TARGET,"copy",0,"all",List.of(),clipped,false)),null,emptyBase);
            var source = new Recording(config,original,base,Map.of(PHASE,changed)).markInitialized(PHASE);
            var destination = Recording.empty(config).edit(TARGET,new Pos(0,68,0),GLASS,GLASS);
            for(String card : List.of("base",PHASE)) {
                var values = new HashMap<String,Cell>(); var actual = new HashMap<String,Cell>();
                source.cardCells(card).forEach((key,value)->{
                    if(clipped.contains(Pos.parse(key))) { values.put(key,value); actual.put(key,original.get(key)); }
                });
                var expected = destination.capture(TARGET,actual,values);
                if(card.equals(PHASE)) expected=expected.markInitialized(TARGET);
                assertEquals(expected,destination.copyCard(TARGET,source,card));
            }
        }
    }

    @Test void completeSectionsCanBeSharedButLaterEditsRemainIndependent() {
        var bounds = new Box(new Pos(-16,64,16),new Pos(-1,79,31));
        var config = new Config(BOARD,"source","minecraft:overworld",bounds,0,List.of(new Phase(TARGET,"copy",0,"all",List.of())));
        var original=BuildingCellMap.uniformSection(-1,4,1,STONE);
        var base=BuildingCellMap.uniformSection(-1,4,1,GLASS);
        var source = new Recording(config,original,base,Map.of()).markInitialized("base");
        var copied = Recording.empty(config).copyCard(TARGET,source,"base");
        assertSame(base.storageSlices().get("-1,4,1"),BuildingCellMap.copyOf(copied.states().get(TARGET)).storageSlices().get("-1,4,1"));
        assertTrue(copied.initialized(TARGET));
        var edited=copied.edit(TARGET,bounds.min(),STONE,AIR);
        assertEquals(GLASS,source.base().get(bounds.min().key()));
        assertEquals(AIR,edited.states().get(TARGET).get(bounds.min().key()));
    }
}
