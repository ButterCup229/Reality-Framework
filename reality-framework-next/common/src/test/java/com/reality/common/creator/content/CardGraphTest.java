package com.reality.common.creator.content;

import com.reality.common.creator.editor.CreatorWorkspaceStore;
import com.reality.common.creator.graph.CardGraphEngine;

import com.reality.core.creator.graph.CardGraph;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.graph.CardGraph.*;
import com.reality.core.event.EventType;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.variable.*;
import com.reality.common.holder.DefinitionConstrainedVariableHolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CardGraphTest {
    @TempDir Path temp;
    final Map<VariableId,VariableDefinition> defs=new HashMap<>();
    VariableDefinition def(Subject subject) {
        var d=new VariableDefinition(VariableId.parse("test:"+subject.name().toLowerCase()),"X",VariableType.FLOAT,0,0,10,"",subject.domain,false,false);
        defs.put(d.id(),d);return d;
    }
    Node node(Kind kind,Subject subject,double number) {
        return new Node(UUID.randomUUID(),kind,subject,"test:"+subject.name().toLowerCase(),ComparisonOperator.GREATER_THAN,number,0,0);
    }
    CardGraph graph(List<Node> nodes,Edge... edges) { return new CardGraph(UUID.randomUUID(),"测试",EventType.ON_USE_COMPLETE,"*",true,nodes,List.of(edges)); }
    Optional<VariableDefinition> lookup(VariableId id){return Optional.ofNullable(defs.get(id));}
    @Test void readsThreeSubjectsAndWritesIndependentTargets() {
        var t=node(Kind.TRIGGER,Subject.PLAYER,0);var p=node(Kind.COMPARE,Subject.PLAYER,5);var w=node(Kind.COMPARE,Subject.WORLD,5);var i=node(Kind.COMPARE,Subject.ITEM,5);
        var all=node(Kind.ALL,Subject.PLAYER,0);var a=node(Kind.ADD,Subject.PLAYER,-1);var b=node(Kind.ADD,Subject.WORLD,-2);var c=node(Kind.ADD,Subject.ITEM,-3);
        var g=graph(List.of(t,p,w,i,all,a,b,c),new Edge(t.id(),p.id()),new Edge(t.id(),w.id()),new Edge(t.id(),i.id()),new Edge(p.id(),all.id()),new Edge(w.id(),all.id()),new Edge(i.id(),all.id()),new Edge(all.id(),a.id()),new Edge(all.id(),b.id()),new Edge(all.id(),c.id()));
        Map<Subject,VariableHolder> holders=new EnumMap<>(Subject.class);
        for(var s:List.of(Subject.PLAYER,Subject.WORLD,Subject.ITEM)) {var d=def(s);var h=new SimpleVariableHolder(s==Subject.PLAYER?HolderType.PLAYER:s==Subject.WORLD?HolderType.WORLD:HolderType.ITEM,s.name());h.set(d.id(),10);holders.put(s,h);}
        var engine=new CardGraphEngine();var plan=engine.plan(g,holders,this::lookup);
        assertEquals(3,plan.size());assertEquals(10,holders.get(Subject.PLAYER).get(def(Subject.PLAYER).id()));
        engine.apply(plan);assertEquals(9,holders.get(Subject.PLAYER).get(def(Subject.PLAYER).id()));assertEquals(8,holders.get(Subject.WORLD).get(def(Subject.WORLD).id()));assertEquals(7,holders.get(Subject.ITEM).get(def(Subject.ITEM).id()));
    }
    @Test void missingEffectTargetDoesNotPartiallyWrite() {
        var p=def(Subject.PLAYER);def(Subject.WORLD);var t=node(Kind.TRIGGER,Subject.PLAYER,0);var a=node(Kind.ADD,Subject.PLAYER,1);var b=node(Kind.ADD,Subject.WORLD,1);
        var h=new SimpleVariableHolder(HolderType.PLAYER,"p");h.set(p.id(),10);
        assertThrows(IllegalArgumentException.class,()->new CardGraphEngine().plan(graph(List.of(t,a,b),new Edge(t.id(),a.id()),new Edge(t.id(),b.id())),Map.of(Subject.PLAYER,h),this::lookup));assertEquals(10,h.get(p.id()));
    }
    @Test void missingConditionIsFalseNotZero() {
        def(Subject.PLAYER);var t=node(Kind.TRIGGER,Subject.PLAYER,0);var c=node(Kind.COMPARE,Subject.PLAYER,-1);var a=node(Kind.ADD,Subject.PLAYER,1);
        assertTrue(new CardGraphEngine().plan(graph(List.of(t,c,a),new Edge(t.id(),c.id()),new Edge(c.id(),a.id())),Map.of(),this::lookup).isEmpty());
    }
    @Test void rejectsCyclesAndDisconnectedAndWrongDomain() {
        def(Subject.PLAYER);var t=node(Kind.TRIGGER,Subject.PLAYER,0);var a=node(Kind.ADD,Subject.PLAYER,1);var b=node(Kind.ADD,Subject.PLAYER,2);
        assertThrows(IllegalArgumentException.class,()->graph(List.of(t,a,b),new Edge(t.id(),a.id()),new Edge(a.id(),b.id()),new Edge(b.id(),a.id())).validate(this::lookup));
        assertThrows(IllegalArgumentException.class,()->graph(List.of(t,a)).validate(this::lookup));
        var wrong=new Node(a.id(),Kind.ADD,Subject.WORLD,a.variable(),a.operator(),1,0,0);
        assertThrows(IllegalArgumentException.class,()->graph(List.of(t,wrong),new Edge(t.id(),wrong.id())).validate(this::lookup));
    }
    @Test void effectOrderUsesNodeOrderNotWireOrder() {
        var d=def(Subject.PLAYER);var t=node(Kind.TRIGGER,Subject.PLAYER,0);var a=node(Kind.SET,Subject.PLAYER,20);var b=node(Kind.ADD,Subject.PLAYER,2);
        var h=new SimpleVariableHolder(HolderType.PLAYER,"p");h.set(d.id(),10);
        var plan=new CardGraphEngine().plan(graph(List.of(t,a,b),new Edge(t.id(),b.id()),new Edge(t.id(),a.id())),Map.of(Subject.PLAYER,h),this::lookup);
        assertEquals(22,plan.getFirst().after());
    }
    @Test void rollbackAttemptsEvenFailingWrite() {
        var d=def(Subject.PLAYER);var first=new SimpleVariableHolder(HolderType.PLAYER,"a");first.set(d.id(),10);
        var failing=new SimpleVariableHolder(HolderType.PLAYER,"b") { @Override public double set(VariableId id,double v){if(v==99)throw new IllegalStateException("test");return super.set(id,v);} };failing.set(d.id(),10);
        assertThrows(IllegalStateException.class,()->new CardGraphEngine().apply(List.of(new CardGraphEngine.Write(first,d.id(),10.0,20),new CardGraphEngine.Write(failing,d.id(),10.0,99))));assertEquals(10,first.get(d.id()));
    }
    @Test void storeRoundTripConflictAndAutoScopeProtection() throws Exception {
        var d=def(Subject.PLAYER);var store=new CreatorWorkspaceStore(temp);var graph=CardGraph.create();
        store.replace(0,List.of(graph),Set.of(d.id().toString()),this::lookup);
        assertEquals(store.catalog(),new CreatorWorkspaceStore(temp).catalog());
        assertThrows(IllegalStateException.class,()->store.replace(0,List.of(),Set.of(),this::lookup));
        var world=def(Subject.WORLD);assertThrows(IllegalArgumentException.class,()->store.replace(1,List.of(),Set.of(world.id().toString()),this::lookup));assertEquals(1,store.catalog().revision());
    }
    @Test void corruptStoreIsNotOverwritten() throws Exception {
        Path file=temp.resolve("creator-workspace.json");Files.writeString(file,"{bad");assertThrows(java.io.IOException.class,()->new CreatorWorkspaceStore(temp));assertEquals("{bad",Files.readString(file));
    }
    @Test void holdersRejectWrongDomain() {
        var d=def(Subject.ITEM);var h=new DefinitionConstrainedVariableHolder(HolderType.PLAYER,"p",this::lookup,true);
        assertThrows(IllegalArgumentException.class,()->h.set(d.id(),1));assertTrue(h.snapshot().isEmpty());
    }
    @Test void conditionalGrantNeverResetsExistingValuesAndRollbackRestoresAbsence() {
        var d=def(Subject.PLAYER);var t=node(Kind.TRIGGER,Subject.PLAYER,0);var missing=node(Kind.NOT_HAS,Subject.PLAYER,0);var grant=node(Kind.GRANT,Subject.PLAYER,999);
        var g=graph(List.of(t,missing,grant),new Edge(t.id(),missing.id()),new Edge(missing.id(),grant.id()));
        var h=new SimpleVariableHolder(HolderType.PLAYER,"p");var engine=new CardGraphEngine();
        var first=engine.plan(g,Map.of(Subject.PLAYER,h),this::lookup);assertNull(first.getFirst().before());engine.apply(first);assertEquals(10,h.get(d.id()));
        h.set(d.id(),37);assertTrue(engine.plan(g,Map.of(Subject.PLAYER,h),this::lookup).isEmpty());assertEquals(37,h.get(d.id()));
        var direct=graph(List.of(t,grant),new Edge(t.id(),grant.id()));assertTrue(engine.plan(direct,Map.of(Subject.PLAYER,h),this::lookup).isEmpty());
        h.removeExplicit(d.id());var bad=new SimpleVariableHolder(HolderType.WORLD,"bad"){@Override public double set(VariableId id,double value){throw new IllegalStateException("failure");}};
        List<CardGraphEngine.Write> writes=new ArrayList<>(engine.plan(direct,Map.of(Subject.PLAYER,h),this::lookup));writes.add(new CardGraphEngine.Write(bad,d.id(),0.0,2));
        assertThrows(IllegalStateException.class,()->engine.apply(writes));assertFalse(h.has(d.id()));
    }
    @Test void grantThenModifyIsSupportedAndZeroCountsAsOwned() {
        var d=def(Subject.PLAYER);var t=node(Kind.TRIGGER,Subject.PLAYER,0);var grant=node(Kind.GRANT,Subject.PLAYER,0);var add=node(Kind.ADD,Subject.PLAYER,-3);
        var h=new SimpleVariableHolder(HolderType.PLAYER,"p");var engine=new CardGraphEngine();var g=graph(List.of(t,grant,add),new Edge(t.id(),grant.id()),new Edge(grant.id(),add.id()));
        engine.apply(engine.plan(g,Map.of(Subject.PLAYER,h),this::lookup));assertEquals(7,h.get(d.id()));
        h.set(d.id(),0);engine.apply(engine.plan(g,Map.of(Subject.PLAYER,h),this::lookup));assertEquals(-3,h.get(d.id()));
    }
    @Test void outputComputesFromMultipleSourcesAndUsesSnapshotNotEarlierWrites(){
        var p=def(Subject.PLAYER);var w=def(Subject.WORLD);var i=def(Subject.ITEM);
        var player=new SimpleVariableHolder(HolderType.PLAYER,"p");player.set(p.id(),10);var world=new SimpleVariableHolder(HolderType.WORLD,"w");world.set(w.id(),3);var item=new SimpleVariableHolder(HolderType.ITEM,"i");item.set(i.id(),2);
        var t=node(Kind.TRIGGER,Subject.PLAYER,0);var a=node(Kind.SET,Subject.PLAYER,99);
        var b=node(Kind.SET,Subject.WORLD,0).withInputs(null,StudioDataInput.calculate(StudioDataInput.Kind.ADD,StudioDataInput.variable(VariableDomain.PLAYER,p.id().toString()),StudioDataInput.calculate(StudioDataInput.Kind.MULTIPLY,StudioDataInput.variable(VariableDomain.WORLD,w.id().toString()),StudioDataInput.variable(VariableDomain.ITEM,i.id().toString()))));
        var g=graph(List.of(t,a,b),new Edge(t.id(),a.id()),new Edge(a.id(),b.id()));var engine=new CardGraphEngine();engine.apply(engine.plan(g,Map.of(Subject.PLAYER,player,Subject.WORLD,world,Subject.ITEM,item),this::lookup));
        assertEquals(99,player.get(p.id()));assertEquals(16,world.get(w.id()));
    }
    @Test void comparisonCanReadNativeOnLeftAndCalculatedCustomOnRight(){
        var p=def(Subject.PLAYER);var holder=new SimpleVariableHolder(HolderType.PLAYER,"p");holder.set(p.id(),3);
        var t=node(Kind.TRIGGER,Subject.PLAYER,0);var c=node(Kind.COMPARE,Subject.PLAYER,0).withInputs(StudioDataInput.builtin(VariableDomain.PLAYER,"health"),StudioDataInput.calculate(StudioDataInput.Kind.MULTIPLY,StudioDataInput.variable(VariableDomain.PLAYER,p.id().toString()),StudioDataInput.constant(2)));
        var effect=node(Kind.ADD,Subject.PLAYER,1);var g=graph(List.of(t,c,effect),new Edge(t.id(),c.id()),new Edge(c.id(),effect.id()));
        var nativeContext=new StudioDataInput.Context(){public boolean available(VariableDomain d){return d==VariableDomain.PLAYER;}public OptionalDouble variable(VariableDomain d,VariableId id){throw new AssertionError("custom values must use snapshot");}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.of(7);}};
        assertEquals(4,new CardGraphEngine().plan(g,Map.of(Subject.PLAYER,holder),this::lookup,nativeContext).getFirst().after());
    }
    @Test void invalidComputedOutputFailsBeforeAnyWrite(){
        var d=def(Subject.PLAYER);var holder=new SimpleVariableHolder(HolderType.PLAYER,"p");holder.set(d.id(),3);var t=node(Kind.TRIGGER,Subject.PLAYER,0);var a=node(Kind.ADD,Subject.PLAYER,1);var b=node(Kind.ADD,Subject.PLAYER,0).withInputs(null,StudioDataInput.calculate(StudioDataInput.Kind.DIVIDE,StudioDataInput.constant(1),StudioDataInput.constant(0)));
        var g=graph(List.of(t,a,b),new Edge(t.id(),a.id()),new Edge(a.id(),b.id()));assertThrows(IllegalArgumentException.class,()->new CardGraphEngine().plan(g,Map.of(Subject.PLAYER,holder),this::lookup));assertEquals(3,holder.get(d.id()));
    }
    @Test void copiedAndMovedNodeKeepsExpressions(){var n=node(Kind.ADD,Subject.PLAYER,0).withInputs(null,StudioDataInput.variable(VariableDomain.WORLD,"test:world"));assertEquals(n.rhs(),n.moved(12,18).rhs());}
    @Test void v1WorkspaceMigrationBacksUpExactOriginal() throws Exception {
        String before="{\"format\":1,\"revision\":0,\"graphs\":[],\"automaticPlayers\":[]}";Files.writeString(temp.resolve("creator-workspace.json"),before);var store=new CreatorWorkspaceStore(temp);assertEquals(before,Files.readString(temp.resolve("creator-workspace.json")));store.replace(0,List.of(CardGraph.create()),Set.of(),this::lookup);
        try(var files=Files.list(temp)){var backups=files.filter(p->p.getFileName().toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(before,Files.readString(backups.getFirst()));}assertEquals(2,store.catalog().format());
    }
}
