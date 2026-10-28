package com.reality.neoforge.client.refresh;

import com.electronwill.nightconfig.core.CommentedConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientRenderConfigTest {
    @Test void defaultsMatchTheBoundedRuntimeSchedule() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
        assertEquals(ClientRenderConfig.RefreshOrder.VISIBLE_FIRST,
                ClientRenderConfig.RefreshOrder.valueOf(config.get("buildingRefreshOrder").toString()));
        assertEquals(16, (int) config.get("buildingRefreshSectionsPerTick"));
        assertEquals(16, (int) config.get("buildingRefreshBackgroundSectionsPerTick"));
        assertEquals(1.0, (double) config.get("buildingRefreshDispatchMillis"));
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
        config.set("buildingRefreshIntervalTicks", 0);
        assertFalse(ClientRenderConfig.SPEC.isCorrect(config));
        ClientRenderConfig.SPEC.correct(config);
        assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
        assertTrue((int) config.get("buildingRefreshSectionsPerTick") <= 64);
        assertTrue((double) config.get("buildingRefreshDispatchMillis") >= 0.1);
        assertTrue((int) config.get("buildingRefreshIntervalTicks") >= 1);
    }

    @Test void fifoAndMinimumBudgetAreAccepted() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        config.set("buildingRefreshOrder", "FIFO");
        config.set("buildingRefreshSectionsPerTick", 1);
        config.set("buildingRefreshDispatchMillis", 0.1);
        assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
    }

    @Test void extendedPressureBudgetsKeepTheCpuGuardAndDefault() {
        var config = CommentedConfig.inMemory();
        ClientRenderConfig.SPEC.correct(config);
        assertEquals(16, (int) config.get("buildingRefreshSectionsPerTick"));
        for(int budget:new int[]{4,8,16,32,64}) {
            config.set("buildingRefreshSectionsPerTick",budget);
            assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
            assertEquals(1.0, (double)config.get("buildingRefreshDispatchMillis"));
        }
        config.set("buildingRefreshSectionsPerTick",65);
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

    @Test void explicitLowBackgroundBudgetSurvivesDefaultChange() {
        var config=CommentedConfig.inMemory();
        config.set("buildingRefreshBackgroundSectionsPerTick",4);
        ClientRenderConfig.SPEC.correct(config);
        assertEquals(4,(int)config.get("buildingRefreshBackgroundSectionsPerTick"));
        assertEquals(16,(int)config.get("buildingRefreshSectionsPerTick"));
    }

    @Test void existingOrdersArePreservedAndOffscreenBudgetIsBounded() {
        for (String order : new String[]{"FIFO", "NEAR_FIRST", "VISIBLE_FIRST"}) {
            var config = CommentedConfig.inMemory();
            config.set("buildingRefreshOrder", order);
            ClientRenderConfig.SPEC.correct(config);
            assertEquals(order, config.get("buildingRefreshOrder").toString());
            for (int budget : new int[]{1, 2, 4, 16, 64}) {
                config.set("buildingRefreshBackgroundSectionsPerTick", budget);
                assertTrue(ClientRenderConfig.SPEC.isCorrect(config));
            }
            for (int budget : new int[]{0, -1, 65}) {
                config.set("buildingRefreshBackgroundSectionsPerTick", budget);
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
