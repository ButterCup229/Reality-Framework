package com.reality.neoforge.client.buildingcache;

import com.reality.neoforge.network.creator.BuildingCacheRequest;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCacheRepairQueueTest {
    private static java.lang.reflect.Field field(String name)throws Exception{var field=ClientBuildingCache.class.getDeclaredField(name);field.setAccessible(true);return field;}
    @Test void denseDownloadNoticesCannotStarveAuthoritativeRepairs()throws Exception{
        var session=field("session");var previous=session.get(null);
        @SuppressWarnings("unchecked") var requests=(ArrayDeque<BuildingCacheRequest>)field("requests").get(null);
        var reliable=(Map<?,?>)field("reliable").get(null);
        var queue=ClientBuildingCache.class.getDeclaredMethod("queue",int.class,long.class,String.class,String.class);queue.setAccessible(true);
        assertTrue(requests.isEmpty());assertTrue(reliable.isEmpty());session.set(null,UUID.randomUUID());
        try{
            for(int i=0;i<1024;i++)assertEquals(true,queue.invoke(null,BuildingCacheRequest.HAVE,0L,String.format("%064x",i),""));
            assertEquals(false,queue.invoke(null,BuildingCacheRequest.HAVE,0L,"f".repeat(64),""));
            assertEquals(true,queue.invoke(null,BuildingCacheRequest.FALLBACK,81L,"e".repeat(64),""));
            assertEquals(BuildingCacheRequest.FALLBACK,requests.peekFirst().action());
            assertEquals(81L,requests.peekFirst().sequence());assertEquals(1025,reliable.size());
        }finally{requests.clear();reliable.clear();session.set(null,previous);}
    }
}
