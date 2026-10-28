package com.reality.common.container;

import com.reality.core.container.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SeededInventoryTest {
    @TempDir Path temp;
    private PersonalContainerManager manager(){return new PersonalContainerManager(new DefaultPersonalContainerRegistry(),new JsonPersonalContainerStorage(temp));}
    @Test void initialContentsAreDurableBeforeExposureAndEmptyInventoryIsNeverReseeded()throws Exception{
        var manager=manager();var container=ContainerId.parse("reality:seeded");var player=UUID.randomUUID();int[] calls={0};
        java.util.function.Supplier<Map<Integer,ContainerItem>> seed=()->{calls[0]++;return Map.of(0,ContainerItem.of(0,"minecraft:diamond",3));};
        var state=manager.getOrCreateInventory(container,player,27,seed);assertEquals(1,calls[0]);
        var disk=manager().getOrCreateInventory(container,player,27,seed);assertEquals(3,disk.getItem(0).orElseThrow().count());assertEquals(1,calls[0]);
        state.clear();manager.saveInventory(state);manager.clearCache();
        assertTrue(manager.getOrCreateInventory(container,player,27,seed).isEmpty());assertEquals(1,calls[0]);
        assertTrue(manager().getOrCreateInventory(container,player,27,()->Map.of(0,ContainerItem.of(0,"minecraft:emerald",64))).isEmpty(),"template update cannot reset emptied inventory");
    }
    @Test void physicalInstancePlayerAndStableBranchEachHaveIndependentInventories(){
        var m=manager();var a=ContainerId.parse("reality:instance_a_branch_one");var b=ContainerId.parse("reality:instance_a_branch_two");var c=ContainerId.parse("reality:instance_b_branch_one");var p=UUID.randomUUID();var q=UUID.randomUUID();
        var inventories=List.of(m.getOrCreateInventory(a,p,27,Map::of),m.getOrCreateInventory(b,p,27,Map::of),m.getOrCreateInventory(c,p,27,Map::of),m.getOrCreateInventory(a,q,27,Map::of));
        inventories.getFirst().setItem(0,ContainerItem.of(0,"minecraft:diamond",1));for(var other:inventories.subList(1,4))assertTrue(other.isEmpty());
    }
    @Test void failedInitialSaveIsNotCachedOrExposed(){
        var storage=new JsonPersonalContainerStorage(temp){@Override public synchronized void savePlayerInventory(PersonalInventoryState s)throws java.io.IOException{throw new java.io.IOException("test write failure");}};
        var m=new PersonalContainerManager(new DefaultPersonalContainerRegistry(),storage);var id=ContainerId.parse("reality:failed");var player=UUID.randomUUID();int[] calls={0};
        for(int i=0;i<2;i++)assertThrows(java.io.UncheckedIOException.class,()->m.getOrCreateInventory(id,player,27,()->{calls[0]++;return Map.of();}));
        assertEquals(2,calls[0],"failure must never leave a usable unsaved cache entry");
    }
    @Test void corruptExistingInventoryNeverInvokesInitializer()throws Exception{
        var storage=new JsonPersonalContainerStorage(temp){@Override public synchronized Optional<PersonalInventoryState> loadPlayerInventory(ContainerId id,UUID player,int slots)throws java.io.IOException{throw new java.io.IOException("test corrupt file");}};
        var m=new PersonalContainerManager(new DefaultPersonalContainerRegistry(),storage);
        assertThrows(java.io.UncheckedIOException.class,()->m.getOrCreateInventory(ContainerId.parse("reality:corrupt"),UUID.randomUUID(),27,()->{fail("corrupt is not absent");return Map.of();}));
    }
    @Test void invalidSeedDoesNotPartiallyPersist(){
        var m=manager();var id=ContainerId.parse("reality:invalid");var player=UUID.randomUUID();
        assertThrows(IndexOutOfBoundsException.class,()->m.getOrCreateInventory(id,player,27,()->Map.of(0,ContainerItem.of(0,"minecraft:stone",1),27,ContainerItem.of(27,"minecraft:diamond",1))));
        assertTrue(manager().getOrCreateInventory(id,player,27,Map::of).isEmpty());
    }
}
