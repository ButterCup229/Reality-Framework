package com.reality.core.creator.trigger;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasCompositeRegionTest {
    @Test void shipCorridorIncludesFarCellsAndSharedSeams() {
        var corridor=new CanvasRegion("actor","boxes","fixed","ad_astra:earth_orbit",
                18,100,31,119,106,29,0,0,0,0,
                List.of(new CanvasRegion.Box(91,108,47,59,114,45),
                        new CanvasRegion.Box(119,108,29,31,114,31),
                        new CanvasRegion.Box(59,108,44,61,114,32),
                        new CanvasRegion.Box(94,108,32,92,144,54)),"any");
        for(double[] point:List.of(new double[]{94.5,109,32.5},new double[]{93.5,109,31.5},
                new double[]{61.5,109,44.5},new double[]{91.5,109,46.5})) {
            assertTrue(corridor.contains(new CanvasRegionTest.Context(new CanvasRegion.Position(point[0],point[1],point[2],"ad_astra:earth_orbit"))),Arrays.toString(point));
        }
        assertFalse(corridor.contains(new CanvasRegionTest.Context(new CanvasRegion.Position(80.5,109,40.5,"ad_astra:earth_orbit"))));
        assertFalse(corridor.contains(new CanvasRegionTest.Context(new CanvasRegion.Position(95,109,32.5,"ad_astra:earth_orbit"))));
    }
    @Test void wholeCellsHandleNegativeAndSingleCellSelectionsWhileDecimalsRemainExact() {
        var negative=new CanvasRegion.Box(-3,4,7,-5,4,7);
        assertTrue(negative.contains(new CanvasRegion.Position(-2.01,4.9,7.9,"test:world")));
        assertFalse(negative.contains(new CanvasRegion.Position(-5.01,4.9,7.9,"test:world")));
        var precise=new CanvasRegion.Box(.25,.25,.25,.75,.75,.75);
        assertTrue(precise.contains(new CanvasRegion.Position(.75,.75,.75,"test:world")));
        assertFalse(precise.contains(new CanvasRegion.Position(.76,.5,.5,"test:world")));
    }
    static CanvasRegion region(String mode){return new CanvasRegion("actor","boxes","fixed","minecraft:overworld",4,4,2,0,0,0,0,0,0,0,List.of(new CanvasRegion.Box(2,0,0,4,4,6)),mode);}
    static CanvasRegionTest.Context at(double x,double z){return new CanvasRegionTest.Context(new CanvasRegion.Position(x,1,z,"minecraft:overworld"));}
    @Test void unionIsLShapedWithoutBoundingBoxLeak(){var r=region("any");assertTrue(r.contains(at(1,1)));assertTrue(r.contains(at(3,5)));assertTrue(r.contains(at(4,6)));assertFalse(r.contains(at(1,5)));assertNull(r.contains(new CanvasRegionTest.Context(null)));assertFalse(r.contains(new CanvasRegionTest.Context(new CanvasRegion.Position(1,1,1,"minecraft:the_nether"))));}
    @Test void intersectionAndSubtractionIncludeExplicitBoundaries(){var overlap=region("all");assertTrue(overlap.contains(at(2,2)));assertFalse(overlap.contains(at(1,1)));assertFalse(overlap.contains(at(3,5)));var hole=region("subtract");assertTrue(hole.contains(at(1,1)));assertFalse(hole.contains(at(2,2)));assertFalse(hole.contains(at(3,5)));}
    @Test void movingInsideUnionDoesNotManufactureExtraCrossings(){var r=region("any");UUID owner=UUID.randomUUID(),carrier=UUID.randomUUID();CanvasRangeTransition.State previous=null;double[][] positions={{-1,1},{1,1},{3,1},{3,5},{1,5}};int enters=0,leaves=0;for(int i=0;i<positions.length;i++){var step=CanvasRangeTransition.sample(owner,carrier,r.contains(at(positions[i][0],positions[i][1])),i,previous);enters+=step.enter()?1:0;leaves+=step.leave()?1:0;previous=step.next();}assertEquals(1,enters);assertEquals(1,leaves);}
    @Test void additionalBoxesAreImmutableAndCannotBeSilentlyIgnored(){var boxes=new ArrayList<>(List.of(new CanvasRegion.Box(0,0,0,1,1,1)));var r=new CanvasRegion("actor","boxes","fixed","*",0,0,0,1,1,1,0,0,0,0,boxes,"any");boxes.clear();assertEquals(1,r.boxes().size());assertThrows(UnsupportedOperationException.class,()->r.boxes().clear());assertThrows(IllegalArgumentException.class,()->new CanvasRegion("actor","box","fixed","*",0,0,0,1,1,1,0,0,0,0,r.boxes(),"any"));assertThrows(IllegalArgumentException.class,()->new CanvasRegion.Box(Double.NaN,0,0,1,1,1));}
    @Test void legacyProgramSignatureTextIsUnchanged(){var r=new CanvasRegion("actor","box","fixed","*",0,1,2,3,4,5,0,0,0,0);assertEquals("CanvasRegion[subject=actor, shape=box, origin=fixed, dimension=*, minX=0.0, minY=1.0, minZ=2.0, maxX=3.0, maxY=4.0, maxZ=5.0, centerX=0.0, centerY=0.0, centerZ=0.0, radius=0.0]",r.toString());}
}
