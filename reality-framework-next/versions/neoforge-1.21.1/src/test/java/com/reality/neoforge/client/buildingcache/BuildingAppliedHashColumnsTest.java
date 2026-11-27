package com.reality.neoforge.client.buildingcache;

import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.lang.reflect.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingAppliedHashColumnsTest {
    private static Class<?> nested(String name){return Arrays.stream(ClientBuildingCache.class.getDeclaredClasses()).filter(t->t.getSimpleName().equals(name)).findFirst().orElseThrow();}
    private static Object section(String dimension,int x,int y,int z)throws Exception{
        var ctor=nested("Section").getDeclaredConstructor(ResourceLocation.class,long.class);ctor.setAccessible(true);
        return ctor.newInstance(ResourceLocation.parse(dimension),SectionPos.asLong(x,y,z));
    }
    @SuppressWarnings("unchecked") private static Map<Object,String> map()throws Exception{
        var ctor=nested("AppliedHashes").getDeclaredConstructor();ctor.setAccessible(true);return (Map<Object,String>)ctor.newInstance();
    }
    private static void invalidate(Map<Object,String> map,String dimension,int x,int z)throws Exception{
        var method=nested("AppliedHashes").getDeclaredMethod("invalidateColumn",ResourceLocation.class,int.class,int.class);method.setAccessible(true);
        method.invoke(map,ResourceLocation.parse(dimension),x,z);
    }
    private static Map<?,?> columns(Map<Object,String> map)throws Exception{
        var f=nested("AppliedHashes").getDeclaredField("columns");f.setAccessible(true);return (Map<?,?>)f.get(map);
    }
    @Test void columnIsExactAcrossDimensionsNegativeCoordinatesAndAccessOrder()throws Exception{
        var actual=map();var other=new LinkedHashMap<Object,String>(64,.75f,true);
        var removed=new HashSet<Object>();
        for(String dim:List.of("minecraft:overworld","minecraft:the_nether"))for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)for(int y=-128;y<=127;y++){
            var key=section(dim,x,y,z);actual.put(key,"a");other.put(key,"a");
            if(dim.equals("minecraft:overworld")&&x==-1&&z==2)removed.add(key);
        }
        var touched=section("minecraft:overworld",2,14,-2);actual.get(touched);other.get(touched);
        actual.put(touched,"b");other.put(touched,"b");
        invalidate(actual,"minecraft:overworld",-1,2);other.keySet().removeAll(removed);
        assertEquals(other,actual);assertEquals(new ArrayList<>(other.keySet()),new ArrayList<>(actual.keySet()));
        assertEquals(49,columns(actual).size());
        invalidate(actual,"minecraft:overworld",-1,2);assertEquals(other,actual,"repeat invalidation is harmless");
    }
    @Test void individualInvalidationAndClearCannotLeaveStaleIndexMembers()throws Exception{
        var actual=map();var first=section("minecraft:overworld",3,5,-7);var second=section("minecraft:overworld",3,6,-7);
        actual.put(first,"a");actual.put(second,"b");actual.remove(first);assertEquals(1,columns(actual).size());
        actual.remove(second);assertTrue(columns(actual).isEmpty());
        actual.put(first,"c");actual.clear();assertTrue(columns(actual).isEmpty());
        actual.put(second,"d");invalidate(actual,"minecraft:overworld",3,-7);assertTrue(actual.isEmpty());
    }
    @Test @SuppressWarnings("unchecked") void actualEvictionPolicyStillBoundsBothMapAndColumnIndex()throws Exception{
        var f=ClientBuildingCache.class.getDeclaredField("appliedHashes");f.setAccessible(true);var actual=(Map<Object,String>)f.get(null);
        assertTrue(actual.isEmpty());var remember=ClientBuildingCache.class.getDeclaredMethod("rememberApplied",nested("Section"),String.class);remember.setAccessible(true);
        try{
            for(int x=0;x<32768;x++)remember.invoke(null,section("minecraft:overworld",x,0,0),"a");
            actual.get(section("minecraft:overworld",0,0,0));
            remember.invoke(null,section("minecraft:overworld",32768,0,0),"b");
            assertEquals(32768,actual.size());assertEquals(32768,columns(actual).size());
            assertTrue(actual.containsKey(section("minecraft:overworld",0,0,0)));
            assertFalse(actual.containsKey(section("minecraft:overworld",1,0,0)));
            invalidate(actual,"minecraft:overworld",1,0);assertEquals(32768,actual.size());
            invalidate(actual,"minecraft:overworld",0,0);assertEquals(32767,actual.size());
        }finally{actual.clear();}
    }
}
