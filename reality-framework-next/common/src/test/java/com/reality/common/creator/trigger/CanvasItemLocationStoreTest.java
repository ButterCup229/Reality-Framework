package com.reality.common.creator.trigger;


import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CanvasItemLocationStoreTest {
    @TempDir Path temp;
    final UUID item=UUID.randomUUID(),other=UUID.randomUUID();
    final CanvasItemLocationStore.Location a=new CanvasItemLocationStore.Location("minecraft:overworld",1,"minecraft:chest"),b=new CanvasItemLocationStore.Location("minecraft:the_nether",2,"minecraft:barrel");
    Path file(){return temp.resolve("creator-deferred-item-locations.json");}
    @Test void loadAndIdenticalObservationsDoNotWrite()throws Exception{
        var calls=new AtomicInteger();var store=new CanvasItemLocationStore(temp,(from,to)->{calls.incrementAndGet();Files.move(from,to,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);});
        assertFalse(Files.exists(file()));store.reconcile(Set.of(item),Set.of(item),Map.of(a,Set.of(item)));
        var bytes=Files.readAllBytes(file());var restored=new CanvasItemLocationStore(temp);assertEquals(Map.of(a,Set.of(item)),restored.locations(Set.of(item)));
        for(int i=0;i<10;i++)store.reconcile(Set.of(item),Set.of(item),Map.of(a,Set.of(item)));
        assertEquals(1,calls.get());assertArrayEquals(bytes,Files.readAllBytes(file()));
    }
    @Test void unreadLocationsAreRetainedButCompleteEmptyObservationsRemoveOldHints()throws Exception{
        var store=new CanvasItemLocationStore(temp);store.reconcile(Set.of(item,other),Set.of(item,other),Map.of(a,Set.of(item,other)));
        store.reconcile(Set.of(item,other),Set.of(item),Map.of(b,Set.of(item)));
        assertEquals(2,store.locations(Set.of(item)).size());
        store.reconcile(Set.of(item,other),Set.of(item),Map.of(a,Set.of()));
        assertEquals(Map.of(b,Set.of(item)),store.locations(Set.of(item)));assertEquals(Map.of(a,Set.of(other)),store.locations(Set.of(other)));
        store.reconcile(Set.of(other),Set.of(),Map.of());assertTrue(store.locations(Set.of(item)).isEmpty());
    }
    @Test void movementDoesNotAccumulateEveryHistoricalLocation()throws Exception{
        var store=new CanvasItemLocationStore(temp);
        for(int i=0;i<80;i++){store.reconcile(Set.of(item),Set.of(item),Map.of(a,Set.of(item),b,Set.of()));store.reconcile(Set.of(item),Set.of(item),Map.of(a,Set.of(),b,Set.of(item)));}
        assertEquals(1,store.catalog().entries().size());assertEquals(Map.of(b,Set.of(item)),store.locations(Set.of(item)));
    }
    @Test void replacementFailurePreservesPreviousMemoryAndBytes()throws Exception{
        var good=new CanvasItemLocationStore(temp);good.reconcile(Set.of(item),Set.of(item),Map.of(a,Set.of(item)));var before=Files.readAllBytes(file());var calls=new AtomicInteger();
        var failing=new CanvasItemLocationStore(temp,(from,to)->{calls.incrementAndGet();throw new AccessDeniedException(to.toString());});
        assertThrows(IOException.class,()->failing.reconcile(Set.of(item),Set.of(item),Map.of(a,Set.of(),b,Set.of(item))));
        assertEquals(4,calls.get());assertArrayEquals(before,Files.readAllBytes(file()));assertEquals(Map.of(a,Set.of(item)),failing.locations(Set.of(item)));
        try(var files=Files.list(temp)){assertEquals(List.of(file()),files.toList());}
    }
    @Test void damagedOrUnsupportedDataIsNeverReset()throws Exception{
        Files.writeString(file(),"{broken}");assertThrows(IOException.class,()->new CanvasItemLocationStore(temp));assertEquals("{broken}",Files.readString(file()));
        Files.writeString(file(),"{\"format\":3,\"entries\":[]}");assertThrows(IOException.class,()->new CanvasItemLocationStore(temp));
        assertThrows(IllegalArgumentException.class,()->new CanvasItemLocationStore.Location("../world",1,"minecraft:chest"));
        assertThrows(IllegalArgumentException.class,()->new CanvasItemLocationStore.Location("minecraft:overworld",1,"private:inventory"));
        var entry=new CanvasItemLocationStore.Entry(a,Set.of(item));assertThrows(IllegalArgumentException.class,()->new CanvasItemLocationStore.Catalog(1,List.of(entry,entry)));
    }
    @Test void nonRegularFileAndAncestorAreRejectedWithoutOverwrite()throws Exception{
        Files.createDirectory(file());assertThrows(IOException.class,()->new CanvasItemLocationStore(temp));assertTrue(Files.isDirectory(file()));
        var parent=temp.resolve("not-a-directory");Files.writeString(parent,"keep");assertThrows(IOException.class,()->new CanvasItemLocationStore(parent));assertEquals("keep",Files.readString(parent));
    }
    @Test void oldBlockOnlyFileIsNotUpgradedByLoadingOrIdenticalObservations()throws Exception{
        var old=new CanvasItemLocationStore.Catalog(1,List.of(new CanvasItemLocationStore.Entry(a,Set.of(item))));var bytes="\r\n "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(old)+" \r\n";Files.writeString(file(),bytes);var timestamp=Files.getLastModifiedTime(file());
        var store=new CanvasItemLocationStore(temp);for(int i=0;i<100;i++)store.reconcile(Set.of(item),Set.of(item),Map.of(a,Set.of(item)));
        assertEquals(1,store.catalog().format());assertEquals(bytes,Files.readString(file()));assertEquals(timestamp,Files.getLastModifiedTime(file()));try(var paths=Files.list(temp)){assertEquals(1,paths.count());}
        var cart=new CanvasItemLocationStore.Location("minecraft:overworld",UUID.randomUUID(),"minecraft:chest_minecart");store.reconcile(Set.of(item),Set.of(item),Map.of(a,Set.of(),cart,Set.of(item)));
        assertEquals(CanvasItemLocationStore.FORMAT,store.catalog().format());assertEquals(Map.of(cart,Set.of(item)),new CanvasItemLocationStore(temp).locations(Set.of(item)));
        try(var paths=Files.list(temp)){var backup=paths.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backup.size());assertEquals(bytes,Files.readString(backup.getFirst()));}
    }
    @Test void entityAddressIsStableAndCannotBeSmuggledIntoOldFormat(){
        var id=UUID.randomUUID();var cart=new CanvasItemLocationStore.Location("minecraft:overworld",id,"minecraft:chest_minecart");assertEquals(0,cart.position());assertNull(cart.blockEntity());assertEquals(id,cart.entity().id());
        var entry=new CanvasItemLocationStore.Entry(cart,Set.of(item));assertThrows(IllegalArgumentException.class,()->new CanvasItemLocationStore.Catalog(1,List.of(entry)));
        assertThrows(IllegalArgumentException.class,()->new CanvasItemLocationStore.Location("minecraft:overworld",4,"minecraft:chest",cart.entity()));assertThrows(IllegalArgumentException.class,()->new CanvasItemLocationStore.Location("minecraft:overworld",1,null,cart.entity()));
        assertThrows(IllegalArgumentException.class,()->new CanvasItemLocationStore.Location("minecraft:overworld",id,"private:cart"));assertThrows(IllegalArgumentException.class,()->new CanvasItemLocationStore.Location("minecraft:overworld",id,"minecraft:pig"));
    }
    @Test void movingContainerHintsRemainPerPhysicalEntityAndUnloadedHintsAreNotInventedAway()throws Exception{
        var cart=new CanvasItemLocationStore.Location("minecraft:overworld",UUID.randomUUID(),"minecraft:chest_minecart");var boat=new CanvasItemLocationStore.Location("minecraft:overworld",UUID.randomUUID(),"minecraft:chest_boat");
        var store=new CanvasItemLocationStore(temp);store.reconcile(Set.of(item,other),Set.of(item,other),Map.of(cart,Set.of(item),boat,Set.of(other)));
        byte[] bytes=Files.readAllBytes(file());for(int i=0;i<100;i++)store.reconcile(Set.of(item,other),Set.of(item),Map.of(cart,Set.of(item)));assertArrayEquals(bytes,Files.readAllBytes(file()));
        assertEquals(Map.of(boat,Set.of(other)),store.locations(Set.of(other)));var moved=new CanvasItemLocationStore.Location("minecraft:the_nether",cart.entity().id(),cart.entity().type());
        store.reconcile(Set.of(item,other),Set.of(item),Map.of(cart,Set.of(),moved,Set.of(item)));assertEquals(Map.of(moved,Set.of(item)),store.locations(Set.of(item)));assertEquals(2,store.catalog().entries().size());
    }
}
