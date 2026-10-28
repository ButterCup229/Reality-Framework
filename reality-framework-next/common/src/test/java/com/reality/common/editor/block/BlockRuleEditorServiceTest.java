package com.reality.common.editor.block;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.common.rule.publish.RulePublishService;
import com.reality.common.rule.store.JsonRuleStore;
import com.reality.core.rule.condition.*;
import com.reality.core.rule.model.*;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.validation.RuleValidator;
import com.reality.core.target.BlockTargetIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BlockRuleEditorServiceTest {
    @TempDir Path dir;
    static final TargetSelector TARGET = target("overworld");
    static TargetSelector target(String dim) { return TargetSelector.instance(BlockTargetIdentity.of("minecraft",dim,1,64,3).toInstanceKey()); }
    static final String LEGACY = "mimic_1_64_3_s";
    static BlockRuleEditorService.Stage stage() { return new BlockRuleEditorService.Stage("observer@reality:san","LESS_THAN",50,"minecraft:stone",-20); }
    static RuleDefinition unrelated(String id) { return new RuleDefinition(RuleId.of("test",id),id,"",TARGET,1,0,1,0,true,EnvironmentCondition.inDarkness(),Map.of("visible",RulePropertyValue.flag(false)),List.of()); }
    RulePublishService service() { return new RulePublishService(new JsonRuleStore(dir,new DefaultRealityPathService()),new RuleValidator()); }

    @Test void dimensionIncludedInIdentity() {
        assertNotEquals(BlockRuleEditorService.prefix(TARGET),BlockRuleEditorService.prefix(target("the_nether")));
    }
    @Test void roundTripPreservesPriorityAndReference() {
        assertEquals(List.of(stage()),BlockRuleEditorService.read(TARGET,LEGACY,BlockRuleEditorService.compile(TARGET,List.of(stage()))));
    }
    @Test void malformedStagesRejected() {
        assertThrows(IllegalArgumentException.class,() -> new BlockRuleEditorService.Stage("bad::id","LESS_THAN",2,"minecraft:stone",1));
        assertThrows(IllegalArgumentException.class,() -> new BlockRuleEditorService.Stage("reality:san","BAD",2,"minecraft:stone",1));
        assertThrows(IllegalArgumentException.class,() -> new BlockRuleEditorService.Stage("reality:san","LESS_THAN",Double.NaN,"minecraft:stone",1));
        assertThrows(IllegalArgumentException.class,() -> BlockRuleEditorService.compile(TARGET,Collections.nCopies(33,stage())));
    }
    @Test void saveAndDisablePreserveSameTargetRulesAndUnpublishedDraft() {
        var s = service();
        s.updateDraft(d -> d.addOrUpdate(unrelated("published"))); assertTrue(s.publish("seed").success());
        s.updateDraft(d -> d.addOrUpdate(unrelated("unfinished")));
        assertTrue(s.publishScoped(1,r -> BlockRuleEditorService.owns(r,TARGET,LEGACY),BlockRuleEditorService.compile(TARGET,List.of(stage())),"save").success());
        assertTrue(s.publishScoped(2,r -> BlockRuleEditorService.owns(r,TARGET,LEGACY),List.of(),"disable").success());
        assertEquals(List.of(unrelated("published")),s.getPublishedRuleSet().rules());
        assertTrue(service().getDraftSnapshot().find(RuleId.of("test","unfinished")).isPresent());
    }
    @Test void protectsAdvancedOrDisabledOwnedRule() {
        var basic = BlockRuleEditorService.compile(TARGET,List.of(stage())).getFirst();
        var advanced = new RuleDefinition(basic.id(),"advanced","",TARGET,1,0,1,0,false,basic.condition(),basic.propertyOverrides(),List.of());
        assertThrows(IllegalArgumentException.class,() -> BlockRuleEditorService.read(TARGET,LEGACY,List.of(advanced)));
    }
    @Test void staleVersionAndOwnedDraftConflictAreRejected() {
        var s = service(); var rules = BlockRuleEditorService.compile(TARGET,List.of(stage()));
        assertFalse(s.publishScoped(5,r -> BlockRuleEditorService.owns(r,TARGET,LEGACY),rules,"stale").success());
        s.updateDraft(d -> d.addOrUpdate(rules.getFirst()));
        assertFalse(s.publishScoped(0,r -> BlockRuleEditorService.owns(r,TARGET,LEGACY),List.of(),"conflict").success());
        assertEquals(0,s.getPublishedRuleSet().version());
    }
    @Test void failedDraftWriteDoesNotChangeMemoryOrLaterPublish() {
        var store = new JsonRuleStore(dir,new DefaultRealityPathService()) {
            @Override public void saveDraft(RuleDraft d) { throw new IllegalStateException("injected"); }
        };
        var s = new RulePublishService(store,new RuleValidator());
        assertThrows(IllegalStateException.class,() -> s.updateDraft(d -> d.addOrUpdate(unrelated("lost"))));
        assertTrue(s.getDraftSnapshot().rules().isEmpty());
    }
}
