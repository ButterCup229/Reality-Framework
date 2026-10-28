package com.reality.common.creator.effect;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasEffectBatchTest {
    private static final VariableId X=VariableId.parse("test:x");
    @Test void equalWorldPlansApplyOnceButBothPlayersKeepTheirOwnOutputs(){
        var a=SimpleVariableHolder.player("a");var b=SimpleVariableHolder.player("b");
        var world=new SimpleVariableHolder(HolderType.WORLD,"world");
        for(var h:List.of(a,b,world))h.set(X,10);
        var batches=List.of(List.of(new CanvasEffectEngine.Write(a,X,10d,11d),new CanvasEffectEngine.Write(world,X,10d,13d)),
                List.of(new CanvasEffectEngine.Write(b,X,10d,12d),new CanvasEffectEngine.Write(world,X,10d,13d)));
        var merged=CanvasEffectBatch.merge(batches);assertEquals(3,merged.size());new CanvasEffectEngine().apply(merged);
        assertEquals(11,a.get(X));assertEquals(12,b.get(X));assertEquals(13,world.get(X));
    }
    @Test void worldDisagreementRejectsEverythingBeforeAnyWrite(){
        var a=SimpleVariableHolder.player("a");var world=new SimpleVariableHolder(HolderType.WORLD,"w");a.set(X,10);world.set(X,10);
        assertThrows(IllegalArgumentException.class,()->CanvasEffectBatch.merge(List.of(
                List.of(new CanvasEffectEngine.Write(a,X,10d,20d),new CanvasEffectEngine.Write(world,X,10d,13d)),
                List.of(new CanvasEffectEngine.Write(world,X,10d,14d)))));
        assertEquals(10,a.get(X));assertEquals(10,world.get(X));
    }
    @Test void siblingStatusSnapshotCannotRestoreModifiersOfARemovedBinding(){
        var world=SimpleVariableHolder.world();world.set(X,10);
        var status=new TemporaryModifier("test:focus",X.toString(),2,200);
        var statuses=new CanvasEffectEngine.Write(world,null,null,null,null,null,List.of(),List.of(status),true);
        assertThrows(IllegalArgumentException.class,()->CanvasEffectBatch.merge(List.of(
                List.of(new CanvasEffectEngine.Write(world,X,10d,null)),List.of(statuses))));
        assertEquals(10,world.get(X));
    }
}
