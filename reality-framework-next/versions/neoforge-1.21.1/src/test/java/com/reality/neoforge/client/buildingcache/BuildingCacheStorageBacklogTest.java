package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingDiskCache;
import com.reality.neoforge.network.creator.BuildingCachePayload;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCacheStorageBacklogTest {
    @TempDir Path root;
    private static java.lang.reflect.Field field(String name)throws Exception{var f=ClientBuildingCache.class.getDeclaredField(name);f.setAccessible(true);return f;}
    private static BuildingCachePayload offer(int i){return new BuildingCachePayload(BuildingCachePayload.USE,UUID.randomUUID(),"a".repeat(64),i,ResourceLocation.parse("minecraft:overworld"),0,String.format("%064x",i),"01234567-0123-0123-0123-012345678901",new byte[0]);}
    @Test @SuppressWarnings("unchecked") void diskBurstRetainsCompressedWorkButHasBothByteAndEntryBounds()throws Exception{
        var pending=(Map<Object,Object>)field("pendingStores").get(null);var tags=(Map<Object,Object>)field("tagged").get(null);assertTrue(pending.isEmpty());assertTrue(tags.isEmpty());
        long oldBytes=field("pendingStoreBytes").getLong(null),oldBusy=field("persistBusy").getLong(null);
        var disk=new BuildingDiskCache(root,"a".repeat(64),"b".repeat(64));
        var persist=ClientBuildingCache.class.getDeclaredMethod("persist",BuildingCachePayload.class,byte[].class,BuildingDiskCache.class,long.class);persist.setAccessible(true);
        try{
            var body=new byte[1048576];
            for(int i=0;i<16;i++)assertEquals(true,persist.invoke(null,offer(i),body,disk,0L));
            assertEquals(true,persist.invoke(null,offer(0),body,disk,0L),"same owner/content does not consume another slot");
            assertEquals(16,pending.size());assertEquals(16L*1048576,field("pendingStoreBytes").getLong(null));
            assertEquals(false,persist.invoke(null,offer(16),body,disk,0L),"byte bound applies before scheduling any disk work");
            pending.clear();tags.clear();field("pendingStoreBytes").setLong(null,0);
            for(int i=0;i<8192;i++)assertEquals(true,persist.invoke(null,offer(i),null,disk,0L));
            assertEquals(false,persist.invoke(null,offer(8192),null,disk,0L),"zero-body owner writes still have an entry bound");
            assertEquals(8192,pending.size());
        }finally{pending.clear();tags.clear();field("pendingStoreBytes").setLong(null,oldBytes);field("persistBusy").setLong(null,oldBusy);}
    }
}
