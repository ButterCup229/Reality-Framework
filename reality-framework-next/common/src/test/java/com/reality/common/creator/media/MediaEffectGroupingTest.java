package com.reality.common.creator.media;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MediaEffectGroupingTest {
    static class Holder extends SimpleVariableHolder implements PlayerMediaTarget {
        private final List<List<CanvasEventProgram.Effect>> batches;
        Holder(List<List<CanvasEventProgram.Effect>> batches){super(HolderType.PLAYER,"same-player");this.batches=batches;}
        public ReversibleChange planMedia(List<CanvasEventProgram.Effect> effects,RuleEffectSource source){
            return new ReversibleChange(){public void apply(){batches.add(effects);}public void restore(){batches.remove(effects);}};
        }
    }
    @Test void freshHolderWrappersForOnePlayerFormOneCommittedBatch() {
        var batches=new ArrayList<List<CanvasEventProgram.Effect>>();var effects=new ArrayList<CanvasEventProgram.Effect>();
        for(String kind:List.of("audio","image")){
            String hash="a".repeat(64);var action=new CanvasMediaAction(kind,"reality:media/"+hash+".rfm",hash,"overlay",kind,1,false,0,0,100,100,1,"contain",5);
            effects.add(new CanvasEventProgram.Effect("media",VariableDomain.PLAYER,null,0,0,null,kind,null,null,null,null,null,null,null,action));
        }
        var engine=new CanvasEffectEngine();var plan=engine.planEffectsForSubjects(effects,subject->new Holder(batches),id->Optional.empty());
        assertTrue(batches.isEmpty());engine.apply(plan);assertEquals(List.of(effects),batches);engine.restore(plan);assertTrue(batches.isEmpty());
    }
}
