package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalCanvasCompilerTest;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class TemporaryGrantTest {
    final VariableId id=VariableId.parse("temp:score");final UUID owner=UUID.randomUUID();final CanvasEffectEngine engine=new CanvasEffectEngine();
    void run(VariableHolder holder,String operation,String source){
        var base=ItemBlueprint.create();var effect=new CanvasEventProgram.Effect(operation,VariableDomain.PLAYER,id.toString(),5,0,source);
        var program=new CanvasEventProgram(owner,EventType.ON_EAT_COMPLETE,List.of(new CanvasEventProgram.Node(List.of(),true,0,effect,List.of())));
        var item=new ItemBlueprint(base.id(),base.name(),base.appearance(),"",base.capabilities(),List.of(),Map.of(),Map.of(),null,List.of(program));
        var definition=new VariableDefinition(id,"临时数值",VariableType.FLOAT,0,1,0,"",VariableDomain.PLAYER,false,false);
        var context=new ExternalCanvasCompilerTest.Context();engine.apply(engine.plan(item,owner,EventType.ON_EAT_COMPLETE,context,Map.of(VariableDomain.PLAYER,holder),key->Optional.of(definition)));
    }
    @Test void onlyCreatingSourceCanRevokeAndExistingValuesStay(){var holder=SimpleVariableHolder.player("p");
        run(holder,"grant","A");assertEquals("A",holder.grantSource(id));run(holder,"grant","B");run(holder,"revoke","B");assertTrue(holder.has(id));
        holder.set(id,20);run(holder,"revoke","A");assertFalse(holder.has(id));assertNull(holder.grantSource(id));
        holder.set(id,8);run(holder,"grant","A");run(holder,"revoke","A");assertEquals(8,holder.get(id));assertNull(holder.grantSource(id));
    }
    @Test void manualRemovalClearsOwnershipBeforeUnrelatedRegrant(){var holder=SimpleVariableHolder.player("p");run(holder,"grant","A");holder.removeExplicit(id);holder.set(id,50);run(holder,"revoke","A");assertEquals(50,holder.get(id));}
    @Test void failureRollsBackBothValueAndProvenance(){var holder=SimpleVariableHolder.player("p");run(holder,"grant","A");var failing=new SimpleVariableHolder(HolderType.WORLD,"w"){@Override public double set(VariableId id,double v){throw new IllegalStateException("fail");}};
        assertThrows(IllegalStateException.class,()->engine.apply(List.of(new CanvasEffectEngine.Write(holder,id,5d,null,"A",null),new CanvasEffectEngine.Write(failing,id,null,1d))));assertEquals(5,holder.get(id));assertEquals("A",holder.grantSource(id));}
}
