package com.reality.neoforge.client.buildingcache;

import com.reality.neoforge.network.creator.*;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCacheProgressTest {
    private static java.lang.reflect.Field field(String name)throws Exception{var f=ClientBuildingCache.class.getDeclaredField(name);f.setAccessible(true);return f;}
    @Test @SuppressWarnings("unchecked") void cumulativeProgressReplacesPriorReadyButStillWaitsForPartialUsesAndRepairs()throws Exception{
        var session=field("session");var oldSession=session.get(null);
        var uses=(Map<Object,Object>)field("uses").get(null);var requests=(ArrayDeque<BuildingCacheRequest>)field("requests").get(null);var reliable=(Map<BuildingCacheRequest,Object>)field("reliable").get(null);
        assertTrue(uses.isEmpty());assertTrue(requests.isEmpty());assertTrue(reliable.isEmpty());
        long ticks=field("ticks").getLong(null),seen=field("seenUseSequence").getLong(null),reported=field("reportedUseSequence").getLong(null);
        var connection=UUID.randomUUID();session.set(null,connection);field("ticks").setLong(null,2);field("seenUseSequence").setLong(null,20);field("reportedUseSequence").setLong(null,0);
        var progress=ClientBuildingCache.class.getDeclaredMethod("queueProgress");progress.setAccessible(true);
        var type=Arrays.stream(ClientBuildingCache.class.getDeclaredClasses()).filter(c->c.getSimpleName().equals("Use")).findFirst().orElseThrow();
        var ctor=type.getDeclaredConstructor(BuildingCachePayload.class,String.class);ctor.setAccessible(true);
        var payload=new BuildingCachePayload(BuildingCachePayload.USE,connection,"a".repeat(64),11,ResourceLocation.parse("minecraft:overworld"),0,"b".repeat(64),"",new byte[0]);
        try{
            uses.put("partial",ctor.newInstance(payload,null));progress.invoke(null);
            assertEquals(10,requests.getFirst().sequence(),"an unfinished lower sequence gates the watermark");
            uses.clear();progress.invoke(null);
            assertEquals(1,requests.size(),"superseded cumulative messages are coalesced");
            assertEquals(20,requests.getFirst().sequence(),"do not wait for the old READY round trip");
            assertEquals(Set.of(requests.getFirst()),reliable.keySet(),"only latest READY is retried");
            var scope=(String)field("scope").get(null);
            ClientBuildingCache.receive(new BuildingCachePayload(BuildingCachePayload.ACK,connection,scope,10,
                    ResourceLocation.parse("minecraft:overworld"),BuildingCacheRequest.READY,BuildingCacheRequest.BULK_WINDOW,"",new byte[0]));
            assertEquals(20,reliable.keySet().iterator().next().sequence(),"late ACK must not delete newer READY");
            var queue=ClientBuildingCache.class.getDeclaredMethod("queue",int.class,long.class,String.class,String.class);queue.setAccessible(true);
            field("seenUseSequence").setLong(null,30);
            assertEquals(true,queue.invoke(null,BuildingCacheRequest.FALLBACK,25L,"b".repeat(64),""));
            progress.invoke(null);assertEquals(24,requests.getFirst().sequence(),"an unacknowledged repair cannot be passed");
            ClientBuildingCache.receive(new BuildingCachePayload(BuildingCachePayload.ACK,connection,scope,25,
                    ResourceLocation.parse("minecraft:overworld"),BuildingCacheRequest.FALLBACK,"b".repeat(64),"",new byte[0]));
            field("ticks").setLong(null,3);progress.invoke(null);
            assertEquals(30,field("reportedUseSequence").getLong(null),"completed work releases credits on odd ticks too");
            var queued=requests.size();progress.invoke(null);
            assertEquals(queued,requests.size(),"unchanged progress sends no extra message within the tick");
            field("ticks").setLong(null,4);progress.invoke(null);
            assertEquals(30,requests.getFirst().sequence(),"confirmed repair permits the latest watermark");
            assertEquals(1,reliable.size());
            var latest=requests.getFirst();
            while(requests.size()<4096)requests.addLast(new BuildingCacheRequest(BuildingCacheRequest.NEED,connection,requests.size(),"c".repeat(64),""));
            field("seenUseSequence").setLong(null,40);progress.invoke(null);
            assertEquals(30,field("reportedUseSequence").getLong(null),"full queue does not claim progress was queued");
            assertTrue(reliable.containsKey(latest),"full queue preserves the old reliable watermark");
            requests.clear();progress.invoke(null);
            assertEquals(40,requests.getFirst().sequence(),"progress resumes after queue pressure clears");
            assertEquals(Set.of(requests.getFirst()),reliable.keySet());
        }finally{uses.clear();requests.clear();reliable.clear();session.set(null,oldSession);field("ticks").setLong(null,ticks);field("seenUseSequence").setLong(null,seen);field("reportedUseSequence").setLong(null,reported);}
    }
}
