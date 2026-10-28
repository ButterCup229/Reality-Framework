package com.reality.core.creator.effect;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CanvasNativeAttributesTest {
    static CanvasEventProgram.Effect e(String op,String key,double value,int priority){return new CanvasEventProgram.Effect(op,VariableDomain.PLAYER,key,value,priority);}
    @Test void exactNativeBoundsAndInvalidNumbers(){
        for(var entry:CanvasNativeAttributes.ATTRIBUTES.entrySet()){
            assertDoesNotThrow(()->e("attribute_set",entry.getKey(),entry.getValue().min(),0));
            assertDoesNotThrow(()->e("attribute_set",entry.getKey(),entry.getValue().max(),0));
            assertThrows(IllegalArgumentException.class,()->e("attribute_set",entry.getKey(),entry.getValue().max()+1,0));
        }
        for(double bad:new double[]{0,-1,Double.NaN,Double.POSITIVE_INFINITY,Double.MAX_VALUE})assertThrows(IllegalArgumentException.class,()->e("damage",null,bad,0));
        assertThrows(IllegalArgumentException.class,()->e("food_add",null,.5,0));
        assertThrows(IllegalArgumentException.class,()->e("food_set",null,21,0));
        assertThrows(IllegalArgumentException.class,()->e("attribute_set","unknown",1,0));
    }
    @Test void sameOperationSumsButDifferentHealthActionsNeedPriority(){
        assertEquals(5,CanvasNativeAttributes.resolve(List.of(e("damage",null,2,0),e("damage",null,3,1))).getFirst().value());
        assertEquals(.3,CanvasNativeAttributes.resolve(List.of(e("attribute_add","movement_speed",.1,0),e("attribute_add","movement_speed",.2,0))).getFirst().value());
        assertThrows(IllegalArgumentException.class,()->CanvasNativeAttributes.resolve(List.of(e("damage",null,2,0),e("heal",null,3,0))));
        assertEquals("heal",CanvasNativeAttributes.resolve(List.of(e("damage",null,2,0),e("heal",null,3,1))).getFirst().operation());
        assertEquals(3,CanvasNativeAttributes.resolve(List.of(e("damage",null,1,0),e("food_add",null,-1,0),e("attribute_set","max_health",30,0))).size());
    }
    @Test void rolesAndPayloadsCannotBorrowWorldOrObserver(){
        assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram.Effect("damage",VariableDomain.WORLD,null,1,0));
        assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram.Effect("heal",VariableDomain.PLAYER,null,1,0,null,"n",StudioDataInput.Role.OBSERVER));
        assertThrows(IllegalArgumentException.class,()->e("heal","db:health",1,0));
    }
}
