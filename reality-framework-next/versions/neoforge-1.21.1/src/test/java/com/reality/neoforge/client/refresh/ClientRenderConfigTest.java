package com.reality.neoforge.client.refresh;

import com.electronwill.nightconfig.core.CommentedConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientRenderConfigTest {
    @Test void fourBuildingOrdersPreserveBudgetsAndCorrectUnknownValues(){
        var config=CommentedConfig.inMemory();ClientRenderConfig.SPEC.correct(config);
        assertEquals("TOP_DOWN",config.get("buildingUpdateOrder").toString());
        for(var order:com.reality.neoforge.creator.building.BuildingUpdateOrder.values()){
            config.set("buildingUpdateOrder",order.name());assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
            assertFalse(config.contains("buildingStructureApplyMillis"));
            assertEquals(16,(int)config.get("buildingRefreshSectionsPerTick"));
        }
        config.set("buildingUpdateOrder","WAIT_TOGETHER");assertFalse(ClientRenderConfig.SPEC.isCorrect(config));
        ClientRenderConfig.SPEC.correct(config);assertEquals("TOP_DOWN",config.get("buildingUpdateOrder").toString());
    }
    @Test void buildingCacheBudgetIsSharedConfigurableAndPreservesOtherPreferences() {
        var config=CommentedConfig.inMemory();config.set("buildingRefreshSectionsPerTick",4);
        ClientRenderConfig.SPEC.correct(config);
        assertEquals(256,(int)config.get("buildingCacheMemoryMiB"));
        for(int budget:new int[]{16,64,128,256,512,1024}) {
            config.set("buildingCacheMemoryMiB",budget);ClientRenderConfig.SPEC.correct(config);
            assertEquals(budget,(int)config.get("buildingCacheMemoryMiB"));
            assertEquals(4,(int)config.get("buildingRefreshSectionsPerTick"));
        }
        config.set("buildingCacheMemoryMiB",Integer.MAX_VALUE);
        assertFalse(ClientRenderConfig.SPEC.isCorrect(config));
        ClientRenderConfig.SPEC.correct(config);assertTrue((int)config.get("buildingCacheMemoryMiB")<=1024);
    }
    @Test void oldTimeLimitsAreRemovedWithoutResettingOtherPreferences() {
        var config = CommentedConfig.inMemory();
        config.set("buildingRefreshSectionsPerTick", 32);
        config.set("buildingSectionReplacement", false);
        for (double millis : new double[]{0.0, 0.5, 8.0, 16.0}) {
            config.set("buildingStructureApplyMillis", millis);
            config.set("buildingRefreshDispatchMillis", millis);
            ClientRenderConfig.SPEC.correct(config);
            assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
            assertFalse(config.contains("buildingStructureApplyMillis"));
            assertFalse(config.contains("buildingRefreshDispatchMillis"));
            assertEquals(32, (int) config.get("buildingRefreshSectionsPerTick"));
            assertFalse((boolean) config.get("buildingSectionReplacement"));
        }
    }

    @Test void defaultsMatchTheBoundedRuntimeSchedule() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
        assertEquals(ClientRenderConfig.RefreshOrder.VISIBLE_FIRST,
                ClientRenderConfig.RefreshOrder.valueOf(config.get("buildingRefreshOrder").toString()));
        assertEquals(16, (int) config.get("buildingRefreshSectionsPerTick"));
        assertFalse(config.contains("buildingRefreshBackgroundSectionsPerTick"));
        assertEquals(ClientRenderConfig.sections(),ClientRenderConfig.backgroundSections());
        assertFalse(config.contains("buildingRefreshDispatchMillis"));
        assertFalse(config.contains("buildingStructureApplyMillis"));
        assertEquals(4, (int) config.get("buildingRefreshIntervalTicks"));
        assertEquals(2, (int) config.get("buildingRefreshApplyWaitTicks"));
        assertFalse(config.contains("buildingSwitchMode"));
        assertFalse(config.contains("buildingInstantMaxWaitMillis"));
    }

    @Test void sectionApplicationWaitCanBeDisabledButCannotBecomeAnUnboundedBarrier() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        for (int wait = 0; wait <= 4; wait++) {
            config.set("buildingRefreshApplyWaitTicks", wait);
            assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
        }
        for (int wait : new int[]{-1, 5, 1000}) {
            config.set("buildingRefreshApplyWaitTicks", wait);
            assertFalse(ClientRenderConfig.SPEC.isCorrect(config));
        }
    }

    @Test void invalidProgressiveSettingsAreCorrected() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        config.set("buildingRefreshOrder", "WAIT_TOGETHER");
        config.set("buildingRefreshSectionsPerTick", 1_000_000);
        config.set("buildingRefreshDispatchMillis", -1.0);
        config.set("buildingStructureApplyMillis", -1.0);
        config.set("buildingRefreshIntervalTicks", 0);
        assertFalse(ClientRenderConfig.SPEC.isCorrect(config));
        ClientRenderConfig.SPEC.correct(config);
        assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
        assertEquals(1_000_000, (int) config.get("buildingRefreshSectionsPerTick"));
        assertFalse(config.contains("buildingRefreshDispatchMillis"));
        assertFalse(config.contains("buildingStructureApplyMillis"));
        assertTrue((int) config.get("buildingRefreshIntervalTicks") >= 1);
    }

    @Test void fifoAndMinimumBudgetAreAccepted() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        config.set("buildingRefreshOrder", "FIFO");
        config.set("buildingRefreshSectionsPerTick", 1);
        assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
    }

    @Test void sectionCountsHaveNoSecondaryDeadline() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        assertEquals(16, (int) config.get("buildingRefreshSectionsPerTick"));
        for(int budget:new int[]{0,4,8,16,32,64,65,128,1_000_000,Integer.MAX_VALUE}) {
            config.set("buildingRefreshSectionsPerTick",budget);
            assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
            assertFalse(config.contains("buildingRefreshDispatchMillis"));
        }
        config.set("buildingRefreshSectionsPerTick",-1);
        assertFalse(ClientRenderConfig.SPEC.isCorrect(config));
    }

    @Test void existingExplicitRefreshBudgetIsNotOverwrittenByTheNewDefault() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        config.set("buildingRefreshSectionsPerTick", 4);
        ClientRenderConfig.SPEC.correct(config);
        assertEquals(4, (int) config.get("buildingRefreshSectionsPerTick"));
        config.set("buildingRefreshSectionsPerTick", 16);
        ClientRenderConfig.SPEC.correct(config);
        assertEquals(16, (int) config.get("buildingRefreshSectionsPerTick"));
    }

    @Test void legacyBackgroundSettingIsRemovedAndSharedSelectionPreserved() {
        var config=CommentedConfig.inMemory();
        config.set("buildingRefreshBackgroundSectionsPerTick",4);
        config.set("buildingRefreshSectionsPerTick",0);
        ClientRenderConfig.SPEC.correct(config);
        assertFalse(config.contains("buildingRefreshBackgroundSectionsPerTick"));
        assertEquals(0,(int)config.get("buildingRefreshSectionsPerTick"));
    }

    @Test void existingOrdersShareTheCountSettingIncludingUnlimited() {
        for (String order : new String[]{"FIFO", "NEAR_FIRST", "VISIBLE_FIRST"}) {
            var config = CommentedConfig.inMemory();
            config.set("buildingRefreshOrder", order);
            ClientRenderConfig.SPEC.correct(config);
            assertEquals(order, config.get("buildingRefreshOrder").toString());
            for (int budget : new int[]{0, 1, 2, 4, 16, 64, 128, Integer.MAX_VALUE}) {
                config.set("buildingRefreshSectionsPerTick", budget);
                assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
            }
            for (int budget : new int[]{-1, Integer.MIN_VALUE}) {
                config.set("buildingRefreshSectionsPerTick", budget);
                assertFalse(ClientRenderConfig.SPEC.isCorrect(config));
            }
        }
    }

    @Test void legacyPresentationSettingsAreRemovedWithoutResettingProgressivePreferences() {
        for(var mode:new String[]{"INSTANT", "PROGRESSIVE", "WAIT_TOGETHER"}){
            var config = CommentedConfig.inMemory();
            ClientRenderConfig.SPEC.correct(config);
            config.set("buildingSwitchMode", mode);
            config.set("buildingRefreshIntervalTicks", 20);
            config.set("buildingInstantMaxWaitMillis", 250);
            config.set("buildingRefreshSectionsPerTick", 32);
            config.set("buildingRefreshOrder", "FIFO");
            ClientRenderConfig.SPEC.correct(config);
            assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
            assertFalse(config.contains("buildingSwitchMode"));
            assertFalse(config.contains("buildingInstantMaxWaitMillis"));
            assertEquals(20, (int) config.get("buildingRefreshIntervalTicks"));
            assertEquals(32, (int) config.get("buildingRefreshSectionsPerTick"));
            assertEquals("FIFO", config.get("buildingRefreshOrder").toString());
        }
    }
}
