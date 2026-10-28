package com.reality.common.creator.building.cache;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoundedControlDrainTest {
    @Test void twoPerTickHalvesWarmAcknowledgementBacklogWithoutBursting() {
        var queue=new ArrayDeque<Integer>();for(int i=0;i<1000;i++)queue.add(i);
        var sent=new ArrayList<Integer>();int ticks=0;
        while(!queue.isEmpty()){var result=BoundedControlDrain.drain(queue,2,65536,250000,n->100,sent::add,()->0);assertTrue(result.messages()<=2);ticks++;}
        assertEquals(500,ticks);assertEquals(1000,new HashSet<>(sent).size());assertEquals(999,sent.getLast());
    }
    @Test void byteAndTimeBoundsLeaveTailInOrder() {
        var queue=new ArrayDeque<>(List.of(1,2,3));var sent=new ArrayList<Integer>();
        assertEquals(1,BoundedControlDrain.drain(queue,4,150,100,n->100,sent::add,()->0).messages());
        assertEquals(List.of(2,3),List.copyOf(queue));
        var time=new AtomicLong();assertEquals(1,BoundedControlDrain.drain(queue,4,500,100,n->100,sent::add,()->time.getAndAdd(100)).messages());
        assertEquals(List.of(3),List.copyOf(queue));
    }
    @Test void failureAndOversizeDoNotLoseMessages() {
        var queue=new ArrayDeque<>(List.of(1));
        assertThrows(IllegalStateException.class,()->BoundedControlDrain.drain(queue,2,500,100,n->100,n->{throw new IllegalStateException();},()->0));
        assertEquals(List.of(1),List.copyOf(queue));
        assertEquals(0,BoundedControlDrain.drain(queue,2,50,100,n->100,n->fail(),()->0).messages());
    }
}
