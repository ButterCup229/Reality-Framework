package com.reality.neoforge.client.buildingcache;

import com.reality.neoforge.network.creator.BuildingCachePayload;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.lang.reflect.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCacheDifferenceCompletionTest {
    private static Field field(Class<?> type,String name) throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);return field;
    }
    @Test @SuppressWarnings("unchecked") void lateResultsCannotCrossUseWorldGenerationOrNativeChanges() throws Exception {
        var cache=ClientBuildingCache.class;
        var useType=Arrays.stream(cache.getDeclaredClasses()).filter(c->c.getSimpleName().equals("Use")).findFirst().orElseThrow();
        var sectionType=Arrays.stream(cache.getDeclaredClasses()).filter(c->c.getSimpleName().equals("Section")).findFirst().orElseThrow();
        var useCtor=useType.getDeclaredConstructor(BuildingCachePayload.class,String.class);useCtor.setAccessible(true);
        var sectionCtor=sectionType.getDeclaredConstructor(ResourceLocation.class,long.class);sectionCtor.setAccessible(true);
        var complete=cache.getDeclaredMethod("completeDifference",sectionType,useType,Object.class,long.class,ClientSectionDifference.Prepared.class);complete.setAccessible(true);
        var uses=(Map<Object,Object>)field(cache,"uses").get(null);assertTrue(uses.isEmpty());
        var worldField=field(cache,"level");var savedWorld=worldField.get(null);var world=new Object();worldField.set(null,world);
        long run=field(cache,"generation").getLong(null);
        var dim=ResourceLocation.parse("minecraft:overworld");var key=sectionCtor.newInstance(dim,0L);
        var message=new BuildingCachePayload(BuildingCachePayload.USE,UUID.randomUUID(),"a".repeat(64),1,dim,0,"b".repeat(64),"",new byte[0]);
        var mask=new BitSet(4096);mask.set(7);
        var prepared=new ClientSectionDifference.Prepared(mask,(BitSet)mask.clone(),new BitSet());
        try {
            for(String scenario:List.of("valid","replaced","world","generation","native","partial","timeout")) {
                var use=useCtor.newInstance(message,null);uses.put(key,use);
                if(scenario.equals("replaced"))uses.put(key,useCtor.newInstance(message,null));
                if(scenario.equals("native"))field(useType,"tainted").setBoolean(use,true);
                if(scenario.equals("partial"))field(useType,"index").setInt(use,1);
                if(scenario.equals("timeout"))field(useType,"diffDone").setBoolean(use,true);
                complete.invoke(null,key,use,scenario.equals("world")?new Object():world,scenario.equals("generation")?run+1:run,prepared);
                assertSame(scenario.equals("valid")?prepared:null,field(useType,"lightInputs").get(use),scenario);
                if(scenario.equals("valid"))assertSame(mask,field(useType,"differences").get(use));
                else assertNull(field(useType,"differences").get(use),scenario+" must discard old diff");
            }
            var applying=useCtor.newInstance(message,"old-hash");field(useType,"differences").set(applying,mask);
            field(useType,"lightInputs").set(applying,prepared);
            field(useType,"index").setInt(applying,6);
            var invalidate=useType.getDeclaredMethod("invalidate");invalidate.setAccessible(true);invalidate.invoke(applying);
            assertNull(field(useType,"differences").get(applying),"mid-application native updates immediately disable skipped coordinates");
            assertNull(field(useType,"baseline").get(applying));
            assertNull(field(useType,"lightInputs").get(applying));
            assertTrue(field(useType,"tainted").getBoolean(applying));
            assertEquals(6,field(useType,"index").getInt(applying),"invalidation retains the existing application progress contract");
        } finally {uses.clear();worldField.set(null,savedWorld);}
    }
}
