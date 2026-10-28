package com.reality.common.creator.building;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSceneTest {
    @Test void slicedProjectionMatchesCoordinateAndMapReference(){
        for(boolean empty:List.of(false,true)){
            var initial=config();var cfg=new BuildingScene.Config(id,"切片投影","minecraft:overworld",initial.box(),0,List.of(new BuildingScene.Phase(one,"独立范围",1,"all",List.of(),new BuildingScene.Box(new BuildingScene.Pos(5,64,5),new BuildingScene.Pos(20,80,20)),empty)),new BuildingScene.Flow(List.of(),List.of()),empty);
            var r=BuildingScene.Recording.empty(cfg);
            for(int x=0;x<16;x++)for(int z=0;z<16;z++)r=r.edit("base",new BuildingScene.Pos(x,64,z),"minecraft:stone",x%2==0?"minecraft:glass":"minecraft:air");
            for(int x=5;x<=20;x++)r=r.edit(one,new BuildingScene.Pos(x,64,6),"minecraft:dirt","minecraft:gold_block");
            for(String card:List.of("base",one)){
                var map=new HashMap<String,BuildingScene.Cell>();r.visitSelected(card,false,(pos,cell)->map.put(pos.key(),cell));assertEquals(r.selectedCells(card),map);
                var full=new HashMap<String,BuildingScene.Cell>(r.original());full.putAll(map);map.clear();r.visitSelected(card,true,(pos,cell)->map.put(pos.key(),cell));assertEquals(full,map);
            }
        }
    }
    @Test void scanCompletionSurvivesRestartAndOnlyChangedBoundsNeedInitialization()throws Exception{
        var cfg=config();var p=new BuildingScene.Pos(1,64,1);var r=BuildingScene.Recording.empty(cfg);
        assertFalse(r.initialized("base"));r=r.markInitialized("base").edit("base",p,"minecraft:stone","minecraft:glass");
        assertTrue(r.initialized("base"));assertSame(r,r.configure(cfg));
        var store=new BuildingSceneStore(data);store.save(r,0);var restored=new BuildingSceneStore(data).get(id).draft();assertTrue(restored.initialized("base"));
        var expanded=new BuildingScene.Config(id,cfg.name(),cfg.dimension(),new BuildingScene.Box(cfg.box().min(),new BuildingScene.Pos(16,80,15)),cfg.priority(),cfg.phases());
        assertFalse(restored.configure(expanded).initialized("base"));
        var small=new BuildingScene.Config(id,cfg.name(),cfg.dimension(),new BuildingScene.Box(p,p),cfg.priority(),cfg.phases());assertTrue(restored.configure(small).initialized("base"));
        var copied=restored.copyCard(one,restored,"base");assertTrue(copied.initialized(one));assertEquals("minecraft:glass",copied.cardCells(one).get(p.key()).block());
        assertEquals("minecraft:glass",copied.edit(one,p,"minecraft:stone","minecraft:dirt").cardCells("base").get(p.key()).block());
        var blankConfig=new BuildingScene.Config(id,cfg.name(),cfg.dimension(),cfg.box(),0,List.of(new BuildingScene.Phase(one,"空白",0,"all",List.of(),cfg.box(),true)),new BuildingScene.Flow(List.of(),List.of()),true);
        var blank=restored.configure(blankConfig).initializeFromKnownRange(one);assertTrue(blank.initialized(one));assertFalse(blank.states().containsKey(one));assertEquals("minecraft:air",blank.cardCells(one).get(p.key()).block());
    }
    @Test void deletingFirstCardDoesNotDeleteOtherCardsOrBringItBackAsFallback(){
        var cfg=config();var flow=new BuildingScene.Flow(List.of(),List.of());var next=new BuildingScene.Config(id,cfg.name(),cfg.dimension(),cfg.box(),0,cfg.phases(),flow,true,true);
        assertEquals("",next.entryCard());assertEquals("",next.select((s,k)->OptionalDouble.empty()));
        var p=new BuildingScene.Pos(1,64,1);var r=BuildingScene.Recording.empty(next).edit(one,p,"minecraft:stone","minecraft:glass");
        assertTrue(r.selected(next.entryCard()).isEmpty());assertEquals("minecraft:glass",r.cardCells(one).get(p.key()).block(),"explicit editing still works without promoting a fallback");
    }
    @TempDir Path data;
    final String id=UUID.randomUUID().toString(),one=UUID.randomUUID().toString(),two=UUID.randomUUID().toString();
    BuildingScene.Config config(){return new BuildingScene.Config(id,"建筑","minecraft:overworld",new BuildingScene.Box(new BuildingScene.Pos(0,60,0),new BuildingScene.Pos(15,80,15)),BuildingScene.LOWEST_PRIORITY,List.of(new BuildingScene.Phase(one,"未来",10,"all",List.of(new BuildingScene.Condition("world","test:time",">=",1))),new BuildingScene.Phase(two,"个人过去",20,"all",List.of(new BuildingScene.Condition("player","test:san","<",20)))));}
    @Test void selectionIsPerViewerAndMissingIsNotZero(){var c=config();assertEquals("base",c.select((s,k)->OptionalDouble.empty()));assertEquals(one,c.select((s,k)->s.equals("world")?OptionalDouble.of(1):OptionalDouble.empty()));assertEquals(two,c.select((s,k)->OptionalDouble.of(s.equals("world")?1:10)));assertEquals(one,c.select((s,k)->OptionalDouble.of(s.equals("world")?1:50)));}
    @Test void blankPhaseCannotMaskAnother(){var c=config();var phases=new ArrayList<>(c.phases());phases.add(new BuildingScene.Phase(UUID.randomUUID().toString(),"空白",999,"all",List.of()));var withBlank=new BuildingScene.Config(c.id(),c.name(),c.dimension(),c.box(),c.priority(),phases);assertEquals(one,withBlank.select((s,k)->s.equals("world")?OptionalDouble.of(1):OptionalDouble.empty()));}
    @Test void recordingIsSparseAndOtherStatesAreRetained(){var p=new BuildingScene.Pos(3,64,4);var a=BuildingScene.Recording.empty(config()).edit(one,p,"minecraft:stone","minecraft:dirt");assertEquals("minecraft:stone",a.selected("base").get(p.key()));assertEquals("minecraft:dirt",a.selected(one).get(p.key()));var b=a.edit(two,p,"minecraft:stone","minecraft:air");assertEquals("minecraft:dirt",b.selected(one).get(p.key()));assertEquals("minecraft:air",b.selected(two).get(p.key()));assertEquals(1,b.original().size());assertThrows(IllegalArgumentException.class,()->b.edit(one,new BuildingScene.Pos(100,64,4),"minecraft:air","minecraft:dirt"));}
    @Test void draftAutosaveNeverChangesPublishedAndSurvivesReload()throws Exception{var store=new BuildingSceneStore(data);var p=new BuildingScene.Pos(1,64,1);var first=store.save(BuildingScene.Recording.empty(config()).edit(one,p,"minecraft:stone","minecraft:dirt"),0);assertNull(first.published());var pub=store.publish(id,first.revision());var edited=store.save(pub.draft().edit(one,p,"minecraft:stone","minecraft:glass"),pub.revision());assertEquals("minecraft:dirt",edited.published().selected(one).get(p.key()));var loaded=new BuildingSceneStore(data).get(id);assertEquals(edited,loaded);assertEquals("minecraft:glass",loaded.draft().selected(one).get(p.key()));assertThrows(IllegalStateException.class,()->store.enable(id,pub.revision(),false));}
    @Test void disableAndEnableKeepRecordedContent()throws Exception{var store=new BuildingSceneStore(data);var row=store.save(BuildingScene.Recording.empty(config()),0);row=store.publish(id,row.revision());var off=store.enable(id,row.revision(),false);assertFalse(off.enabled());assertEquals(row.draft(),off.draft());assertEquals(row.published(),off.published());}
    @Test void largeBoundsCannotOverflowAndBlankConditionsAreNeverTrue(){assertEquals(Long.MAX_VALUE,new BuildingScene.Box(new BuildingScene.Pos(-30000000,-2048,-30000000),new BuildingScene.Pos(30000000,2047,30000000)).volume());assertFalse(new BuildingScene.Condition("player","","missing",0).test((s,k)->{fail("Blank variable must not be read");return OptionalDouble.empty();}));}
    @Test void twoUnorderedCornersNormalizeEachAxisWithoutVolumeCap(){
        var box=new BuildingScene.Box(new BuildingScene.Pos(1000,-10,-500),new BuildingScene.Pos(-1000,100,500));
        assertEquals(new BuildingScene.Pos(-1000,-10,-500),box.min());assertEquals(new BuildingScene.Pos(1000,100,500),box.max());assertEquals(2001L*111*1001,box.volume());
        assertTrue(box.contains(new BuildingScene.Pos(0,64,0)));assertEquals(box,new BuildingScene.Box(box.max(),box.min()));
        var point=new BuildingScene.Pos(-5,64,-8);assertEquals(1,new BuildingScene.Box(point,point).volume());
        String raw="{\"min\":{\"x\":10,\"y\":80,\"z\":-30},\"max\":{\"x\":-10,\"y\":60,\"z\":-20}}";
        var decoded=new com.google.gson.Gson().fromJson(raw,BuildingScene.Box.class);assertTrue(decoded.contains(new BuildingScene.Pos(0,70,-25)));
    }
    @Test void recordingsBeyondOldCellAndFileLimitsRoundTrip()throws Exception{
        var cells=new LinkedHashMap<String,BuildingScene.Cell>();var block=new BuildingScene.Cell("test:"+"s".repeat(128));
        for(int i=0;i<70000;i++)cells.put(new BuildingScene.Pos(i%512,64,i/512).key(),block);
        var cfg=new BuildingScene.Config(id,"大建筑",config().dimension(),new BuildingScene.Box(new BuildingScene.Pos(0,60,0),new BuildingScene.Pos(511,80,511)),0,List.of());
        var recording=BuildingScene.Recording.empty(cfg).capture("base",cells,cells);var store=new BuildingSceneStore(data);var row=store.publish(recording,0);
        assertTrue(java.nio.file.Files.size(data.resolve("building-scenes").resolve(id+".json"))<100000);
        long bytes=0;try(var files=java.nio.file.Files.newDirectoryStream(data.resolve("building-scenes").resolve(id+".slices"),"*.json")){for(var file:files)bytes+=java.nio.file.Files.size(file);}assertTrue(bytes>0&&bytes<1000000,"repeated block names use a compact palette, not a repeated coordinate JSON object");
        assertEquals(70000,row.draft().blockCount("base"));assertEquals(row,new BuildingSceneStore(data).get(id));
    }
    @Test void anyBuildingCanStartAndAirNeverCountsAsABlock(){
        var c=config();String check=UUID.randomUUID().toString();var box=c.box();
        var phase=new BuildingScene.Phase(one,"先创建或后创建都可起始",10,"all",List.of(),box,true);
        var flow=new BuildingScene.Flow(List.of(new BuildingScene.Check(check,"数值",10,"all",List.of(new BuildingScene.Condition("world","test:year",">=",1200)))),List.of(new BuildingScene.Link(UUID.randomUUID().toString(),one,check),new BuildingScene.Link(UUID.randomUUID().toString(),check,"root")));
        var cfg=new BuildingScene.Config(id,"另一建筑",c.dimension(),box,0,List.of(phase),flow,true);
        assertEquals(one,cfg.entryCard());assertEquals(one,cfg.select((s,k)->OptionalDouble.of(1000)));assertEquals("base",cfg.select((s,k)->OptionalDouble.of(1200)));
        var p=new BuildingScene.Pos(0,64,0);var recording=BuildingScene.Recording.empty(cfg).edit(one,p,"minecraft:stone","minecraft:glass").edit("base",p,"minecraft:stone","minecraft:air");
        assertEquals(1,recording.blockCount(one));assertEquals(0,recording.blockCount("base"));assertEquals("minecraft:glass",recording.selected(one).get(p.key()));assertEquals("minecraft:air",recording.selected("base").get(p.key()));
        for(String air:List.of("minecraft:air","minecraft:cave_air","minecraft:void_air"))assertEquals(0,recording.edit(one,p,"minecraft:stone",air).blockCount(one));
    }
    @Test void rapidRecordingCoalescesAndAtomicPublicationIncludesLatestConfiguration()throws Exception{
        var store=new BuildingSceneStore(data);var row=store.save(BuildingScene.Recording.empty(config()),0);var p=new BuildingScene.Pos(1,64,1);
        for(int i=0;i<10;i++)row=store.record(row.draft().edit(one,p,"minecraft:stone",i%2==0?"minecraft:air":"minecraft:glass"),row.revision());
        assertTrue(new BuildingSceneStore(data).get(id).draft().original().isEmpty());store.flush();assertEquals(row,new BuildingSceneStore(data).get(id));
        var pub=store.publish(row.draft(),row.revision());assertEquals(pub.draft(),pub.published());assertEquals(row.revision()+1,pub.revision());
    }
    @Test void threeNamedYearsAreIndependentNotABinarySwitch(){
        var phases=new ArrayList<BuildingScene.Phase>();for(int year:List.of(1000,1200,1300))phases.add(new BuildingScene.Phase(UUID.randomUUID().toString(),year+" 年",10,"all",List.of(new BuildingScene.Condition("world","test:year","==",year))));
        var cfg=new BuildingScene.Config(id,"年代",config().dimension(),config().box(),BuildingScene.LOWEST_PRIORITY,phases);var pos=new BuildingScene.Pos(0,64,0);var data=BuildingScene.Recording.empty(cfg);var blocks=List.of("minecraft:stone","minecraft:dirt","minecraft:glass");
        for(int i=0;i<3;i++)data=data.edit(phases.get(i).id(),pos,"minecraft:air",blocks.get(i));
        for(int i=0;i<3;i++){double year=phases.get(i).conditions().getFirst().value();String selected=cfg.select((s,k)->OptionalDouble.of(year));assertEquals(blocks.get(i),data.selected(selected).get(pos.key()));}
        assertEquals("base",cfg.select((s,k)->OptionalDouble.of(999)));assertEquals("minecraft:air",data.selected("base").get(pos.key()));
    }
    @Test void structuralStatesAreIndependentAndSurviveAtomicSave()throws Exception{
        var pos=new BuildingScene.Pos(2,64,2);var stone=new BuildingScene.Cell("minecraft:stone");
        var data=BuildingScene.Recording.empty(config()).capture("base",Map.of(pos.key(),stone),Map.of(pos.key(),stone));
        var other=new BuildingScene.Cell("minecraft:glass");data=data.edit(one,pos,stone,other).edit(two,pos,stone,new BuildingScene.Cell("minecraft:air"));
        var store=new BuildingSceneStore(this.data);var saved=store.save(data,0);var loaded=new BuildingSceneStore(this.data).get(id);
        assertEquals(saved,loaded);assertEquals(stone,loaded.draft().selectedCells("base").get(pos.key()));assertEquals(other,loaded.draft().selectedCells(one).get(pos.key()));assertEquals("minecraft:air",loaded.draft().selectedCells(two).get(pos.key()).block());assertNull(loaded.published());
        assertThrows(IllegalArgumentException.class,()->new BuildingScene.Cell("<invalid>"));
        var original=data;assertThrows(IllegalArgumentException.class,()->original.capture(one,Map.of(),Map.of(pos.key(),stone)));assertEquals(1,original.original().size());
    }
    @Test void explicitCheckGraphChoosesOnlyConnectedMatchingBuildings(){
        var c=config();String a=UUID.randomUUID().toString(),b=UUID.randomUUID().toString();
        var checkA=new BuildingScene.Check(a,"世界检查",10,"all",List.of(new BuildingScene.Condition("world","test:year",">=",1200)));
        var checkB=new BuildingScene.Check(b,"个人检查",20,"all",List.of(new BuildingScene.Condition("player","test:san","<",20)));
        var links=List.of(new BuildingScene.Link(UUID.randomUUID().toString(),"root",a),new BuildingScene.Link(UUID.randomUUID().toString(),a,one),new BuildingScene.Link(UUID.randomUUID().toString(),a,b),new BuildingScene.Link(UUID.randomUUID().toString(),b,two));
        var cfg=new BuildingScene.Config(id,c.name(),c.dimension(),c.box(),c.priority(),c.phases(),new BuildingScene.Flow(List.of(checkA,checkB),links),true);
        assertEquals("base",cfg.select((s,k)->OptionalDouble.of(s.equals("world")?1000:1)));
        assertEquals(one,cfg.select((s,k)->OptionalDouble.of(s.equals("world")?1200:50)));
        assertEquals(two,cfg.select((s,k)->OptionalDouble.of(s.equals("world")?1200:1)));
        var cyclic=new ArrayList<>(links);cyclic.add(new BuildingScene.Link(UUID.randomUUID().toString(),b,a));
        assertThrows(IllegalArgumentException.class,()->new BuildingScene.Config(id,c.name(),c.dimension(),c.box(),c.priority(),c.phases(),new BuildingScene.Flow(List.of(checkA,checkB),cyclic),true));
    }
    @Test void individualBuildingRangesAndCopiedContentsAreIndependent(){
        var c=config();var p=new BuildingScene.Pos(100,65,100);var box=new BuildingScene.Box(p,p);
        var phases=List.of(new BuildingScene.Phase(one,"远处",10,"all",List.of(),box,true),new BuildingScene.Phase(two,"副本",10,"all",List.of(),box,true));
        var cfg=new BuildingScene.Config(id,c.name(),c.dimension(),c.box(),c.priority(),phases,new BuildingScene.Flow(List.of(),List.of()),true);
        var a=BuildingScene.Recording.empty(cfg).edit(one,p,"minecraft:stone","minecraft:glass");
        var b=a.copyCard(two,a,one).edit(two,p,"minecraft:stone","minecraft:dirt");
        assertEquals("minecraft:glass",b.cardCells(one).get(p.key()).block());assertEquals("minecraft:dirt",b.cardCells(two).get(p.key()).block());assertFalse(b.selected("base").containsKey(p.key()));
        assertThrows(IllegalArgumentException.class,()->b.edit("base",p,"minecraft:stone","minecraft:air"));assertEquals("base",cfg.select((s,k)->OptionalDouble.of(9999)),"unconnected cards are authoring drafts, never automatically active");
    }
    @Test void blankCardsNeverInheritRealStructureFromAnotherRecordedCard(){
        var c=config();var p=new BuildingScene.Pos(1,64,1);var phases=List.of(new BuildingScene.Phase(one,"已录制",10,"all",List.of(),c.box(),true),new BuildingScene.Phase(two,"空白",10,"all",List.of(),c.box(),true));
        var cfg=new BuildingScene.Config(id,c.name(),c.dimension(),c.box(),c.priority(),phases,new BuildingScene.Flow(List.of(),List.of()),true);
        var a=BuildingScene.Recording.empty(cfg).edit(one,p,"minecraft:chest","minecraft:glass");
        assertEquals("minecraft:air",a.cardCells("base").get(p.key()).block());assertEquals("minecraft:air",a.cardCells(two).get(p.key()).block());
        assertEquals("minecraft:air",a.copyCard(two,a,"base").cardCells(two).get(p.key()).block());
    }
    @Test void buildingCheckIdentityIsAnAdditionalViewerLockAndCanBeCleared(){
        var locked=new BuildingScene.Check(one,"指定玩家",10,"any",List.of(),"PlayerX");
        assertTrue(locked.matches((s,k)->OptionalDouble.of(s.equals("identity")&&k.equals("PlayerX")?1:0)));
        assertFalse(locked.matches((s,k)->OptionalDouble.empty()));
        var condition=new BuildingScene.Condition("world","test:time",">=",1);
        var numeric=new BuildingScene.Check(one,"指定玩家且符合数值",10,"any",List.of(condition),"PlayerX");
        assertFalse(numeric.matches((s,k)->OptionalDouble.of(s.equals("identity")?0:10)));
        assertFalse(numeric.matches((s,k)->OptionalDouble.of(s.equals("identity")?1:0)));
        assertTrue(numeric.matches((s,k)->OptionalDouble.of(1)));
        assertTrue(new BuildingScene.Check(one,"已清除锁定",10,"all",List.of(condition),"").matches((s,k)->OptionalDouble.of(1)));
        assertFalse(new BuildingScene.Check(one,"全空",10,"all",List.of(),"").matches((s,k)->OptionalDouble.of(1)));
        assertThrows(IllegalArgumentException.class,()->new BuildingScene.Check(one,"非法身份",10,"all",List.of(),"@a"));
        assertEquals(new UUID(0,1).toString(),new BuildingScene.Check(one,"UUID",10,"all",List.of(),"00000000000000000000000000000001").playerId());
    }
}
