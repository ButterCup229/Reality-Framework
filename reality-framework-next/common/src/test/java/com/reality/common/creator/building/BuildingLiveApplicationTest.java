package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingLiveApplicationTest {
    @TempDir Path data;
    final BuildingScene.Pos pos=new BuildingScene.Pos(0,64,0);
    BuildingScene.Recording seed(){return BuildingScene.Recording.empty(new BuildingScene.Config(UUID.randomUUID().toString(),"热建筑","minecraft:overworld",new BuildingScene.Box(pos,pos),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true)).edit("base",pos,"minecraft:stone","minecraft:glass");}
    @Test void draftsStayUnappliedWhileAppliedAndDisabledEditsStayLive()throws Exception{
        try(var store=new BuildingSceneStore(data)){
            var row=store.recordLive(seed(),0);String id=row.draft().config().id();assertNull(row.published());assertFalse(row.enabled());
            row=store.publish(id,row.revision());row=store.recordLive(row.draft().edit("base",pos,"minecraft:stone","minecraft:gold_block"),row.revision());
            assertSame(row.draft(),row.published());assertTrue(row.enabled());
            row=store.enable(id,row.revision(),false);row=store.recordLive(row.draft().edit("base",pos,"minecraft:stone","minecraft:iron_block"),row.revision());
            assertSame(row.draft(),row.published());assertFalse(row.enabled(),"hot edits must not silently turn a disabled building on");
            store.flush();try(var disk=new BuildingSceneStore(data)){assertEquals(row,disk.get(id));}
        }
    }
    @Test void withdrawKeepsDraftAndCannotBeUndoneByInFlightAutosave()throws Exception{
        try(var store=new BuildingSceneStore(data)){
            var row=store.publish(seed(),0);String id=row.draft().config().id();row=store.recordLive(row.draft().edit("base",pos,"minecraft:stone","minecraft:gold_block"),row.revision());store.flushAsync();
            var draft=row.draft();row=store.withdraw(id,row.revision());assertSame(draft,row.draft());assertNull(row.published());assertFalse(row.enabled());store.flush();
            assertThrows(IllegalArgumentException.class,()->store.enable(id,store.get(id).revision(),true));
            row=store.recordLive(draft.edit("base",pos,"minecraft:stone","minecraft:air"),row.revision());assertNull(row.published());store.flush();
            try(var disk=new BuildingSceneStore(data)){assertEquals(row,disk.get(id));}
        }
    }
}
