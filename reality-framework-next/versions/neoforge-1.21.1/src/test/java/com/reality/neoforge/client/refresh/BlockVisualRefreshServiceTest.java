package com.reality.neoforge.client.refresh;

import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlockVisualRefreshServiceTest {
    @Test void completedBuildingWorkDoesNotAcquireASecondCountQuota() {
        var service=BlockVisualRefreshService.getInstance();service.clear();
        var result=new java.util.ArrayList<SectionPos>();
        for(int i=0;i<300;i++)service.enqueueAdmittedBuilding(SectionPos.of(i,4,0));
        service.processTickScheduled(16,1_000_000,null,s->true,s->true,s->false,s->false,result::add,()->0L);
        assertEquals(300,result.size());assertEquals(0,service.getQueueSize());
        assertEquals(300,service.scheduleDiagnostics().maxTickProcessed());
        service.clear();
    }
    @Test void unlimitedOrdinaryWorkCrossesInspectionWindowsButKeepsOneTimeBudget() {
        var service=BlockVisualRefreshService.getInstance();service.clear();
        var result=new java.util.ArrayList<SectionPos>();
        for(int i=0;i<300;i++)service.enqueueSection(SectionPos.of(i,4,0));
        service.processTickScheduled(0,1_000_000,null,s->true,s->true,s->false,s->false,result::add,()->0L);
        assertEquals(300,result.size());service.clear();result.clear();
        for(int i=0;i<300;i++)service.enqueueAdmittedBuilding(SectionPos.of(i,4,0));
        var time=new java.util.concurrent.atomic.AtomicLong();
        service.processTickScheduled(0,10,null,s->true,s->true,s->false,s->false,s->{result.add(s);time.addAndGet(6);},time::get);
        assertEquals(2,result.size());assertEquals(298,service.getQueueSize());service.clear();
    }
    @Test void admittedFirstMeshWaiterKeepsItsFinalInvalidationWithoutBusyLoop() {
        var service=BlockVisualRefreshService.getInstance();service.clear();
        var result=new java.util.ArrayList<SectionPos>();var section=SectionPos.of(1,4,0);
        service.enqueueAdmittedBuilding(section);
        service.processTickScheduled(0,100,null,s->true,s->false,s->false,s->false,result::add,()->0L);
        assertEquals(java.util.List.of(section),result);assertEquals(1,service.getQueueSize());
        service.processTickScheduled(0,100,null,s->true,s->true,s->false,s->false,result::add,()->0L);
        assertEquals(java.util.List.of(section,section),result);assertEquals(0,service.getQueueSize());service.clear();
    }

    private final BlockVisualRefreshService service = BlockVisualRefreshService.getInstance();

    @BeforeEach
    void setUp() {
        service.clear();
    }

    @Test void readyEmptyNotificationsShareTimeButDoNotUseExtraNonAirSlots(){
        for(int i=0;i<25;i++)service.enqueueSection(SectionPos.of(i,4,0));
        var out=new java.util.ArrayList<SectionPos>();
        service.processScheduled(2,2,100,null,s->true,s->true,s->s.x()>=5,out::add,()->0L);
        assertEquals(22,out.size());
        assertEquals(2,out.stream().filter(s->s.x()<5).count());
        assertEquals(20,out.stream().filter(s->s.x()>=5).count());
        assertEquals(3,service.getQueueSize());
    }

    @Test void emptyLaneRetainsUnfinishedFirstBuildAndHonorsSharedTime(){
        var waiting=SectionPos.of(0,4,0);var ready=SectionPos.of(1,4,0);var later=SectionPos.of(2,4,0);
        service.enqueueSection(waiting);service.enqueueSection(ready);service.enqueueSection(later);
        var out=new java.util.ArrayList<SectionPos>();var time=new java.util.concurrent.atomic.AtomicLong();
        service.processScheduled(1,1,100,null,s->true,s->!s.equals(waiting),s->true,
                s->{out.add(s);time.addAndGet(60);},time::get);
        assertEquals(List.of(waiting,ready),out,"kick once, then one ready empty; shared deadline stops the rest");
        assertEquals(2,service.getQueueSize(),"unfinished first mesh and remaining ready target retained");
        out.clear();
        service.processScheduled(1,1,100,null,s->true,s->true,s->true,out::add,()->0L);
        assertTrue(out.contains(waiting),"a late first mesh still gets its final invalidation");
        assertTrue(out.contains(later));assertEquals(0,service.getQueueSize());
    }

    @Test void completedFirstMeshRegainsVisiblePriorityBeforeOffscreenBacklog(){
        var foreground=SectionPos.of(20,4,0);service.enqueueSection(foreground);
        service.processReady(1,s->true,s->false,s->{});
        var oldest=SectionPos.of(1,4,0);
        for(int i=1;i<10;i++)service.enqueueSection(SectionPos.of(i,4,0));
        // Rotate the initially waiting target behind unrelated work, just as a first-mesh retry does.
        service.processReady(1,s->true,s->false,s->{});
        var out=new java.util.ArrayList<SectionPos>();
        service.processScheduled(2,1,100,new SectionRefreshOrder.View(8,72,8,foreground::equals),
                s->true,s->true,out::add,()->0L);
        assertEquals(List.of(oldest,foreground),out);
    }

    @Test void movingCameraFindsNearbyTargetBeyondLargeBacklogWithoutDroppingFairness(){
        var oldest=SectionPos.of(100,4,0);
        for(int i=100;i<5100;i++)service.enqueueSection(SectionPos.of(i,4,0));
        var near=SectionPos.of(0,4,0);service.enqueueSection(near);
        var out=new java.util.ArrayList<SectionPos>();var checks=new java.util.concurrent.atomic.AtomicInteger();
        service.processScheduled(2,1,100,new SectionRefreshOrder.View(8,72,8,s->{checks.incrementAndGet();return false;}),
                s->true,s->true,out::add,()->0L);
        assertEquals(List.of(oldest,near),out);
        assertTrue(checks.get()<=SectionRefreshOrder.LOOK_AHEAD);
        assertEquals(4999,service.getQueueSize(),"unselected targets stay queued");
    }

    @Test void applyingSectionCoalescesAcrossTicksAndCompletionReleasesAoHalo() {
        var owner = new Object();
        var pos = new net.minecraft.core.BlockPos(15, 64, 16);
        service.beginBuildingBatch();
        try {
            service.beginSectionApplication(owner, () -> true, () -> true);
            for (int i = 0; i < 100; i++) assertTrue(service.captureBuildingBlock(pos));
            service.endSectionApplication(owner, false);
        } finally { service.endBuildingBatch(); }
        assertEquals(0, service.getQueueSize());
        assertEquals(8, service.applicationDiagnostics().sections());
        service.advanceSchedule();
        assertEquals(0, service.getQueueSize());
        service.beginBuildingBatch();
        try {
            service.beginSectionApplication(owner, () -> true, () -> false);
            service.endSectionApplication(owner, true);
        } finally { service.endBuildingBatch(); }
        assertEquals(8, service.getQueueSize());
        assertEquals(0, service.applicationDiagnostics().owners());
    }

    @Test void continuousIncompleteApplicationStillDispatchesAtMaximumWait() {
        var owner = new Object();
        for (int i = 0; i < 2; i++) {
            service.beginBuildingBatch();
            try {
                service.beginSectionApplication(owner, () -> true, () -> true);
                service.captureBuildingDirty(1, 4, 0);
                service.endSectionApplication(owner, false);
            } finally { service.endBuildingBatch(); }
            service.advanceSchedule();
        }
        assertEquals(List.of(SectionPos.of(1, 4, 0)), service.drainBudget(100));
        assertEquals(1, service.applicationDiagnostics().expired());
    }

    @Test void unrelatedRefreshDoesNotWaitBehindAnApplicationAndCancelledUseFlushes() {
        var owner = new Object();
        var pending = new java.util.concurrent.atomic.AtomicBoolean(true);
        service.beginBuildingBatch();
        try {
            service.beginSectionApplication(owner, () -> true, pending::get);
            service.captureBuildingDirty(1, 4, 0);
            service.endSectionApplication(owner, false);
        } finally { service.endBuildingBatch(); }
        service.enqueueSection(SectionPos.of(1, 4, 0));
        assertEquals(1, service.drainBudget(1).size(), "outside/lighting notifications are not blocked");
        pending.set(false);
        service.advanceSchedule();
        assertEquals(1, service.drainBudget(1).size(), "cancelled partial work still needs its final visual state");
    }

    @Test void worldChangeDiscardsPendingApplicationAndClearRemovesAllScopeState() {
        var current = new java.util.concurrent.atomic.AtomicBoolean(true);
        var owner = new Object();
        service.beginBuildingBatch();
        try {
            service.beginSectionApplication(owner, current::get, () -> true);
            service.captureBuildingDirty(1, 4, 0);
            service.endSectionApplication(owner, false);
        } finally { service.endBuildingBatch(); }
        current.set(false);
        service.advanceSchedule();
        assertEquals(0, service.getQueueSize());
        assertEquals(1, service.applicationDiagnostics().discarded());
        service.clear();
        assertEquals(new BlockVisualRefreshService.ApplicationDiagnostics(0,0,0,0,0,0), service.applicationDiagnostics());
    }

    @Test void invalidScopeCannotPoisonBatchAndFailedApplicationReleasesDirtyWork() {
        var owner = new Object();
        assertThrows(IllegalStateException.class, () -> service.beginSectionApplication(owner, () -> true, () -> true));
        service.beginBuildingBatch();
        try {
            assertThrows(NullPointerException.class, () -> service.beginSectionApplication(owner, null, () -> true));
            service.beginSectionApplication(owner, () -> true, () -> true);
            assertThrows(IllegalStateException.class, () -> service.beginSectionApplication(new Object(), () -> true, () -> true));
            service.captureBuildingDirty(1, 4, 0);
            service.endSectionApplication(owner, true); // exception cleanup takes the same path
        } finally { service.endBuildingBatch(); }
        assertEquals(1, service.getQueueSize());
    }

    @Test void rotatingWindowFindsDeepForegroundWithoutDrainingTheOffscreenPrefix() {
        for(int i=0;i<512;i++)service.enqueueSection(SectionPos.of(i,4,0));
        var seen=new java.util.HashSet<SectionPos>();
        var out=new java.util.ArrayList<SectionPos>();
        var visible=SectionPos.of(500,4,0);
        var view=new SectionRefreshOrder.View(-100,72,8,s->{
            assertTrue(seen.add(s),"one visibility check per candidate per tick");return s.equals(visible);
        });
        for(int tick=0;tick<5&&!out.contains(visible);tick++){
            seen.clear();service.processScheduled(16,1,100,view,s->true,s->true,out::add,()->0L);
            assertTrue(seen.size()<=128,"bounded look-ahead, not a full queue scan");
        }
        assertTrue(out.contains(visible),"foreground discovered within one bounded scan cycle");
        assertTrue(service.getQueueSize()>490,"does not need to empty 500 older offscreen tasks");
    }

    @Test void rotatingWindowDoesNotChangeFifoAgeOrRetainDrainedUnloadedEntries() {
        for(int i=0;i<512;i++)service.enqueueSection(SectionPos.of(i,4,0));
        var none=new SectionRefreshOrder.View(-100,72,8,s->false);
        var out=new java.util.ArrayList<SectionPos>();
        service.processScheduled(16,1,100,none,s->true,s->true,out::add,()->0L);
        service.processScheduled(16,1,100,none,s->true,s->true,out::add,()->0L);
        assertEquals(List.of(SectionPos.of(0,4,0),SectionPos.of(1,4,0)),out);
        service.unloadChunk(2,0);
        assertEquals(SectionPos.of(3,4,0),service.drainBudget(1).getFirst());
        service.drainBudget(1000);
        var fresh=SectionPos.of(900,4,0);service.enqueueSection(fresh);service.enqueueSection(fresh);
        out.clear();service.processScheduled(16,4,100,none,s->true,s->true,out::add,()->0L);
        assertEquals(List.of(fresh),out,"no ghosts or duplicate scan entries after drain/unload");
        service.clear();service.enqueueSection(fresh);out.clear();
        service.processScheduled(16,4,100,none,s->true,s->true,out::add,()->0L);
        assertEquals(List.of(fresh),out);
    }

    @Test void rotatedInspectionPreservesLegacyNearAndFifoScheduling() {
        for(int i=0;i<512;i++)service.enqueueSection(SectionPos.of(i,4,0));
        var out=new java.util.ArrayList<SectionPos>();
        service.processScheduled(16,1,100,new SectionRefreshOrder.View(-100,72,8,s->false),s->true,s->true,out::add,()->0L);
        out.clear();service.processScheduled(4,100,null,s->true,s->true,out::add,()->0L);
        assertEquals(List.of(SectionPos.of(1,4,0),SectionPos.of(2,4,0),SectionPos.of(3,4,0),SectionPos.of(4,4,0)),out);
        out.clear();service.processScheduled(2,100,new SectionRefreshOrder.View(16008,72,8),s->true,s->true,out::add,()->0L);
        assertEquals(List.of(SectionPos.of(5,4,0),SectionPos.of(132,4,0)),out,"near schedule still examines original FIFO prefix");
    }

    @Test void visibleScheduleUsesRealDispatcherAndCountsFairnessInsideTheTotalBudget() {
        for (int i = 1; i <= 30; i++) service.enqueueSection(SectionPos.of(i, 4, 0));
        var result = new java.util.ArrayList<SectionPos>();
        var view = new SectionRefreshOrder.View(8, 72, 8, section -> section.x() >= 20);
        service.processScheduled(16, 4, 1_000_000, view, s -> true, s -> true, result::add, () -> 0L);
        assertEquals(15, result.size(), "11 foreground + 4 offscreen including fairness");
        assertEquals(SectionPos.of(1, 4, 0), result.getFirst());
        assertEquals(SectionPos.of(20, 4, 0), result.get(1));
        assertEquals(15, service.getQueueSize());
        assertEquals(4, result.stream().filter(s -> s.x() < 20).count());
    }

    @Test void offscreenDrainSlowsDownButTurnImmediatelyPrioritizesRemainingSections() {
        for (int i = 1; i <= 30; i++) service.enqueueSection(SectionPos.of(i, 4, 0));
        var result = new java.util.ArrayList<SectionPos>();
        var offscreen = new SectionRefreshOrder.View(8, 72, 8, s -> false);
        service.processScheduled(16, 4, 100, offscreen, s -> true, s -> true, result::add, () -> 0L);
        assertEquals(4, result.size());
        result.clear();
        var turned = new SectionRefreshOrder.View(8, 72, 8, s -> s.x() >= 20);
        service.processScheduled(16, 4, 100, turned, s -> true, s -> true, result::add, () -> 0L);
        assertEquals(SectionPos.of(5, 4, 0), result.getFirst(), "oldest fairness remains");
        assertEquals(SectionPos.of(20, 4, 0), result.get(1));
        assertFalse(result.contains(SectionPos.of(1, 4, 0)), "completed work is not replayed on turn");
    }

    @Test void singleSlotContinuousVisibleEditsCannotStarveOffscreenWork() {
        var result = new java.util.ArrayList<SectionPos>();
        var foreground = SectionPos.of(1, 4, 0);
        var old = SectionPos.of(200, 4, 0);
        var view = new SectionRefreshOrder.View(8, 72, 8, foreground::equals);
        service.enqueueSection(foreground);
        service.processScheduled(1, 1, 100, view, s -> true, s -> true, result::add, () -> 0L);
        service.enqueueSection(old);
        for (int i = 0; i < 4; i++) {
            service.enqueueSection(foreground);
            service.processScheduled(1, 1, 100, view, s -> true, s -> true, result::add, () -> 0L);
        }
        assertTrue(result.contains(old), "single-slot fairness at least every fourth dispatch tick");
    }

    @Test void visibleWaitingMeshIsKickedOnceThenFinallyRefreshedWithoutStarvingBackground() {
        var result = new java.util.ArrayList<SectionPos>();
        var waiting = SectionPos.of(1, 4, 0);
        var other = SectionPos.of(20, 4, 0);
        var view = new SectionRefreshOrder.View(8, 72, 8, waiting::equals);
        service.enqueueSection(waiting);
        service.enqueueSection(other);
        for (int i = 0; i < 20; i++) {
            service.processScheduled(16, 1, 100, view, s -> true, s -> !s.equals(waiting), result::add, () -> 0L);
        }
        assertEquals(List.of(waiting, other), result);
        service.processScheduled(16, 1, 100, view, s -> true, s -> true, result::add, () -> 0L);
        assertEquals(List.of(waiting, other, waiting), result);
        assertEquals(0, service.getQueueSize());
    }

    @Test void visibleSoftBudgetRetainsAgeOfSelectedButNotDispatchedWork() {
        for (int i = 1; i <= 20; i++) service.enqueueSection(SectionPos.of(i, 4, 0));
        var time = new java.util.concurrent.atomic.AtomicLong();
        var result = new java.util.ArrayList<SectionPos>();
        var view = new SectionRefreshOrder.View(8, 72, 8, s -> s.x() > 10);
        service.processScheduled(16, 4, 10, view, s -> true, s -> true, s -> {
            result.add(s);
            time.addAndGet(6);
        }, time::get);
        assertEquals(List.of(SectionPos.of(1, 4, 0), SectionPos.of(11, 4, 0)), result);
        assertEquals(SectionPos.of(2, 4, 0), service.drainBudget(1).getFirst());
    }

    @Test void repeatedNotificationsAcrossCoordinateCacheCollisionsKeepFifoAndCanBeRequeued() {
        var first = SectionPos.of(-1, -3, 5);
        var second = SectionPos.of(3, 1, -3);
        service.beginBuildingBatch();
        try {
            for (int i=0; i<256; i++) {
                assertTrue(service.captureBuildingDirty(first.x(), first.y(), first.z()));
                assertTrue(service.captureBuildingDirty(second.x(), second.y(), second.z()));
            }
            assertEquals(List.of(first, second), service.drainBudget(8));
            assertTrue(service.captureBuildingDirty(second.x(), second.y(), second.z()));
            assertEquals(List.of(second), service.drainBudget(8));
        } finally {service.endBuildingBatch();}
    }

    @Test void dispatchIsNotRecapturedEvenInsideAnOngoingBuildingBatch() {
        service.beginBuildingBatch();
        try {
            assertTrue(service.captureBuildingDirty(1,4,2));
            service.processScheduled(4,1_000_000,null,s->true,s->true,s->{
                assertFalse(service.captureBuildingDirty(s.x(),s.y(),s.z()));
                assertFalse(service.captureBuildingBlock(s.origin()));
            },()->0L);
            assertEquals(0,service.getQueueSize());
            assertTrue(service.captureBuildingDirty(1,4,2),"new changes after dispatch are still captured");
        } finally {service.endBuildingBatch();}
    }

    @Test void dispatchScopeIsRestoredAfterRendererFailure() {
        service.beginBuildingBatch();
        try {
            service.enqueueSection(SectionPos.of(1,4,2));
            assertThrows(IllegalStateException.class,()->service.processScheduled(1,100,null,
                    s->true,s->true,s->{throw new IllegalStateException("test");},()->0L));
            assertTrue(service.captureBuildingDirty(1,4,2));
        } finally {service.endBuildingBatch();}
    }

    @Test void scheduledDispatchHasBothCountAndSoftTimeBudgets() {
        var time = new java.util.concurrent.atomic.AtomicLong();
        var dispatched = new java.util.ArrayList<SectionPos>();
        for (int i=0;i<10;i++) service.enqueueSection(SectionPos.of(i,4,0));
        service.processScheduled(4,10,null,s->true,s->true,s->{dispatched.add(s);time.addAndGet(6);},time::get);
        assertEquals(2,dispatched.size());
        assertEquals(8,service.getQueueSize());
        assertEquals(new BlockVisualRefreshService.DispatchDiagnostics(1,2,12,12,8),service.dispatchDiagnostics());
        assertEquals(SectionPos.of(2,4,0),service.drainBudget(1).getFirst(), "unprocessed selections keep FIFO age");
    }

    @Test void configuredNearFirstDoesNotStarveOldFarWorkDuringContinuousEdits() {
        var far=SectionPos.of(500,4,0);
        service.enqueueSection(far);
        var result=new java.util.ArrayList<SectionPos>();
        for(int i=0;i<20;i++){
            service.enqueueSection(SectionPos.of(i%3,4,0));
            service.processScheduled(1,1_000_000,new SectionRefreshOrder.View(8,72,8),
                    s->true,s->true,result::add,()->0L);
        }
        assertTrue(result.contains(far));
        assertEquals(20,service.dispatchDiagnostics().ticks());
    }

    @Test void slowInitialMeshStillGetsFinalInvalidationAfterNearPriorityDispatch() {
        var waiting=SectionPos.of(0,4,0);
        var far=SectionPos.of(10,4,0);
        service.enqueueSection(waiting);
        service.enqueueSection(far);
        var result=new java.util.ArrayList<SectionPos>();
        for(int i=0;i<20;i++) service.processScheduled(1,100,new SectionRefreshOrder.View(8,72,8),
                s->true,s->!s.equals(waiting),result::add,()->0L);
        assertEquals(List.of(waiting,far),result,"must not repeatedly restart the unfinished worker");
        service.processScheduled(1,100,new SectionRefreshOrder.View(8,72,8),s->true,s->true,result::add,()->0L);
        assertEquals(List.of(waiting,far,waiting),result);
        assertEquals(0,service.getQueueSize());
    }

    @Test void scheduledUnloadAndClearLeaveNoPendingEntriesOrCounters() {
        service.enqueueSection(SectionPos.of(0,4,0));
        service.processScheduled(1,100,null,s->false,s->{fail();return false;},s->fail(),()->0L);
        assertEquals(0,service.getQueueSize());
        service.clear();
        assertEquals(new BlockVisualRefreshService.DispatchDiagnostics(0,0,0,0,0),service.dispatchDiagnostics());
    }

    @Test void interiorVisualChangeOnlyRebuildsItsSection(){
        service.enqueueBlockChange(new net.minecraft.core.BlockPos(7,71,7));
        assertEquals(List.of(SectionPos.of(0,4,0)),service.drainBudget(100));
    }
    @Test void boundaryVisualChangeIncludesAllAoNeighborsAndDeduplicates(){
        var pos=new net.minecraft.core.BlockPos(15,64,16);
        service.enqueueBlockChange(pos);service.enqueueBlockChange(pos);
        assertEquals(8,service.getQueueSize());
        var expected=new java.util.HashSet<SectionPos>();
        for(int x=0;x<=1;x++)for(int y=3;y<=4;y++)for(int z=0;z<=1;z++)expected.add(SectionPos.of(x,y,z));
        assertEquals(expected,new java.util.HashSet<>(service.drainBudget(100)));
    }
    @Test void negativeCoordinatesUseFloorSectionBoundaries(){
        service.enqueueBlockChange(new net.minecraft.core.BlockPos(-16,-16,-16));
        var expected=new java.util.HashSet<SectionPos>();
        for(int x=-2;x<=-1;x++)for(int y=-2;y<=-1;y++)for(int z=-2;z<=-1;z++)expected.add(SectionPos.of(x,y,z));
        assertEquals(expected,new java.util.HashSet<>(service.drainBudget(100)));
    }
    @Test void adjacentEditsInOneSectionDoNotMultiplyRebuildWork(){
        for(int x=1;x<15;x++)for(int z=1;z<15;z++)service.enqueueBlockChange(new net.minecraft.core.BlockPos(x,70,z));
        assertEquals(1,service.getQueueSize());
    }

    @Test
    @DisplayName("Deduplicates queued chunk sections")
    void testDeduplication() {
        SectionPos pos1 = SectionPos.of(1, 2, 3);
        SectionPos pos2 = SectionPos.of(1, 2, 3); // duplicate
        SectionPos pos3 = SectionPos.of(4, 5, 6);

        service.enqueueSection(pos1);
        service.enqueueSection(pos2);
        service.enqueueSection(pos3);

        assertEquals(2, service.getQueueSize());
    }

    @Test
    @DisplayName("Drains sections according to tick budget")
    void testBudgetDrain() {
        for (int i = 0; i < 10; i++) {
            service.enqueueSection(SectionPos.of(i, 0, 0));
        }
        assertEquals(10, service.getQueueSize());

        List<SectionPos> batch1 = service.drainBudget(BlockVisualRefreshService.SECTION_BUDGET_PER_TICK);
        assertEquals(4, batch1.size());
        assertEquals(6, service.getQueueSize());

        List<SectionPos> batch2 = service.drainBudget(BlockVisualRefreshService.SECTION_BUDGET_PER_TICK);
        assertEquals(4, batch2.size());
        assertEquals(2, service.getQueueSize());

        List<SectionPos> batch3 = service.drainBudget(BlockVisualRefreshService.SECTION_BUDGET_PER_TICK);
        assertEquals(2, batch3.size());
        assertEquals(0, service.getQueueSize());
    }

    @Test
    @DisplayName("Indexes only tracked block types and removes them on clear")
    void testAffectedSectionIndex() {
        ResourceLocation grass = ResourceLocation.fromNamespaceAndPath("minecraft", "grass_block");
        ResourceLocation dirt = ResourceLocation.fromNamespaceAndPath("minecraft", "dirt");
        SectionPos section = SectionPos.of(2, 4, 6);

        service.replaceTrackedBlockTypes(java.util.Set.of(grass));
        service.recordIndexedSection(section, java.util.Set.of(grass, dirt));

        assertEquals(1, service.getIndexedSectionCount(grass));
        assertEquals(0, service.getIndexedSectionCount(dirt));

        service.clear();
        assertEquals(0, service.getIndexedSectionCount(grass));
    }

    @Test
    @DisplayName("Queues a removed visual source before dropping its index")
    void testRemovingTrackedTypeInvalidatesIndexedSections() {
        ResourceLocation grass = ResourceLocation.fromNamespaceAndPath("minecraft", "grass_block");
        SectionPos section = SectionPos.of(2, 4, 6);

        service.replaceTrackedBlockTypes(java.util.Set.of(grass));
        service.recordIndexedSection(section, java.util.Set.of(grass));

        service.replaceTrackedBlockTypes(java.util.Set.of());

        assertEquals(0, service.getIndexedSectionCount(grass));
        var rebuilt=service.drainBudget(100);assertEquals(27,rebuilt.size());assertTrue(rebuilt.contains(section));
    }
    @Test void initialMeshInFlightKeepsInvalidationAndDoesNotStarveReadySections(){
        var first=SectionPos.of(1,4,1);var second=SectionPos.of(2,4,1);var result=new java.util.ArrayList<SectionPos>();
        service.enqueueSection(first);service.enqueueSection(second);
        service.processReady(1,s->true,s->!s.equals(first),result::add);assertEquals(List.of(first),result);assertEquals(2,service.getQueueSize());
        service.processReady(1,s->true,s->!s.equals(first),result::add);assertEquals(List.of(first,second),result);assertEquals(1,service.getQueueSize());
        for(int i=0;i<100;i++)service.processReady(1,s->true,s->false,result::add);
        assertEquals(2,result.size(),"waiting must not repeatedly cancel/restart mesh workers");
        service.enqueueSection(first);service.processReady(1,s->true,s->true,result::add);assertEquals(List.of(first,second,first),result);assertEquals(0,service.getQueueSize());
    }
    @Test void aNewEditAfterCompletionCanKickANewUnbuiltMesh(){
        var pos=SectionPos.of(1,4,1);var result=new java.util.ArrayList<SectionPos>();
        service.enqueueSection(pos);service.processReady(4,s->true,s->false,result::add);
        service.processReady(4,s->true,s->true,result::add);
        service.enqueueSection(pos);service.processReady(4,s->true,s->false,result::add);
        assertEquals(List.of(pos,pos,pos),result);
    }
    @Test void batchedDirtyNotificationsCoalesceAndStopCapturingAfterScope(){
        assertFalse(service.captureBuildingDirty(0,4,0));
        service.beginBuildingBatch();
        try{for(int i=0;i<4096;i++)assertTrue(service.captureBuildingDirty(0,4,0));
            service.beginBuildingBatch();try{assertTrue(service.captureBuildingDirty(1,4,0));}finally{service.endBuildingBatch();}
            assertTrue(service.captureBuildingDirty(0,4,0));
        }finally{service.endBuildingBatch();}
        assertFalse(service.captureBuildingDirty(0,4,0));
        assertEquals(4098,service.batchedNotifications());assertEquals(2,service.getQueueSize());
        assertEquals(List.of(SectionPos.of(0,4,0),SectionPos.of(1,4,0)),service.drainBudget(4));
    }
    @Test void renderBatchDoesNotCaptureAnotherThreadsUpdates()throws Exception{
        service.beginBuildingBatch();try{var result=new java.util.concurrent.atomic.AtomicBoolean(true);
            var other=new Thread(()->result.set(service.captureBuildingDirty(1,4,1)));other.start();other.join();assertFalse(result.get());
        }finally{service.endBuildingBatch();}assertEquals(0,service.getQueueSize());
    }
    @Test void fullCubeCoalesces8192BlockNotificationsInto27Sections(){
        service.beginBuildingBatch();try{
            for(int x=0;x<16;x++)for(int y=64;y<80;y++)for(int z=0;z<16;z++){
                var pos=new net.minecraft.core.BlockPos(x,y,z);assertTrue(service.captureBuildingBlock(pos));assertTrue(service.captureBuildingBlock(pos));
            }
        }finally{service.endBuildingBatch();}
        assertEquals(8192,service.batchedNotifications());assertEquals(27,service.getQueueSize());
    }
    @Test void unloadResetsFirstMeshKick(){
        var pos=SectionPos.of(-1,4,2);var result=new java.util.ArrayList<SectionPos>();
        service.enqueueSection(pos);service.processReady(1,s->true,s->false,result::add);service.unloadChunk(-1,2);
        service.enqueueSection(pos);service.processReady(1,s->true,s->false,result::add);assertEquals(List.of(pos,pos),result);
    }
    @Test void unloadedUnbuiltSectionsAreDiscardedRatherThanRetriedForever(){
        service.enqueueSection(SectionPos.of(1,4,1));service.processReady(4,s->false,s->false,s->fail("unloaded section rebuilt"));assertEquals(0,service.getQueueSize());
    }

    @Test void relightUsesNearbyChunkMembershipAndOnlyActiveTypes(){
        var dirt=ResourceLocation.parse("minecraft:dirt");var stone=ResourceLocation.parse("minecraft:stone");
        service.replaceTrackedBlockTypes(java.util.Set.of(dirt,stone));
        var near=SectionPos.of(-2,4,0);var neighbor=SectionPos.of(0,-2,-2);
        service.recordIndexedSection(near,java.util.Set.of(dirt,stone));
        service.recordIndexedSection(neighbor,java.util.Set.of(stone));
        for(int x=10;x<1010;x++)service.recordIndexedSection(SectionPos.of(x,4,0),java.util.Set.of(dirt));
        var visited=new java.util.HashMap<SectionPos,java.util.Set<ResourceLocation>>();
        service.forEachRelightSection(-1,-1,java.util.Set.of(dirt),(section,types)->assertNull(visited.put(section,types)));
        assertEquals(java.util.Map.of(near,java.util.Set.of(dirt)),visited);
    }

    @Test void replacingMembershipAndRemovingOneRuleKeepsRetainedChunkIndex(){
        var dirt=ResourceLocation.parse("minecraft:dirt");var stone=ResourceLocation.parse("minecraft:stone");
        service.replaceTrackedBlockTypes(java.util.Set.of(dirt,stone));var section=SectionPos.of(0,4,0);
        service.recordIndexedSection(section,java.util.Set.of(dirt));
        service.recordIndexedSection(section,java.util.Set.of(dirt,stone));
        service.replaceTrackedBlockTypes(java.util.Set.of(stone));
        assertEquals(0,service.getIndexedSectionCount(dirt));assertEquals(1,service.getIndexedSectionCount(stone));
        var visited=new java.util.ArrayList<SectionPos>();
        service.forEachRelightSection(0,0,java.util.Set.of(stone),(s,t)->visited.add(s));
        assertEquals(List.of(section),visited);
    }

    @Test void unloadingClearsCanvasOnlyQueueEntriesWithoutDroppingOtherChunks(){
        var dirt=ResourceLocation.parse("minecraft:dirt");service.replaceTrackedBlockTypes(java.util.Set.of(dirt));
        var indexed=SectionPos.of(-1,4,2);var canvasOnly=SectionPos.of(-1,7,2);var other=SectionPos.of(8,4,8);
        service.recordIndexedSection(indexed,java.util.Set.of(dirt));service.recordIndexedSection(other,java.util.Set.of(dirt));
        service.enqueueSection(indexed);service.enqueueSection(other);service.enqueueSection(canvasOnly);
        service.unloadChunk(-1,2);
        assertEquals(List.of(other),service.drainBudget(100));assertEquals(1,service.getIndexedSectionCount(dirt));
        service.forEachRelightSection(-1,2,java.util.Set.of(dirt),(s,t)->fail("unloaded section retained"));
        service.enqueueSection(canvasOnly);assertEquals(List.of(canvasOnly),service.drainBudget(100));
    }

    @Test void drainedAndRetriedEntriesRetainCorrectChunkMembership(){
        var first=SectionPos.of(1,4,1);var second=SectionPos.of(2,4,1);
        service.enqueueSection(first);service.enqueueSection(second);
        assertEquals(List.of(first),service.drainBudget(1));service.enqueueSection(first);
        service.unloadChunk(1,1);assertEquals(List.of(second),service.drainBudget(10));
        service.clear();service.forEachRelightSection(1,1,java.util.Set.of(ResourceLocation.parse("minecraft:dirt")),(s,t)->fail());
    }
}
