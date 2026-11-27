package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.stream.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSliceReadAheadTest {
    private static List<String> references(){return IntStream.range(0,80).mapToObj(Integer::toString).toList();}
    @Test void smallReadsStayOnTheExistingStreamingPath()throws Exception{
        try(var reader=new BuildingSliceReadAhead(List.of("0"),Set.of(),key->{fail("No worker for small reads");return "unexpected";})){
            assertNull(reader.take("0"));
        }
    }
    @Test void parallelCompletionCannotChangeReadOrderAndPreviouslyValidatedRefsAreSkipped()throws Exception{
        var validated=new HashSet<String>();validated.add("1");var calls=Collections.synchronizedSet(new HashSet<String>());
        var active=new AtomicInteger();var peak=new AtomicInteger();
        var firstStarted=new CountDownLatch(1);var secondStarted=new CountDownLatch(1);
        try(var reader=new BuildingSliceReadAhead(references(),validated,key->{
            int count=active.incrementAndGet();peak.accumulateAndGet(count,Math::max);calls.add(key);
            try{
                // The second worker may run first. Both rendezvous before either
                // returns, so the assertion tests overlap rather than scheduling luck.
                if(key.equals("0")){
                    firstStarted.countDown();
                    if(!secondStarted.await(5,TimeUnit.SECONDS))throw new IOException("No parallel reader");
                }else{
                    if(!firstStarted.await(5,TimeUnit.SECONDS))throw new IOException("First reader did not start");
                    secondStarted.countDown();
                }
                return key+" loaded";
            }catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
            finally{active.decrementAndGet();}
        })){
            for(String ref:references())if(!validated.contains(ref)){assertEquals(ref+" loaded",reader.take(ref));validated.add(ref);}
        }
        assertFalse(calls.contains("1"));assertEquals(79,calls.size());assertEquals(2,peak.get());assertEquals(0,active.get());
    }
    @Test void firstFailureIsPreservedEvenIfLaterFailureFinishesFirstAndCloseJoinsWorkers()throws Exception{
        var earlier=new IOException("earlier reference");var later=new IOException("later reference");
        var laterFailed=new CountDownLatch(1);var active=new AtomicInteger();
        try(var reader=new BuildingSliceReadAhead(references(),Set.of(),key->{
            active.incrementAndGet();
            try{
                if(key.equals("0")){if(!laterFailed.await(5,TimeUnit.SECONDS))throw new IOException("Later task did not start");throw earlier;}
                laterFailed.countDown();throw later;
            }catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
            finally{active.decrementAndGet();}
        })){
            assertSame(earlier,assertThrows(IOException.class,()->reader.take("0")));
        }
        assertEquals(0,active.get());
    }
}
