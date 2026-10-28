package com.reality.common.creator.variables;

import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class VariableCommandValuesTest {
    private VariableDefinition def(String id, String name, VariableDomain domain) {
        return new VariableDefinition(VariableId.parse(id), name, VariableType.FLOAT, -100, 100, 7, "", domain, true, true);
    }
    @Test void identicalNamesAcrossScopesResolveIndependentlyButDuplicateNamesDoNot() {
        var player=def("qa:p","理智",VariableDomain.PLAYER);var world=def("qa:w","理智",VariableDomain.WORLD);
        var other=def("qa:p2","理智",VariableDomain.PLAYER);var definitions=List.of(player,world,other);
        assertEquals(world,VariableCommandValues.resolve(definitions,VariableDomain.WORLD,"理智"));
        assertEquals(player,VariableCommandValues.resolve(definitions,VariableDomain.PLAYER,"qa:p"));
        assertThrows(IllegalArgumentException.class,()->VariableCommandValues.resolve(definitions,VariableDomain.PLAYER,"理智"));
        assertThrows(IllegalArgumentException.class,()->VariableCommandValues.resolve(definitions,VariableDomain.PLAYER,"qa:w"));
        assertThrows(IllegalArgumentException.class,()->VariableCommandValues.resolve(definitions,VariableDomain.WORLD,"missing"));
    }
    @Test void allFiveScopesAndLegacyKeepTheirIdentity() {
        var legacy=def("qa:old","旧值",VariableDomain.LEGACY);
        for(var domain:List.of(VariableDomain.PLAYER,VariableDomain.WORLD,VariableDomain.ITEM,VariableDomain.ENTITY,VariableDomain.BLOCK)) {
            var scoped=def("qa:"+domain.name().toLowerCase(),"含 空格的名称",domain);
            assertEquals(scoped,VariableCommandValues.resolve(List.of(scoped),domain,"含 空格的名称"));
            assertEquals(legacy,VariableCommandValues.resolve(List.of(legacy),domain,"qa:old"));
        }
    }
    @Test void setGrantsButAddDoesNotInventMissingMembershipAndRespectsBounds() {
        var d=def("qa:x","测试",VariableDomain.WORLD);
        assertEquals(0d,VariableCommandValues.next(d,null,"set",0));
        assertEquals(100d,VariableCommandValues.next(d,10d,"set",1000));
        assertEquals(-100d,VariableCommandValues.next(d,10d,"add",-1000));
        assertEquals(12.5,VariableCommandValues.next(d,10d,"add",2.5));
        assertThrows(IllegalArgumentException.class,()->VariableCommandValues.next(d,null,"add",1));
        assertNull(VariableCommandValues.next(d,0d,"remove",0));
        assertEquals(7d,d.defaultValue());
    }
    @Test void invalidInputAndOverflowCannotBecomeDefaultsOrSilentlyClamp() {
        var d=def("qa:x","测试",VariableDomain.PLAYER);
        for(double v:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY})
            assertThrows(IllegalArgumentException.class,()->VariableCommandValues.next(d,10d,"set",v));
        assertThrows(IllegalArgumentException.class,()->VariableCommandValues.next(d,Double.MAX_VALUE,"add",Double.MAX_VALUE));
        assertThrows(IllegalArgumentException.class,()->VariableCommandValues.next(d,10d,"unknown",1));
        var integer=new VariableDefinition(VariableId.parse("qa:int"),"整数",VariableType.INT,-10,10,0,"",VariableDomain.PLAYER,true,true);
        assertEquals(integer.set(2.8),VariableCommandValues.next(integer,null,"set",2.8));
    }
}
