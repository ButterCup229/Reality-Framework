package com.reality.neoforge.client.peek;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PeekSectionPresenceTest {
    @Test void sectionBoundariesIncludeNegativeAndVerticalCoordinates(){
        var index=new PeekSectionPresence(List.of(new BlockPos(-1,-1,-1),new BlockPos(16,64,32),new BlockPos(31,79,47)));
        assertEquals(2,index.size());assertTrue(index.contains(new BlockPos(-16,-16,-16)));
        assertTrue(index.contains(new BlockPos(16,64,32)));assertTrue(index.contains(new BlockPos(31,79,47)));
        assertFalse(index.contains(new BlockPos(0,0,0)));assertFalse(index.contains(new BlockPos(16,80,32)));
    }
    @Test void snapshotDoesNotRetainMutableCoordinatesOrOldSourceMembership(){
        var pos=new BlockPos.MutableBlockPos(1,64,1);var source=new ArrayList<BlockPos>();source.add(pos);
        var before=new PeekSectionPresence(source);pos.set(64,64,64);source.clear();
        assertTrue(before.contains(new BlockPos(0,64,0)));assertFalse(before.contains(pos));
        assertEquals(0,new PeekSectionPresence(source).size());
    }
    @Test void indexedLookupAgreesWithPreviousCenterInSectionPredicate(){
        var random=new Random(7);var points=new ArrayList<BlockPos>();
        for(int i=0;i<1000;i++)points.add(new BlockPos(random.nextInt(257)-128,random.nextInt(193)-64,random.nextInt(257)-128));
        var index=new PeekSectionPresence(points);
        for(int x=-9;x<=8;x++)for(int y=-5;y<=8;y++)for(int z=-9;z<=8;z++){
            var origin=new BlockPos(x*16,y*16,z*16);
            boolean expected=points.stream().anyMatch(p->p.getX()>=origin.getX()&&p.getX()<origin.getX()+16
                    &&p.getY()>=origin.getY()&&p.getY()<origin.getY()+16&&p.getZ()>=origin.getZ()&&p.getZ()<origin.getZ()+16);
            assertEquals(expected,index.contains(origin));
        }
    }
}
