package com.reality.neoforge.client.buildingcache;

import org.junit.jupiter.api.Test;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCacheDecodeLaneTest {
    private static java.lang.reflect.Field field(String name)throws Exception{var f=ClientBuildingCache.class.getDeclaredField(name);f.setAccessible(true);return f;}
    private static ThreadPoolExecutor worker(){return new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.AbortPolicy());}
    @Test void slowFullDiskQueueCannotBlockReceivedDataLaneAndBothStayBounded()throws Exception{
        var diskField=field("io");var decodeField=field("decoder");var oldDisk=diskField.get(null);var oldDecode=decodeField.get(null);
        var disk=worker();var decoder=worker();diskField.set(null,disk);decodeField.set(null,decoder);
        var diskStarted=new CountDownLatch(1);var release=new CountDownLatch(1);var decoded=new CountDownLatch(1);
        Runnable blocked=()->{diskStarted.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}};
        var submit=ClientBuildingCache.class.getDeclaredMethod("submit",Runnable.class);submit.setAccessible(true);
        var decode=ClientBuildingCache.class.getDeclaredMethod("decode",Runnable.class);decode.setAccessible(true);
        try{
            assertEquals(true,submit.invoke(null,blocked));assertTrue(diskStarted.await(3,TimeUnit.SECONDS));
            for(int i=0;i<32;i++)assertEquals(true,submit.invoke(null,(Runnable)()->{}));
            assertEquals(false,submit.invoke(null,(Runnable)()->fail("overflow must be rejected")));
            assertEquals(true,decode.invoke(null,(Runnable)decoded::countDown));assertTrue(decoded.await(3,TimeUnit.SECONDS),"decode completes while disk remains blocked");
            var decodeStarted=new CountDownLatch(1);
            assertEquals(true,decode.invoke(null,(Runnable)()->{decodeStarted.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}}));
            assertTrue(decodeStarted.await(3,TimeUnit.SECONDS));
            for(int i=0;i<32;i++)assertEquals(true,decode.invoke(null,(Runnable)()->{}));
            assertEquals(false,decode.invoke(null,(Runnable)()->fail("decode overflow must be retried by caller")));
        }finally{release.countDown();disk.shutdownNow();decoder.shutdownNow();assertTrue(disk.awaitTermination(3,TimeUnit.SECONDS));assertTrue(decoder.awaitTermination(3,TimeUnit.SECONDS));diskField.set(null,oldDisk);decodeField.set(null,oldDecode);}
    }
}
