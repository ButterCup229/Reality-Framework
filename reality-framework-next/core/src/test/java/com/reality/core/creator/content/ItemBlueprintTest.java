package com.reality.core.creator.content;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ItemBlueprintTest {
    private ItemBlueprint.Food food(int n,float s){return new ItemBlueprint.Food(n,s,32,false,true);}
    @Test void identityAndAppearanceDoNotAttachBehavior(){var a=ItemBlueprint.create();var b=ItemBlueprint.create();assertNotEquals(a.id(),b.id());assertEquals("minecraft:dirt",a.appearance());assertNull(a.capabilities().food());assertTrue(a.eventKey().startsWith("reality:crafted/"));}
    @Test void extremeAmountsArePreserved(){var f=food(Integer.MAX_VALUE,-Float.MAX_VALUE);assertEquals(Integer.MAX_VALUE,f.nutrition());assertEquals(-Float.MAX_VALUE,f.saturation());assertEquals(Integer.MAX_VALUE,new ItemBlueprint.Food(0,0,Integer.MAX_VALUE,false,false).useTicks());}
    @Test void invalidFloatingPointIsRejected(){for(float n:new float[]{Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY})assertThrows(IllegalArgumentException.class,()->food(1,n));}
    @Test void positiveDurationRequired(){assertThrows(IllegalArgumentException.class,()->new ItemBlueprint.Food(0,0,0,false,false));assertThrows(IllegalArgumentException.class,()->new ItemBlueprint.Food(0,0,-1,false,false));}
    @Test void requiredIdentityAndText(){assertThrows(NullPointerException.class,()->new ItemBlueprint(null,"x","minecraft:dirt","",ItemBlueprint.Capabilities.empty()));assertThrows(IllegalArgumentException.class,()->new ItemBlueprint(UUID.randomUUID()," ","minecraft:dirt","",ItemBlueprint.Capabilities.empty()));}
    @Test void invalidAppearanceRejected(){assertThrows(IllegalArgumentException.class,()->new ItemBlueprint(UUID.randomUUID(),"x","bad id","",ItemBlueprint.Capabilities.empty()));}
    @Test void restoresAmountsNotMultiplier(){assertEquals(new FoodSettlement.Result(14,5),FoodSettlement.apply(10,2,food(4,3)));}
    @Test void negativeAmountsCanDecrease(){assertEquals(new FoodSettlement.Result(8,1),FoodSettlement.apply(10,3,food(-2,-2)));}
    @Test void positiveOverflowCannotWrap(){assertEquals(new FoodSettlement.Result(20,20),FoodSettlement.apply(10,3,food(Integer.MAX_VALUE,Float.MAX_VALUE)));}
    @Test void negativeOverflowCannotWrap(){assertEquals(new FoodSettlement.Result(0,0),FoodSettlement.apply(10,3,food(Integer.MIN_VALUE,-Float.MAX_VALUE)));}
    @Test void saturationLimitedByActualHunger(){assertEquals(new FoodSettlement.Result(2,2),FoodSettlement.apply(10,8,food(-8,0)));}
    @Test void invalidStateRejected(){assertThrows(IllegalArgumentException.class,()->FoodSettlement.apply(10,Float.NaN,food(1,1)));}
}
