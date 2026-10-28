package com.reality.common.creator.script;

import com.reality.common.creator.authoring.ExternalCanvasCompilerTest;
import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalJavaScriptCompilerTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.trigger.CanvasSustainedStateTest;
import com.reality.core.creator.trigger.CanvasEventProgram;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasScriptSustainedStateTest {
    static CanvasEventProgram program(){
        var d=CanvasSustainedStateTest.document();var b=ExternalDirectTriggerTest.board(d);
        var code=ExternalJavaScriptCompilerTest.code(ExternalJavaScriptCompilerTest.document()).deepCopy();
        code.addProperty("published","actor.status('minecraft:speed', 1, 100);");b.getAsJsonArray("nodes").add(code);ExternalDirectTriggerTest.edge(b,"check","code","yes");
        return ExternalRuleCompiler.compile(d,"daily").rule().eventPrograms().getFirst();
    }
    @Test void unchangedInputsRenewWithoutRerunningCode(){
        var p=program();var state=new CanvasScriptSustainedState(p);var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);
        var proposal=state.sample(c,true,0,0);assertNotNull(proposal);assertEquals(1,proposal.evaluation().scripts().size());
        state.resolve(proposal.token(),proposal.evaluation().effects(),0);assertTrue(state.due(0));state.renewed(0);
        for(int i=1;i<1000;i++){assertNull(state.sample(c,true,i,i));if(state.due(i))state.renewed(i);}
        assertEquals(1,state.evaluations());assertEquals(1,state.current().size());
    }
    @Test void changedGateInvalidatesPendingResultsAndStopsOnlyFutureRenewals(){
        var state=new CanvasScriptSustainedState(program());var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);
        var old=state.sample(c,true,0,0);c.values.put("rule:score",30d);state.observe(c,true,1,1);assertFalse(state.current(old.token()));
        assertThrows(IllegalStateException.class,()->state.resolve(old.token(),old.evaluation().effects(),1));assertTrue(state.current().isEmpty());
        var closed=state.sample(c,true,2,2);assertTrue(closed.evaluation().scripts().isEmpty());state.resolve(closed.token(),List.of(),2);assertFalse(state.due(100));
        c.values.put("rule:score",10d);assertNotNull(state.sample(c,true,101,101));
    }
    @Test void retryIsBoundedAndBaseWritesOrClearNeverBecomeCachedRenewals(){
        var state=new CanvasScriptSustainedState(program());var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);
        var p=state.sample(c,true,0,0);state.failed(p.token(),0);assertNull(state.sample(c,true,19,19));assertNotNull(state.sample(c,true,20,20));
        var add=new CanvasEventProgram.Effect("add",com.reality.core.variable.VariableDomain.PLAYER,"rule:score",1,1);
        assertThrows(IllegalArgumentException.class,()->CanvasScriptSustainedState.validate(List.of(add)));
        state.observe(c,false,21,21);assertNull(state.sample(c,false,22,22));assertTrue(state.current().isEmpty());
    }
}
