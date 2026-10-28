package com.reality.common.container;
import com.reality.core.container.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class CanvasContainerStoreTest {
    @TempDir Path data;
    final UUID instance=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID(),one=UUID.randomUUID(),two=UUID.randomUUID();
    final ContainerLocation location=new ContainerLocation("minecraft:overworld",1,2,3);
    static List<ContainerItem> diamonds(int count){return List.of(ContainerItem.of(0,"minecraft:diamond",count));}
    @Test void isolatesPlayersBranchesAndPhysicalInstancesAndNeverReseedsEmpty()throws Exception{
        var s=new CanvasContainerStore(data);var first=s.open(instance,location,one,a,()->diamonds(5));
        s.update(instance,location,first,List.of());s.open(instance,location,one,b,()->diamonds(7));s.open(instance,location,two,a,()->diamonds(11));
        var reloaded=new CanvasContainerStore(data);assertTrue(reloaded.open(instance,location,one,a,()->{throw new AssertionError("existing empty seed called");}).items().isEmpty());
        assertEquals(7,reloaded.open(instance,location,one,b,()->diamonds(99)).items().getFirst().count());
        assertEquals(11,reloaded.open(instance,location,two,a,()->diamonds(99)).items().getFirst().count());
        assertEquals(13,reloaded.open(UUID.randomUUID(),location,one,a,()->diamonds(13)).items().getFirst().count());
    }
    @Test void drainIncludesOfflineAndHistoricalBranchesAndCannotBeRepeated()throws Exception{
        var s=new CanvasContainerStore(data);s.open(instance,location,one,a,()->diamonds(3));s.open(instance,location,two,b,()->diamonds(7));
        var pending=s.prepareDrain(instance,location);assertEquals(10,pending.inventories().stream().flatMap(i->i.items().stream()).mapToInt(ContainerItem::count).sum());
        var restarted=new CanvasContainerStore(data);assertEquals(pending,restarted.find(instance).orElseThrow());
        assertThrows(IllegalStateException.class,()->restarted.open(instance,location,one,a,()->diamonds(99)));
        assertThrows(IllegalStateException.class,()->restarted.prepareDrain(instance,location));
        restarted.finishDrain(pending);assertTrue(restarted.find(instance).orElseThrow().inventories().isEmpty());
        assertThrows(IllegalStateException.class,()->restarted.finishDrain(pending));assertThrows(IllegalStateException.class,()->restarted.claim(instance,location));
    }
    @Test void refusesForeignLocationStaleWritesAndUnknownVersion()throws Exception{
        var s=new CanvasContainerStore(data);var first=s.open(instance,location,one,a,()->diamonds(3));s.update(instance,location,first,diamonds(1));
        assertThrows(IllegalStateException.class,()->s.update(instance,location,first,diamonds(6)));
        assertThrows(IllegalStateException.class,()->s.claim(instance,new ContainerLocation("minecraft:the_nether",1,2,3)));
        var file=data.resolve("canvas-containers").resolve(instance+".json");String text=Files.readString(file);Files.writeString(file,text.replace("\"format\": 1","\"format\": 999"));
        assertThrows(java.io.IOException.class,()->new CanvasContainerStore(data).open(instance,location,one,a,()->diamonds(99)));
        assertEquals(text.replace("\"format\": 1","\"format\": 999"),Files.readString(file));
    }
    @Test void failedFirstSaveDoesNotExposeSeedAndFailureDoesNotChangeCache()throws Exception{
        var s=new CanvasContainerStore(data);s.claim(instance,location);var file=data.resolve("canvas-containers").resolve(instance+".json");
        Files.delete(file);Files.createDirectory(file);Files.writeString(file.resolve("blocked"),"test");
        assertThrows(java.io.IOException.class,()->s.open(instance,location,one,a,()->diamonds(3)));assertTrue(s.find(instance).orElseThrow().inventories().isEmpty());
    }
    @Test void idleAndUnchangedWritesDoNotWriteDiskAndLruReloads()throws Exception{
        var s=new CanvasContainerStore(data);var inv=s.open(instance,location,one,a,()->diamonds(3));long writes=s.writes();
        for(int i=0;i<10000;i++){assertNotNull(s.find(instance).orElseThrow());s.update(instance,location,inv,inv.items());}
        assertEquals(writes,s.writes());for(int i=0;i<70;i++)s.claim(UUID.randomUUID(),location);
        assertEquals(inv,s.open(instance,location,one,a,()->diamonds(99)));
    }
    @Test void corruptInventoryIsNotMissingAndIdentityMismatchPreserved()throws Exception{
        var s=new CanvasContainerStore(data);s.claim(instance,location);var file=data.resolve("canvas-containers").resolve(instance+".json");
        Files.writeString(file,"broken");assertThrows(java.io.IOException.class,()->new CanvasContainerStore(data).open(instance,location,one,a,()->diamonds(99)));assertEquals("broken",Files.readString(file));
    }
}
