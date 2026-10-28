package com.reality.core.creator.content;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EntitySharedAbilitiesTest {
    @Test void defaultsAreNativeAndNeutral(){
        var attrs=EntitySharedAbilities.Attributes.defaults();assertEquals(1,attrs.movementMultiplier());assertEquals(0,attrs.armorBonus());
        var ai=EntitySharedAbilities.Ai.defaults();assertFalse(ai.controlsMovement());assertEquals(32,ai.range());assertEquals(20,ai.attackIntervalTicks());
        assertTrue(new EntitySharedAbilities(null,null).empty());assertFalse(new EntitySharedAbilities(attrs,null).empty());
    }
    @Test void finiteAttributeAndSafetyLimitsAreStrict(){
        for(double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY}){
            assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Attributes(value,0,0,0,0));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Attributes(1,value,0,0,0));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Attributes(1,0,value,0,0));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Attributes(1,0,0,0,value));
        }
        assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Attributes(-1,0,0,0,0));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Attributes(17,0,0,0,0));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Attributes(1,0,0,2,0));
    }
    @Test void pathSafetyAndIntegralCooldownAreValidated(){
        for(String mode:new String[]{"stationary","follow","flee"})assertTrue(new EntitySharedAbilities.Ai(mode,32,2,1,20).controlsMovement());
        assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Ai("teleport",32,2,1,20));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Ai(null,32,2,1,20));
        assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Ai("native",0,0,1,20));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Ai("native",257,0,1,20));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Ai("follow",10,11,1,20));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Ai("flee",32,2,0,20));assertThrows(IllegalArgumentException.class,()->new EntitySharedAbilities.Ai("native",32,2,1,0));
    }
}
