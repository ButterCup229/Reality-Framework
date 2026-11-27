package com.reality.neoforge.client.buildingcache;

import org.junit.jupiter.api.Test;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingRepeatedHashTest {
    @Test @SuppressWarnings("unchecked") void onlyAppliedProofWithoutUnfinishedWritesCanSkip()throws Exception{
        var type=Arrays.stream(ClientBuildingCache.class.getDeclaredClasses()).filter(c->c.getSimpleName().equals("Section")).findFirst().orElseThrow();
        var ctor=type.getDeclaredConstructor(ResourceLocation.class,long.class);ctor.setAccessible(true);
        var key=ctor.newInstance(ResourceLocation.parse("minecraft:overworld"),0L);
        var f=ClientBuildingCache.class.getDeclaredField("appliedHashes");f.setAccessible(true);var applied=(Map<Object,Object>)f.get(null);
        var u=ClientBuildingCache.class.getDeclaredField("uses");u.setAccessible(true);var uses=(Map<Object,Object>)u.get(null);
        var exact=ClientBuildingCache.class.getDeclaredMethod("exactApplied",type,String.class);exact.setAccessible(true);
        assertTrue(applied.isEmpty());assertTrue(uses.isEmpty());
        try{
            assertEquals(false,exact.invoke(null,key,"a".repeat(64)),"a cached target alone is not applied proof");
            applied.put(key,"a".repeat(64));assertEquals(true,exact.invoke(null,key,"a".repeat(64)));
            assertEquals(false,exact.invoke(null,key,"b".repeat(64)));
            uses.put(key,null);assertEquals(false,exact.invoke(null,key,"a".repeat(64)),"unfinished old writes must not be bypassed");
            uses.clear();
            ClientBuildingCache.nativeOwnershipChanged(ResourceLocation.parse("minecraft:overworld"),new net.minecraft.core.BlockPos(1,1,1));
            assertEquals(false,exact.invoke(null,key,"a".repeat(64)),"ownership-only native packets invalidate hash proof too");
        }finally{applied.clear();uses.clear();}
    }
}
