package com.reality.common.creator.trigger;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasChangeSubscriptionsTest {
    private static final VariableId X=VariableId.parse("test:x"),Y=VariableId.parse("test:y");
    private static VariableChangeJournal.Change change(HolderType type,String holder,VariableId variable){return new VariableChangeJournal.Change(new VariableChangeJournal.Key(type,holder,variable),0d,1d);}
    @Test void exactHolderAndDomainAreNeverBorrowedFromAnotherPlayerOrItem(){
        var index=new CanvasChangeSubscriptions<String>();
        index.put("a",List.of(new CanvasChangeSubscriptions.Key(HolderType.ITEM,"one",X),new CanvasChangeSubscriptions.Key(HolderType.PLAYER,"alice",Y)));
        index.put("b",List.of(new CanvasChangeSubscriptions.Key(HolderType.ITEM,"two",X)));
        assertEquals(Set.of("a"),index.matching(List.of(change(HolderType.ITEM,"one",X))));
        assertTrue(index.matching(List.of(change(HolderType.ITEM,"one",Y),change(HolderType.PLAYER,"bob",Y))).isEmpty());
        assertEquals(Set.of("a"),index.matching(List.of(change(HolderType.PLAYER,"alice",Y),change(HolderType.ITEM,"one",X))));
    }
    @Test void wildcardReplaceAndRemovalLeaveNoOldSubscriptions(){
        var index=new CanvasChangeSubscriptions<String>();index.put("a",List.of(new CanvasChangeSubscriptions.Key(HolderType.WORLD,null,null)));
        assertEquals(Set.of("a"),index.matching(List.of(change(HolderType.WORLD,"world",Y))));
        index.put("a",List.of(new CanvasChangeSubscriptions.Key(HolderType.PLAYER,"bob",null)));
        assertTrue(index.matching(List.of(change(HolderType.WORLD,"world",Y))).isEmpty());assertEquals(Set.of("a"),index.matching(List.of(change(HolderType.PLAYER,"bob",X))));
        index.remove("a");assertTrue(index.isEmpty());assertTrue(index.matching(List.of(change(HolderType.PLAYER,"bob",X))).isEmpty());
    }
    @Test void manyUnrelatedSubscriptionsStayIsolatedAndEmptyWatchIsInert(){
        var index=new CanvasChangeSubscriptions<Integer>();for(int i=0;i<10_000;i++)index.put(i,List.of(new CanvasChangeSubscriptions.Key(HolderType.ITEM,"item-"+i,X)));
        index.put(-1,List.of());for(int i=0;i<100;i++)assertEquals(Set.of(678),index.matching(List.of(change(HolderType.ITEM,"item-678",X))));
        assertEquals(10_000,index.size());index.clear();assertTrue(index.subscribers().isEmpty());
    }
}
