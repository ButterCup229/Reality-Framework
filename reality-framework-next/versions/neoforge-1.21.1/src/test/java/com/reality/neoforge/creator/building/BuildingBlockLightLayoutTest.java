package com.reality.neoforge.creator.building;

import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.neoforge.creator.building.BuildingBlockLightLayout.*;

class BuildingBlockLightLayoutTest {
    private static boolean inCube(SectionPos s) {
        return s.x()>=0&&s.x()<8&&s.y()>=0&&s.y()<8&&s.z()>=0&&s.z()<8;
    }
    @Test void shellIsInsideTheCardAndCentralOverlayExpandsInThreeDimensions() {
        var overlay=SectionPos.of(3,4,4);
        int shell=0,seam=0,baked=0;
        for(int x=0;x<8;x++)for(int y=0;y<8;y++)for(int z=0;z<8;z++){
            var at=SectionPos.of(x,y,z);
            if(!interior(at,BuildingBlockLightLayoutTest::inCube))shell++;
            else if(touchesOverlay(at,overlay::equals))seam++;
            else baked++;
        }
        assertEquals(296,shell);assertEquals(27,seam);assertEquals(189,baked);
    }
    @Test void partialOwnershipBreaksDiagonalAndVerticalNeighborsEvenWhenAll4096SlotsHaveValues() {
        var partial=SectionPos.of(3,3,3);
        for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++){
            var at=SectionPos.of(3+dx,3+dy,3+dz);
            assertFalse(interior(at,s->inCube(s)&&!s.equals(partial)));
            assertTrue(touchesOverlay(at,partial::equals));
        }
        assertTrue(interior(SectionPos.of(5,5,5),s->inCube(s)&&!s.equals(partial)));
        assertFalse(touchesOverlay(SectionPos.of(3,5,3),partial::equals));
    }
    @Test void outerShellAndOverlaySeamAreAUnionEvenInANegativeColumn() {
        var partial=SectionPos.of(-8,2,-8);
        int eligible=0,dirty=0;
        for(int x=-8;x<0;x++)for(int y=0;y<8;y++)for(int z=-8;z<0;z++){
            var at=SectionPos.of(x,y,z);
            if(interior(at,s->inCube(SectionPos.of(s.x()+8,s.y(),s.z()+8)))&&!touchesOverlay(at,partial::equals))eligible++;
            else dirty++;
        }
        assertEquals(213,eligible);assertEquals(299,dirty);
    }
    @Test void independentTilesTouchEveryFaceCornerAndEdgeWithoutClaimingAnExtraNativeSection() {
        var shell=new BlockLightShell(-61,5,-37,48,109,85);
        int[] xs=tileStarts(-61,48),ys=tileStarts(5,109),zs=tileStarts(-37,85);
        long expectedCore=(110-32L)*(105-32)*(123-32),count=0;
        for(int x=-4;x<=3;x++)for(int y=0;y<=6;y++)for(int z=-3;z<=5;z++){
            var at=SectionPos.of(x,y,z);var live=shell.realtime(at);var core=shell.core(at);count+=core.count();
            for(int i=0;i<4096;i++){
                int wx=at.minBlockX()+(i&15),wy=at.minBlockY()+(i>>>8),wz=at.minBlockZ()+((i>>>4)&15);
                boolean tiled=onFace(xs,wx)&&inVolume(ys,wy)&&inVolume(zs,wz)
                        ||inVolume(xs,wx)&&onFace(ys,wy)&&inVolume(zs,wz)
                        ||inVolume(xs,wx)&&inVolume(ys,wy)&&onFace(zs,wz);
                if(tiled!=live.includes(i)||live.includes(i)&&core.includes(i))fail("Incorrect BLOCK ownership "+at+" slot "+i);
            }
        }
        assertEquals(expectedCore,count);
        var crossing=SectionPos.of(-2,1,0); // Y=20 and Y=21 in the same native section.
        assertTrue(shell.realtime(crossing).includes(4<<8));assertFalse(shell.core(crossing).includes(4<<8));
        assertTrue(shell.core(crossing).includes(5<<8));
    }
    private static int[] tileStarts(int min,int max){
        var starts=new java.util.ArrayList<Integer>();
        for(int p=min;p<max-15;p+=16)starts.add(p);
        starts.add(max-15);
        return starts.stream().mapToInt(Integer::intValue).toArray();
    }
    private static boolean inVolume(int[] starts,int v){return v>=starts[0]&&v<starts[starts.length-1]+16;}
    private static boolean onFace(int[] starts,int v){
        return inVolume(starts,v)&&(v<starts[0]+16||v>=starts[starts.length-1]);
    }
    @Test void higherCardBandProtectsItsActualFringeEvenWhenTwoLightValuesShareOneByte()throws Exception {
        var lower=new BlockLightShell(-100,-100,-100,100,100,100);
        var higher=new BlockLightShell(-2,0,0,0,15,15);
        var at=SectionPos.of(1,0,0);
        var mask=lower.core(at).minus(higher.withOuterRing(at));
        // The high card ends at world X=0. X=16 is live, X=17 in the same byte is prepared.
        assertEquals(15*16*16,mask.count());assertFalse(mask.includes(0));assertTrue(mask.includes(1));
        var runtime=new net.minecraft.world.level.chunk.DataLayer(2);
        var saved=new net.minecraft.world.level.chunk.DataLayer(13);
        var applied=mask.apply(runtime,saved);
        assertEquals(2,applied.get(0,0,0));assertEquals(13,applied.get(1,0,0));
        assertEquals(2,runtime.get(1,0,0));assertEquals(13,saved.get(0,0,0));
        var b=new java.io.ByteArrayOutputStream();
        try(var out=new java.io.DataOutputStream(b)){lower.write(out);mask.write(out);}
        try(var in=new java.io.DataInputStream(new java.io.ByteArrayInputStream(b.toByteArray()))){
            assertEquals(lower,BlockLightShell.read(in));var restored=BlockLightMask.read(in);
            assertEquals(mask.count(),restored.count());assertSame(BlockLightMask.NONE,mask.minus(restored));assertEquals(-1,in.read());
        }
        assertEquals(0,new BlockLightShell(5,0,0,20,127,127).core(SectionPos.of(0,2,2)).count());
    }

    @Test void compactInterfaceRowsMatchSixIndependentNeighborTests() {
        var at=SectionPos.of(-2,3,1);
        var mask=BlockLightMask.box(at,-32,50,16,-18,63,28)
                .minus(BlockLightMask.box(at,-25,55,20,-22,59,24))
                .union(BlockLightMask.box(at,-18,60,26,-17,63,31));
        var points=new java.util.EnumMap<net.minecraft.core.Direction,java.util.BitSet>(net.minecraft.core.Direction.class);
        for(var d:net.minecraft.core.Direction.values())points.put(d,new java.util.BitSet(4096));
        mask.interfaces((i,d)->{assertFalse(points.get(d).get(i));points.get(d).set(i);});
        for(int i=0;i<4096;i++)for(var d:net.minecraft.core.Direction.values()){
            int x=(i&15)+d.getStepX(),y=(i>>>8)+d.getStepY(),z=((i>>>4)&15)+d.getStepZ();
            boolean outside=x<0||x>15||y<0||y>15||z<0||z>15;
            assertEquals(mask.includes(i)&&(outside||!mask.includes((y<<8)|(z<<4)|x)),points.get(d).get(i));
        }
    }

    @Test void realtimeMarkerOfAnotherCardWinsOverAHigherStructuralPriorityInterior(){
        var lower=new BlockLightShell(5,5,5,150,150,150);
        var higher=new BlockLightShell(-60,-60,-60,100,100,100);
        var at=SectionPos.of(1,3,3);var highCore=higher.core(at);
        assertSame(BlockLightMask.ALL,highCore);
        var offered=lower.allowPrepared(at,highCore);
        assertFalse(offered.includes(4)); // X=20, final live cell of lower face.
        assertTrue(offered.includes(5));  // X=21, first reusable cell.
    }
}
