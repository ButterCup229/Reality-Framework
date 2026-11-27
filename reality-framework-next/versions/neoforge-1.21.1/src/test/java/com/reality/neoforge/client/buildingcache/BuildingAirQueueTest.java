package com.reality.neoforge.client.buildingcache;
import com.reality.neoforge.network.creator.*;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class BuildingAirQueueTest {
    @Test @SuppressWarnings("unchecked") void receiverKeepsIndependentFiniteLimitsAndRejectsWrongSession() throws Exception {
        var f=ClientBuildingCache.class.getDeclaredField("uses");f.setAccessible(true);var uses=(Map<Object,Object>)f.get(null);assertTrue(uses.isEmpty());
        var type=Arrays.stream(ClientBuildingCache.class.getDeclaredClasses()).filter(c->c.getSimpleName().equals("Use")).findFirst().orElseThrow();
        var ctor=type.getDeclaredConstructor(BuildingCachePayload.class,String.class);ctor.setAccessible(true);var light=type.getDeclaredField("lightweight");light.setAccessible(true);
        var dim=ResourceLocation.parse("minecraft:overworld");var id=UUID.randomUUID();
        var p=new BuildingCachePayload(BuildingCachePayload.USE,id,"a".repeat(64),1,dim,0,"b".repeat(64),"",new byte[0]);
        try{
            for(int i=0;i<BuildingAirBatchPayload.MAX_PENDING;i++){var use=ctor.newInstance(p,null);light.setBoolean(use,true);uses.put(i,use);}
            assertFalse(ClientBuildingCache.hasUseCapacity(true));assertTrue(ClientBuildingCache.hasUseCapacity(false));
            for(int i=0;i<BuildingCacheRequest.MAX_PENDING_USES;i++)uses.put(i+2000,ctor.newInstance(p,null));
            assertFalse(ClientBuildingCache.hasUseCapacity(false));assertFalse(ClientBuildingCache.hasUseCapacity(true));
            uses.remove(0);assertTrue(ClientBuildingCache.hasUseCapacity(true));assertFalse(ClientBuildingCache.hasUseCapacity(false));
            long batches=ClientBuildingCache.airDiagnostics().batches();
            ClientBuildingCache.receiveAirBatch(new BuildingAirBatchPayload(id,"a".repeat(64),dim,"b".repeat(64),"",List.of(new BuildingAirBatchPayload.Entry(1,0)),new byte[0]));
            assertEquals(batches,ClientBuildingCache.airDiagnostics().batches(),"no active matching session accepts this batch");
        }finally{uses.clear();}
    }
}
