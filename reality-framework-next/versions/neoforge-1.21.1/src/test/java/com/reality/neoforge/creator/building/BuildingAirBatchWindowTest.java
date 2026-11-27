package com.reality.neoforge.creator.building;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BuildingAirBatchWindowTest {
    @Test void expandedLaneDoesNotStealOrdinaryCreditsOrExpandLegacyReceivers(){
        assertTrue(BuildingCacheServer.batchWindowAllows(1087,959,959,true,true));
        assertFalse(BuildingCacheServer.batchWindowAllows(1088,960,960,true,true));
        assertTrue(BuildingCacheServer.batchWindowAllows(1087,960,960,false,false));
        assertFalse(BuildingCacheServer.batchWindowAllows(1088,960,960,false,false));
        assertTrue(BuildingCacheServer.batchWindowAllows(191,191,0,false,true));
        assertFalse(BuildingCacheServer.batchWindowAllows(192,192,0,false,true));
        assertFalse(BuildingCacheServer.batchWindowAllows(2,1,2,true,true));
    }
}
