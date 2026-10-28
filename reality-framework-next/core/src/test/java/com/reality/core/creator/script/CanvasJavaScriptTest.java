package com.reality.core.creator.script;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasJavaScriptTest {
    private static final StudioDataInput.Context CONTEXT=new StudioDataInput.Context(){public boolean available(VariableDomain d){return true;}public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(1);}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}};
    static CanvasJavaScript script(){return new CanvasJavaScript(UUID.randomUUID(),"actor.add('player.energy', -1);",Map.of("actor",new CanvasJavaScript.Access(Map.of("player.energy",new CanvasJavaScript.Binding("player:energy",VariableDomain.PLAYER)),Set.of("player.energy"),Set.of("player.energy"),Set.of(),Set.of())));}
    @Test void preservesSourceAndExplicitIndependentAuthority(){var script=script();assertEquals("actor.add('player.energy', -1);",script.source());assertEquals("player:energy",script.permissions("actor").variables().get("player.energy").canonicalId());assertEquals(CanvasJavaScript.Access.NONE,script.permissions("world"));var readOnly=new CanvasJavaScript.Access(script.permissions("actor").variables(),Set.of("player.energy"),Set.of(),Set.of(),Set.of());assertTrue(readOnly.write().isEmpty());}
    @Test void noUndeclaredMappingDomainConfusionOrNativeWorldStatus(){assertThrows(IllegalArgumentException.class,()->new CanvasJavaScript.Access(Map.of(),Set.of("x"),Set.of(),Set.of(),Set.of()));assertThrows(IllegalArgumentException.class,()->new CanvasJavaScript(UUID.randomUUID(),"1",Map.of("world",script().permissions("actor"))));assertThrows(IllegalArgumentException.class,()->new CanvasJavaScript(UUID.randomUUID(),"1",Map.of("world",new CanvasJavaScript.Access(Map.of(),Set.of(),Set.of(),Set.of("minecraft:speed"),Set.of()))));}
    @Test void pureEvaluationReturnsBothOutputsAndOldEntryFailsBeforeAnyWrites(){
        var script=script();var effect=new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,"player:energy",2,0);
        var program=new CanvasEventProgram(UUID.randomUUID(),EventType.ON_EAT_COMPLETE,List.of(
            new CanvasEventProgram.Node(List.of(),true,7,null,List.of(new CanvasItemProgram.Edge(1,true),new CanvasItemProgram.Edge(2,true)),null,true),
            new CanvasEventProgram.Node(List.of(),true,0,effect,List.of()),
            new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,false,script)));
        var result=program.evaluatePlan(CONTEXT);assertEquals(1,result.effects().size());assertEquals(7,result.effects().getFirst().priority());assertEquals(List.of(new CanvasEventProgram.ScriptCall(script,7)),result.scripts());assertThrows(IllegalStateException.class,()->program.evaluate(CONTEXT));
    }
    @Test void unreachableScriptDoesNotExecuteAndLegacySignatureIsStable(){
        var gate=new CanvasEventProgram.Node(List.of(new CanvasItemProgram.Test(StudioDataInput.constant(0),">",StudioDataInput.constant(1))),true,0,null,List.of(new CanvasItemProgram.Edge(1,true)),null,true);
        var program=new CanvasEventProgram(UUID.randomUUID(),EventType.ON_EAT_COMPLETE,List.of(gate,new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,false,script())));assertTrue(program.evaluate(CONTEXT).isEmpty());assertFalse(gate.toString().contains("script="));
    }
    @Test void codeCannotHaveAnEffectOrSuccessor(){assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram.Node(List.of(),true,0,null,List.of(new CanvasItemProgram.Edge(1,true)),null,false,script()));}
    @Test void fanInCallsScriptOnceAtWinningPriorityAndDuplicatesAreRejected(){var script=script();var code=new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,false,script);var program=new CanvasEventProgram(UUID.randomUUID(),EventType.ON_EAT_COMPLETE,List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(new CanvasItemProgram.Edge(1,true),new CanvasItemProgram.Edge(2,true)),null,true),new CanvasEventProgram.Node(List.of(),true,4,null,List.of(new CanvasItemProgram.Edge(3,true))),new CanvasEventProgram.Node(List.of(),true,11,null,List.of(new CanvasItemProgram.Edge(3,true))),code));assertEquals(List.of(new CanvasEventProgram.ScriptCall(script,11)),program.evaluatePlan(CONTEXT).scripts());assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram(UUID.randomUUID(),EventType.ON_EAT_COMPLETE,List.of(code,code)));}
    @Test void unreachableCodeStillAllowsStaticSibling(){var effect=new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,"player:energy",2,0);var program=new CanvasEventProgram(UUID.randomUUID(),EventType.ON_EAT_COMPLETE,List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(new CanvasItemProgram.Edge(1,true),new CanvasItemProgram.Edge(2,true)),null,true),new CanvasEventProgram.Node(List.of(),true,0,effect,List.of()),new CanvasEventProgram.Node(List.of(new CanvasItemProgram.Test(StudioDataInput.constant(0),">",StudioDataInput.constant(1))),true,0,null,List.of(new CanvasItemProgram.Edge(3,true))),new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,false,script())));assertEquals(1,program.evaluatePlan(CONTEXT).effects().size());assertTrue(program.evaluatePlan(CONTEXT).scripts().isEmpty());assertEquals(1,program.evaluate(CONTEXT).size());}
}
