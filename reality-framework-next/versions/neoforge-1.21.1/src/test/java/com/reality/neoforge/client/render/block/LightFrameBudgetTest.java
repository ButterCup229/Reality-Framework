package com.reality.neoforge.client.render.block;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LightFrameBudgetTest {
    @Test void untimedBuildingWorkCanFinishAfterBothAllowancesExpire() {
        var clock=new AtomicLong();
        var budget=new LightFrameBudget(clock::get,300,200);
        var world=new Object();
        var layer=new Object();
        try(var work=budget.open(world,layer)){clock.set(500);}
        try(var building=budget.openUncapped(world,layer)){
            clock.set(1000);
            for(int step=0;step<128;step++)assertTrue(building.step());
        }
        assertFalse(budget.open(world,layer).available());
        budget.beginFrame(world);
        assertTrue(budget.open(world,layer).available());
    }
    @Test void liveModeDrainsBothLayersInOneFrameEvenAfterLongWork() {
        var clock = new AtomicLong();
        var budget = LightFrameBudget.untimed(clock::get);
        var world = new Object();
        for (int i=0;i<5;i++) {
            try (var ticket = budget.open(world, new Object())) {
                clock.addAndGet(125_000_000L);
                for (int node=0;node<128;node++) assertTrue(ticket.step());
            }
        }
    }
    @Test void tickAndRenderShareFrameAndLayerAllowances() {
        var clock=new AtomicLong();var budget=new LightFrameBudget(clock::get,300,200);
        var world=new Object();var block=new Object();var sky=new Object();budget.beginFrame(world);
        try(var t=budget.open(world,block)){assertTrue(t.step());clock.set(200);}
        try(var t=budget.open(world,block)){assertFalse(t.available());}
        try(var t=budget.open(world,sky)){assertTrue(t.step());clock.set(300);}
        try(var t=budget.open(world,sky)){assertFalse(t.available());}
        budget.beginFrame(world);
        try(var t=budget.open(world,block)){assertTrue(t.step());}
    }
    @Test void deadlineStopsBeforeACompleteEntryAndDoesNotResetOnAnotherCall() {
        var clock=new AtomicLong();var budget=new LightFrameBudget(clock::get,300,200);var world=new Object();var layer=new Object();
        try(var t=budget.open(world,layer)){
            for(int i=0;i<32;i++)assertTrue(t.step());
            clock.set(201);assertFalse(t.step());
            // Once yielded, another native phase must not consume 31 extra entries.
            for(int i=0;i<64;i++)assertFalse(t.step());
        }
        try(var t=budget.open(world,layer)){assertFalse(t.available());}
    }
    @Test void worldChangeDiscardsOldAccountingAndCloseIsIdempotent() {
        var clock=new AtomicLong();var budget=new LightFrameBudget(clock::get,300,200);var layer=new Object();
        var old=budget.open(new Object(),layer);clock.set(500);var world=new Object();budget.beginFrame(world);old.close();old.close();
        try(var t=budget.open(world,layer)){assertTrue(t.step());}
    }
    @Test void soleBusyBuildingLayerMayUseOnlyTheUnspentFrameBudget() {
        var clock = new AtomicLong();
        var budget = new LightFrameBudget(clock::get, 300, 200);
        var sky = new Object();
        var block = new Object();
        var world = new Object();
        budget.beginFrame(world);
        try (var work = budget.open(world, sky)) { clock.addAndGet(200); }
        assertFalse(budget.open(world, sky).available());
        try (var work = budget.open(world, sky, true)) {
            assertTrue(work.available());
            clock.addAndGet(50);
            assertFalse(work.step());
        }
        assertFalse(budget.open(world, sky, true).available());
        try (var work = budget.open(world, block)) {
            assertTrue(work.available());
            clock.addAndGet(50);
        }
        assertFalse(budget.open(world, block, true).available());
        budget.beginFrame(world);
        assertTrue(budget.open(world, block).available());
    }
}
