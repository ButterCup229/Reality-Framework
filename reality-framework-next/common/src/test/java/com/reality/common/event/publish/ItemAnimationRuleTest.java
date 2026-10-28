package com.reality.common.event.publish;

import com.reality.common.event.EventDispatcher;
import com.reality.common.event.store.EventRuleStore;
import com.reality.core.action.*;
import com.reality.core.event.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ItemAnimationRuleTest {
    @Test void animationRunsOnServerForSelectedExecutor() {
        var observer=new com.reality.core.holder.SimpleVariableHolder(com.reality.core.holder.HolderType.PLAYER,"observer");
        var executor=new com.reality.core.holder.SimpleVariableHolder(com.reality.core.holder.HolderType.PLAYER,"executor");
        var action=ActionDefinition.playItemAnimation("offhand","open");
        var captured=new java.util.ArrayList<com.reality.core.holder.VariableHolder>();
        var dispatcher=new EventDispatcher();
        dispatcher.setActionExecutionHandler(new EventDispatcher.ActionExecutionHandler() {
            public void onServerAction(ActionDefinition actual,com.reality.core.holder.VariableHolder holder,EventContext context) {
                assertEquals(action,actual);captured.add(holder);
            }
            public void onVisualAction(ActionDefinition actual,com.reality.core.holder.VariableHolder holder,EventContext context) {
                fail("Animation must use the server action bridge");
            }
        });
        dispatcher.registerRule(EventActionRule.builder("open","*",EventType.ON_DAMAGE)
                .withTargetSelector(com.reality.core.selector.TargetSelectorDefinition.executor())
                .withActions(List.of(action)).build());
        var result=dispatcher.dispatch(EventContext.builder(EventType.ON_DAMAGE,"damage")
                .withObserver(observer).withExecutor(executor).build());
        assertEquals(List.of(executor),captured);
        assertEquals(1,result.executedActions().size());
    }
    @Test void rejectsUnknownHandAndClip() {
        assertThrows(IllegalArgumentException.class,()->ActionDefinition.playItemAnimation("head","open"));
        assertThrows(IllegalArgumentException.class,()->ActionDefinition.playItemAnimation("offhand","teleport"));
        assertTrue(ActionType.PLAY_ITEM_ANIMATION.isServerAction());
        assertFalse(ActionType.PLAY_ITEM_ANIMATION.isVariableAction());
    }
    @Test void publishedAnimationSurvivesReload(@TempDir Path dir) throws java.io.IOException {
        var service=new EventRulePublishService(new EventRuleStore(dir));
        var action=ActionDefinition.playItemAnimation("offhand","open");
        service.updateDraft(d->d.add(EventActionRule.builder("animation_open","*",EventType.ON_DAMAGE).withActions(List.of(action)).build()));
        var result=service.publish("animation bridge");assertTrue(result.success(),result.errors().toString());
        var saved=new EventRuleStore(dir).loadPublishedRuleSet().orElseThrow();
        assertEquals(action,saved.rules().getFirst().actions().getFirst());
    }
}
