package com.reality.common.creator.variables;

import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class VariableInspectionTest {
    private static VariableDefinition definition(String id,String name,VariableDomain domain){return new VariableDefinition(VariableId.parse(id),name,VariableType.FLOAT,-100,100,7,"",domain,true,true);}
    @Test void distinguishesMissingZeroAndEffectiveValueWithoutWriting(){
        var d=definition("qa:x","测试",VariableDomain.WORLD);var base=new HashMap<VariableId,Double>();
        assertNull(VariableInspection.read(List.of(d),VariableDomain.WORLD,base,Map.of(),"测试").getFirst().base());assertTrue(base.isEmpty());
        base.put(d.id(),0d);var row=VariableInspection.read(List.of(d),VariableDomain.WORLD,base,Map.of(d.id(),10d),"qa:x").getFirst();
        assertEquals(0d,row.base());assertEquals(10d,row.effective());assertEquals(0d,base.get(d.id()));
    }
    @Test void resolvesUniqueNamesFiltersDomainAndRejectsAmbiguousNames(){
        var a=definition("qa:a","理智",VariableDomain.PLAYER);var b=definition("qa:b","理智",VariableDomain.PLAYER);var w=definition("qa:w","时代",VariableDomain.WORLD);
        assertThrows(IllegalArgumentException.class,()->VariableInspection.read(List.of(a,b,w),VariableDomain.PLAYER,Map.of(),Map.of(),"理智"));
        assertThrows(IllegalArgumentException.class,()->VariableInspection.read(List.of(a,b,w),VariableDomain.PLAYER,Map.of(),Map.of(),"qa:w"));
        assertEquals(a.id(),VariableInspection.read(List.of(a,b),VariableDomain.PLAYER,Map.of(),Map.of(),"qa:a").getFirst().id());
        assertEquals(1,VariableInspection.read(List.of(a,w),VariableDomain.WORLD,Map.of(),Map.of(),"").size());
    }
}
