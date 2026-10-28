package com.reality.common.creator.player;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.player.CanvasPlayerDisplayAction;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlayerDisplayEffectTransactionTest {
    private static final VariableId X=VariableId.parse("test:x");
    static class Holder extends SimpleVariableHolder implements PlayerDisplayTarget {
        int pulses;boolean fail;
        Holder(String id){super(HolderType.PLAYER,id);set(X,10);}
        public ReversibleChange planPlayerDisplays(List<CanvasEventProgram.Effect> effects){int before=pulses;return new ReversibleChange(){public void apply(){pulses++;if(fail)throw new IllegalStateException("native failure");}public void restore(){pulses=before;}};}
    }
    private CanvasEventProgram.Effect display(){return new CanvasEventProgram.Effect("player_display",VariableDomain.PLAYER,null,0,0,null,"display",null,null,null,null,null,new CanvasPlayerDisplayAction(UUID.randomUUID(),"display",new CanvasPlayerView.Display("glow",null,"",true,0xff0000,"loaded",32,false),20));}
    @Test void sharedTransactionRollsBackPlayerValuesAndCommittedDisplayTogether(){
        var h=new Holder("a");var engine=new CanvasEffectEngine();var effects=List.of(new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,X.toString(),2,0),display());
        var definitions=new VariableDefinition(X,"X",VariableType.FLOAT,0,0,0,"",VariableDomain.PLAYER,false,false);
        var plan=engine.planEffects(effects,Map.of(VariableDomain.PLAYER,h),id->Optional.of(definitions));assertEquals(0,h.pulses);assertEquals(10,h.get(X));
        h.fail=true;assertThrows(IllegalStateException.class,()->engine.apply(plan));assertEquals(0,h.pulses);assertEquals(10,h.get(X));
        h.fail=false;engine.apply(plan);assertEquals(1,h.pulses);assertEquals(12,h.get(X));engine.restore(plan);assertEquals(0,h.pulses);assertEquals(10,h.get(X));
    }
    @Test void absentPlayerOrBadOrdinaryOutputCannotCommitDisplay(){
        var h=new Holder("a");h.removeExplicit(X);var engine=new CanvasEffectEngine();
        assertThrows(IllegalArgumentException.class,()->engine.planEffects(List.of(display()),Map.of(VariableDomain.PLAYER,SimpleVariableHolder.player("not-runtime")),id->Optional.empty()));
        assertThrows(IllegalArgumentException.class,()->engine.planEffects(List.of(display(),new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,X.toString(),1,0)),Map.of(VariableDomain.PLAYER,h),id->Optional.empty()));assertEquals(0,h.pulses);
    }
}
