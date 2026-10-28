package com.reality.common.creator.effect;

import com.reality.common.creator.media.PlayerMediaTarget;
import com.reality.common.creator.player.PlayerRecipientSource;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.player.CanvasPlayerRecipients;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasEffectRecipientsTest {
    static final VariableId X=VariableId.parse("test:x");
    static class Player extends SimpleVariableHolder {
        final String name;
        Player(String name){super(HolderType.PLAYER,UUID.randomUUID().toString());this.name=name;set(X,20);}
        @Override public String playerName(){return name;}
    }
    static class World extends SimpleVariableHolder implements PlayerRecipientSource {
        final List<VariableHolder> players;int lookups;
        World(VariableHolder...players){super(HolderType.WORLD,"world");this.players=List.of(players);}
        public List<VariableHolder> onlineEffectPlayers(){lookups++;return players;}
    }
    final Player a=new Player("Alice"),b=new Player("Bob"),c=new Player("Carol");
    final World world=new World(a,b,c,b);
    final CanvasEffectEngine engine=new CanvasEffectEngine();
    final CanvasEffectEngine.Holders holders=s->s.domain()==VariableDomain.WORLD?world:s.role()==StudioDataInput.Role.TARGET?b:a;
    static CanvasEventProgram.Effect effect(String card,String mode,List<String> names,List<String> excluded){return new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,X.toString(),-1,0,null,card).withRecipients(new CanvasPlayerRecipients(mode,names,excluded));}
    void apply(CanvasEventProgram.Effect...effects){engine.apply(engine.planEffectsForSubjects(List.of(effects),holders,id->Optional.of(new VariableDefinition(id,"X",VariableType.FLOAT,0,0,0,"",VariableDomain.PLAYER,false,false))));}
    @Test void namedPlayerAliasesDoNotDoubleApplyOrBorrowActor(){apply(effect("one","named",List.of("BOB",b.holderId()),List.of()));assertEquals(20,a.get(X));assertEquals(19,b.get(X));assertEquals(20,c.get(X));}
    @Test void allIncludesActorButBlacklistWinsAndDistinctEffectsStayIndependent(){
        apply(effect("all","all",List.of(),List.of("Bob")),effect("named","named",List.of("Bob"),List.of()));
        assertEquals(19,a.get(X));assertEquals(19,b.get(X));assertEquals(19,c.get(X));assertEquals(1,world.lookups);
    }
    @Test void noMatchesAndAllExcludedNeverFallBackToActor(){
        apply(effect("offline","named",List.of("Offline"),List.of()),effect("excluded","all",List.of(),List.of("alice","bob","carol")));
        for(var p:List.of(a,b,c))assertEquals(20,p.get(X));
    }
    @Test void existingEventTargetCanBeExcludedAndDoesNotBecomeActor(){
        var e=new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,X.toString(),-1,0,null,"event",StudioDataInput.Role.TARGET);
        apply(e.withRecipients(new CanvasPlayerRecipients("event",List.of(),List.of("bob"))));assertEquals(20,b.get(X));
        apply(e.withRecipients(new CanvasPlayerRecipients("event",List.of(),List.of("alice"))));assertEquals(19,b.get(X));assertEquals(20,a.get(X));assertEquals(0,world.lookups);
    }
    @Test void repeatedOutputFromParallelBranchesExecutesOncePerRecipient(){var e=effect("same","all",List.of(),List.of());apply(e,e);for(var p:List.of(a,b,c))assertEquals(19,p.get(X));}
    @Test void invalidRecipientValueAbortsWholePlan(){c.removeExplicit(X);assertThrows(IllegalArgumentException.class,()->apply(effect("all","all",List.of(),List.of())));assertEquals(20,a.get(X));assertEquals(20,b.get(X));}
    @Test void sameCardWithDifferentRecipientsIsRejected(){assertThrows(IllegalArgumentException.class,()->apply(effect("same","all",List.of(),List.of()),effect("same","named",List.of("Bob"),List.of())));}
    static class PresentedPlayer extends Player implements PlayerMediaTarget,NativeStatusTarget {
        RuleEffectSource mediaSource,statusSource;VariableHolder statusActor;int mediaApplied,statusApplied;
        PresentedPlayer(String name){super(name);}
        public ReversibleChange planMedia(List<CanvasEventProgram.Effect> effects,RuleEffectSource source){mediaSource=source;return new ReversibleChange(){public void apply(){mediaApplied++;}public void restore(){mediaApplied--;}};}
        public Change planNativeStatus(List<CanvasEventProgram.NativeStatus> statuses){throw new AssertionError("must retain actor and source");}
        public Change planNativeStatus(List<CanvasEventProgram.NativeStatus> statuses,VariableHolder actor,RuleEffectSource source){statusActor=actor;statusSource=source;return new Change(){public void apply(){statusApplied++;}public void restore(){statusApplied--;}};}
    }
    @Test void statusAndMediaRetainOriginalActorAndUnloadSourceForOtherPlayers(){
        var other=new PresentedPlayer("Bob");var directory=new World(a,other);var source=new RuleEffectSource(UUID.randomUUID(),7);
        var runtime=new CanvasEffectEngine.Holders(){public VariableHolder resolve(StudioDataInput.Subject s){return s.domain()==VariableDomain.WORLD?directory:a;}public RuleEffectSource statusSource(){return source;}};
        var toBob=new CanvasPlayerRecipients("named",List.of("Bob"),List.of());
        var status=new CanvasEventProgram.Effect("status",VariableDomain.PLAYER,null,0,0,null,"status",null,null,new CanvasEventProgram.NativeStatus("minecraft:strength",100,1,true)).withRecipients(toBob);
        String hash="a".repeat(64);var action=new CanvasMediaAction("image","reality:media/"+hash+".rfm",hash,"overlay","image",1,false,0,0,100,100,1,"contain",5);
        var media=new CanvasEventProgram.Effect("media",VariableDomain.PLAYER,null,0,0,null,"media",null,null,null,null,null,null,null,action).withRecipients(toBob);
        var plan=engine.planEffectsForSubjects(List.of(status,media),runtime,id->Optional.empty());
        assertSame(a,other.statusActor);assertEquals(source,other.statusSource);assertEquals(source,other.mediaSource);assertEquals(0,other.mediaApplied);
        engine.apply(plan);assertEquals(1,other.statusApplied);assertEquals(1,other.mediaApplied);engine.restore(plan);assertEquals(0,other.statusApplied);assertEquals(0,other.mediaApplied);
    }
}
