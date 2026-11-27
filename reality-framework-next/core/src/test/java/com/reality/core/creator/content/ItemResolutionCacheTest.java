package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemResolutionCacheTest {
    private static final StudioDataInput.Context EMPTY=new StudioDataInput.Context(){
        public boolean available(VariableDomain domain){return false;}
        public OptionalDouble variable(VariableDomain domain,VariableId id){return OptionalDouble.empty();}
        public OptionalDouble builtin(VariableDomain domain,String id){return OptionalDouble.empty();}
    };
    private static ItemBlueprint item(UUID id,String appearance){return new ItemBlueprint(id,"物品",appearance,"",ItemBlueprint.Capabilities.empty());}
    @Test void sameTemplateOverlaysHaveIndependentHotCaches(){
        UUID template=UUID.randomUUID();var a=item(template,"minecraft:stone");var b=item(template,"minecraft:apple");var cache=new ItemResolutionCache(2,4);
        for(int i=0;i<20;i++){
            assertEquals("minecraft:stone",cache.resolve(a,EMPTY).appearance());
            assertEquals("minecraft:apple",cache.resolve(b,EMPTY).appearance());
        }
        assertEquals(2,cache.evaluations());assertEquals(38,cache.hits());assertEquals(2,cache.size());
    }
    @Test void logicalEqualityDoesNotBorrowADifferentAcceptedObject(){
        UUID template=UUID.randomUUID();var a=item(template,"minecraft:stone");var b=item(template,"minecraft:stone");assertEquals(a,b);
        var cache=new ItemResolutionCache(2,4);cache.resolve(a,EMPTY);cache.resolve(b,EMPTY);cache.resolve(a,EMPTY);
        assertEquals(2,cache.evaluations());assertEquals(1,cache.hits());
    }
    @Test void definitionLimitStillEvictsLeastRecentlyUsed(){
        UUID template=UUID.randomUUID();var a=item(template,"minecraft:stone");var b=item(template,"minecraft:apple");var c=item(template,"minecraft:bread");var cache=new ItemResolutionCache(2,4);
        cache.resolve(a,EMPTY);cache.resolve(b,EMPTY);cache.resolve(a,EMPTY);cache.resolve(c,EMPTY);cache.resolve(a,EMPTY);cache.resolve(b,EMPTY);
        assertEquals(4,cache.evaluations());assertEquals(2,cache.hits());assertEquals(2,cache.size());
    }
    @Test void clearReleasesRetiredDefinitions(){
        var cache=new ItemResolutionCache(2,4);var item=item(UUID.randomUUID(),"minecraft:stone");cache.resolve(item,EMPTY);cache.clear();
        assertEquals(0,cache.size());assertEquals(0,cache.evaluations());assertEquals(0,cache.hits());
        cache.resolve(item,EMPTY);assertEquals(1,cache.evaluations());
    }
    @Test void staticHeldAndGroundFormsShareTheVariantLimitButKeepDistinctKeys() {
        var cache = new ItemResolutionCache(1, 1);
        var item = item(UUID.randomUUID(), "minecraft:stick");
        cache.resolve(item, EMPTY, ItemBlueprint.Form.HELD);
        cache.resolve(item, EMPTY, ItemBlueprint.Form.HELD);
        cache.resolve(item, EMPTY, ItemBlueprint.Form.GROUND);
        cache.resolve(item, EMPTY, ItemBlueprint.Form.HELD);
        assertEquals(1, cache.size());
        assertEquals(1, cache.hits());
        assertEquals(3, cache.evaluations());
    }
}
