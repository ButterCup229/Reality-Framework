package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCacheTest {
    @TempDir Path dir;
    private static BuildingCacheBlob sample(){var states=new String[4096];states[0]="minecraft:air";states[4095]="minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]";var bits=new BitSet();bits.set(0);bits.set(4095);return new BuildingCacheBlob(states,bits);}
    @Test void portableRoundtripAndAirIsNotAbsence()throws Exception{var original=sample();var data=original.encode();var copy=BuildingCacheBlob.decode(data);for(int i=0;i<4096;i++){assertEquals(original.state(i),copy.state(i));assertEquals(original.managed(i),copy.managed(i));}assertNull(copy.state(1));assertEquals("minecraft:air",copy.state(0));assertArrayEquals(data,copy.encode());}
    @Test void sparseIterationVisitsOnlyChangedCellsIncludingExplicitAir()throws Exception{
        var copy=BuildingCacheBlob.decode(sample().encode());var visited=new ArrayList<Integer>();
        for(int i=copy.nextCell(0);i>=0;i=copy.nextCell(i+1))visited.add(i);
        assertEquals(List.of(0,4095),visited);assertEquals(-1,copy.nextCell(4096));
        assertEquals(-1,new BuildingCacheBlob(new String[4096],new BitSet()).nextCell(0));
    }
    @Test void corruptHashAndExpansionAreRejected()throws Exception{var data=sample().encode();var hash=BuildingCacheBlob.hash(data);data[data.length-1]^=1;assertThrows(java.io.IOException.class,()->BuildingCacheBlob.verify(hash,data));assertThrows(java.io.IOException.class,()->BuildingCacheBlob.decode(new byte[BuildingCacheBlob.MAX_COMPRESSED+1]));var out=new java.io.ByteArrayOutputStream();try(var z=new java.util.zip.DeflaterOutputStream(out)){z.write(new byte[BuildingCacheBlob.MAX_EXPANDED+1]);}assertThrows(java.io.IOException.class,()->BuildingCacheBlob.decode(out.toByteArray()));}
    @Test void diskSurvivesReopenAndCleanupIsPinnedAndNamespaced()throws Exception{String endpoint="a".repeat(64),world="b".repeat(64);var cache=new BuildingDiskCache(dir,endpoint,world);byte[] data=sample().encode();String hash=BuildingCacheBlob.hash(data);cache.put(hash,data);assertArrayEquals(data,new BuildingDiskCache(dir,endpoint,world).read(hash));assertNull(new BuildingDiskCache(dir,"c".repeat(64),world).read(hash));assertFalse(cache.removeApproved(hash,Set.of(hash)));assertTrue(cache.removeApproved(hash,Set.of()));assertNull(cache.read(hash));assertThrows(java.io.IOException.class,()->cache.removeApproved("../world",Set.of()));Files.writeString(dir.resolve("unrelated.txt"),"keep");assertTrue(Files.exists(dir.resolve("unrelated.txt")));}
    @Test void rateLimitRejectsFloodAndDoesNotRefillOnClockRollback(){var budget=new BuildingCacheBudget(4,8,0);for(int i=0;i<8;i++)assertTrue(budget.take(1,0));for(int i=0;i<10000;i++)assertFalse(budget.take(1,0));assertTrue(budget.take(4,1_000_000_000));assertFalse(budget.take(1,0));assertFalse(budget.take(9,9_000_000_000L));}
    @Test void boundedGlobalBudgetProtectsOneHundredRequesters(){var global=new BuildingCacheBudget(100,100,0);int allowed=0;for(int player=0;player<100;player++)for(int request=0;request<100;request++)if(global.take(1,0))allowed++;assertEquals(100,allowed);assertTrue(global.take(100,1_000_000_000));}
    @Test void repeatedOwnershipTagDoesNotRewriteDisk()throws Exception{
        String endpoint="a".repeat(64),world="b".repeat(64),owner=UUID.randomUUID()+"@1";var cache=new BuildingDiskCache(dir,endpoint,world);byte[] data=sample().encode();String hash=BuildingCacheBlob.hash(data);cache.put(hash,data);cache.tag(hash,owner);
        var file=dir.resolve(endpoint).resolve(world).resolve(hash+".owners");var old=java.nio.file.attribute.FileTime.fromMillis(1_000_000);Files.setLastModifiedTime(file,old);cache.tag(hash,owner);
        assertEquals(old,Files.getLastModifiedTime(file));assertEquals(owner,cache.owners(hash));String another=UUID.randomUUID()+"@2";cache.tag(hash,another);assertEquals(owner+";"+another,cache.owners(hash));
    }
    @Test void corruptedDiskBlobIsRejectedAndCanBeReplaced()throws Exception{
        String endpoint="a".repeat(64),world="b".repeat(64);var cache=new BuildingDiskCache(dir,endpoint,world);byte[] data=sample().encode();String hash=BuildingCacheBlob.hash(data);cache.put(hash,data);
        Files.write(dir.resolve(endpoint).resolve(world).resolve(hash+".rfc"),new byte[]{1,2,3});assertThrows(java.io.IOException.class,()->cache.read(hash));cache.put(hash,data);assertArrayEquals(data,cache.read(hash));
    }
}
