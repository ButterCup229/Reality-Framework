package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingMultiSelectionTest {
    @Test void actualSavedSubspaceGraphActivatesBothLargeAndShipCards()throws Exception{
        try(var stream=getClass().getResourceAsStream("/building/multi-card-saved-config.json")){
            assertNotNull(stream);var c=new com.google.gson.Gson().fromJson(new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8),BuildingScene.Config.class);
            assertEquals(List.of("13b3b4e6-eab9-482e-9d45-256151f83ace","a8efc4ce-5fa8-460b-b6bd-93defb4d6359"),c.selectAll((domain,key)->OptionalDouble.of(domain.equals("player")?1:0)));
            assertEquals(List.of("base"),c.selectAll((domain,key)->OptionalDouble.of(0)));
        }
    }
    private static final String A="00000000-0000-0000-0000-000000000001",B="00000000-0000-0000-0000-000000000002",C="00000000-0000-0000-0000-000000000003",CHECK="00000000-0000-0000-0000-000000000004";
    private static final BuildingScene.Box BOX=box(0,31),SMALL=box(4,7);
    private static BuildingScene.Box box(int min,int max){return new BuildingScene.Box(new BuildingScene.Pos(min,64,0),new BuildingScene.Pos(max,64,0));}
    private static BuildingScene.Phase phase(String id,int priority,BuildingScene.Box box,boolean empty){return new BuildingScene.Phase(id,id,priority,"all",List.of(),box,empty);}
    private static BuildingScene.Link link(String from,String to){return new BuildingScene.Link(UUID.randomUUID().toString(),from,to);}
    private static BuildingScene.Check check(String id){return new BuildingScene.Check(id,"检查",10,"all",List.of(new BuildingScene.Condition("player","qa:active",">=",1)));}
    private static BuildingScene.Config config(List<BuildingScene.Phase> phases,List<BuildingScene.Check> checks,List<BuildingScene.Link> links){return new BuildingScene.Config(UUID.randomUUID().toString(),"双卡","minecraft:overworld",BOX,-2000,phases,new BuildingScene.Flow(checks,links),true);}
    private static BuildingScene.Config siblings(boolean empty){return config(List.of(phase(A,10,BOX,empty),phase(B,20,SMALL,empty)),List.of(check(CHECK)),List.of(link("root",CHECK),link(CHECK,A),link(CHECK,B)));}
    @Test void siblingsAreBothSelectedByCardPriorityAndPlayerConditions(){
        var c=siblings(true);assertEquals(List.of(B,A),c.selectAll((s,k)->OptionalDouble.of(1)));
        assertEquals(List.of("base"),c.selectAll((s,k)->OptionalDouble.of(0)));
        assertEquals(List.of(B,A),c.selectAll((s,k)->OptionalDouble.of(2)),"another viewer cannot mutate selection");
    }
    @Test void deeperResultReplacesOnlyItsAncestorsAndDeduplicatesMerges(){
        var c=config(List.of(phase(A,10,BOX,true),phase(B,10,SMALL,true),phase(C,10,SMALL,true)),List.of(check(CHECK)),List.of(link("root",CHECK),link(CHECK,A),link(CHECK,B),link(A,C),link(B,C)));
        assertEquals(List.of(C),c.selectAll((s,k)->OptionalDouble.of(1)));
        var sibling=config(c.phases(),c.flow().checks(),List.of(link("root",CHECK),link(CHECK,A),link(CHECK,B),link(A,C)));
        assertEquals(List.of(C,B),sibling.selectAll((s,k)->OptionalDouble.of(1)));
    }
    @Test void failedAndEmptyChecksNeverActivateUnconnectedCards(){
        var c=config(List.of(phase(A,10,BOX,true),phase(B,999,SMALL,true)),List.of(new BuildingScene.Check(CHECK,"空",10,"all",List.of())),List.of(link("root",CHECK),link(CHECK,A)));
        assertEquals(List.of("base"),c.selectAll((s,k)->OptionalDouble.of(100)));
    }
    @Test void branchPriorityBreaksCardTiesAndIdBreaksRemainingTies(){
        String other=UUID.randomUUID().toString();var c=config(List.of(phase(A,10,BOX,true),phase(B,10,SMALL,true)),List.of(check(CHECK),new BuildingScene.Check(other,"优先",20,"all",check(CHECK).conditions())),List.of(link("root",CHECK),link(CHECK,A),link("root",other),link(other,B)));
        assertEquals(List.of(B,A),c.selectAll((s,k)->OptionalDouble.of(1)));
        c=config(c.phases(),List.of(check(CHECK)),List.of(link("root",CHECK),link(CHECK,B),link(CHECK,A)));
        assertEquals(List.of(A,B),c.selectAll((s,k)->OptionalDouble.of(1)));
    }
    @Test void singleResultsKeepExistingEntryAndNoMatchBehavior(){
        var c=config(List.of(phase(A,10,BOX,true)),List.of(check(CHECK)),List.of(link(A,CHECK),link(CHECK,"root")));
        assertEquals(List.of(A),c.selectAll((s,k)->OptionalDouble.of(0)));assertEquals(List.of("base"),c.selectAll((s,k)->OptionalDouble.of(1)));
    }
    @Test void resultProjectionDoesNotSmuggleEntryOutsideItsOwnRange(){
        for(boolean empty:List.of(false,true)){
            var c=siblings(empty);var r=BuildingScene.Recording.empty(c).edit("base",new BuildingScene.Pos(12,64,0),"minecraft:air","minecraft:diamond_block").edit(A,new BuildingScene.Pos(12,64,0),"minecraft:air","minecraft:glass").edit(B,new BuildingScene.Pos(5,64,0),"minecraft:air","minecraft:gold_block");
            var lookup=r.cardLookup(B);assertNull(lookup.apply(new BuildingScene.Pos(12,64,0)));
            var out=new HashMap<BuildingScene.Pos,BuildingScene.Cell>();var sections=List.of(new BuildingScene.Pos(0,4,0),new BuildingScene.Pos(1,4,0));
            for(var slice:r.cardProjectionSlices(B,sections).values())slice.visit(out::put);
            for(int x=-1;x<=32;x++){var p=new BuildingScene.Pos(x,64,0);assertEquals(lookup.apply(p),out.get(p),"coordinate "+x+", blank="+empty);}
            assertEquals(empty?4:1,out.size());
        }
    }
    @Test void prioritiesAndIndependentResultsSurviveDiskRoundTrip(@TempDir Path path)throws Exception{
        var c=siblings(true);try(var store=new BuildingSceneStore(path)){var row=store.save(BuildingScene.Recording.empty(c),0);store.publish(c.id(),row.revision());}
        try(var store=new BuildingSceneStore(path)){assertEquals(List.of(B,A),store.get(c.id()).published().config().selectAll((s,k)->OptionalDouble.of(1)));}
    }
    @Test void legacyConditionsAlsoAllowMultipleMatches(){
        var c=siblings(false);var phases=c.phases().stream().map(p->new BuildingScene.Phase(p.id(),p.name(),p.priority(),"all",check(CHECK).conditions(),p.box(),p.empty())).toList();
        c=new BuildingScene.Config(c.id(),c.name(),c.dimension(),c.box(),c.priority(),phases);
        assertEquals(List.of(B,A),c.selectAll((s,k)->OptionalDouble.of(1)));assertEquals(List.of("base"),c.selectAll((s,k)->OptionalDouble.of(0)));
    }
}
