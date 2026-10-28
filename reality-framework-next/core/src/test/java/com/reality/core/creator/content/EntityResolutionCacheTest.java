package com.reality.core.creator.content;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityResolutionCacheTest {
    private static final UUID ROOT=UUID.randomUUID(),CHANGED=UUID.randomUUID();
    private static final VisualAssetReference TEXTURE=new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE,"reality:external/"+"a".repeat(64)+"/"+"b".repeat(64)+".png","b".repeat(64),64,32);
    private static EntityBlueprint entity(UUID id,String appearance,VisualAssetReference texture){
        var test=new CanvasItemProgram.Test(StudioDataInput.variable(VariableDomain.PLAYER,"test:score"),">",StudioDataInput.constant(5));
        var root=new CanvasItemProgram.Node(ROOT,"基础","minecraft:pig",null,true,List.of(),0,List.of(new CanvasItemProgram.Edge(1,true)));
        var check=new CanvasItemProgram.Node(UUID.randomUUID(),"检查",null,null,true,List.of(test),1,List.of(new CanvasItemProgram.Edge(2,true)));
        var changed=new CanvasItemProgram.Node(CHANGED,"变化",appearance,null,true,List.of(),0,List.of(),null,null,null,texture);
        return new EntityBlueprint(id,"生物","minecraft:pig",new CanvasItemProgram(List.of(root,check,changed)),Map.of(ROOT,EntityBlueprint.Properties.defaults(),CHANGED,EntityBlueprint.Properties.defaults()),Map.of());
    }
    private record Context(boolean present,Double score) implements StudioDataInput.Context {
        public boolean available(VariableDomain d){return present&&d==VariableDomain.PLAYER;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return score==null?OptionalDouble.empty():OptionalDouble.of(score);}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
    }
    @Test void entityTextureResolvesThroughActualCacheWithoutWeakeningItemBoundary(){
        var entity=entity(UUID.randomUUID(),"minecraft:sheep",TEXTURE);var cache=new EntityResolutionCache(4,4);
        assertEquals(List.of(StudioDataInput.variable(VariableDomain.PLAYER,"test:score")),cache.references(entity));
        assertEquals(TEXTURE,cache.resolve(entity,new Context(true,10d)).visualAsset());
        assertNull(cache.resolve(entity,new Context(true,0d)).visualAsset());
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprint(entity.id(),entity.name(),entity.baseType(),"",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),entity.canvas()));
    }
    @Test void alternatingOverridesKeepTheirIdentityAndWarmEntries(){
        var id=UUID.randomUUID();var base=entity(id,"minecraft:sheep",TEXTURE);var override=entity(id,"minecraft:cow",null);var cache=new EntityResolutionCache(4,4);
        for(int i=0;i<1000;i++){
            assertEquals("minecraft:sheep",cache.resolve(base,new Context(true,10d)).appearance());
            assertEquals("minecraft:cow",cache.resolve(override,new Context(true,10d)).appearance());
        }
        assertEquals(id,override.id());assertEquals(2,cache.evaluations());assertEquals(1998,cache.hits());
    }
    @Test void absentPlayerMissingValueAndExplicitZeroAreNotAliased(){
        var entity=entity(UUID.randomUUID(),"minecraft:sheep",TEXTURE);var cache=new EntityResolutionCache(4,4);
        for(var input:List.of(new Context(false,null),new Context(true,null),new Context(true,0d),new Context(true,10d)))cache.resolve(entity,input);
        assertEquals(4,cache.evaluations());assertEquals("minecraft:pig",cache.resolve(entity,new Context(false,10d)).appearance());
    }
    @Test void snapshotsReadEachValueOnlyOnceAndIgnoreUnrelatedChanges(){
        var entity=entity(UUID.randomUUID(),"minecraft:sheep",TEXTURE);var reads=new int[1];var cache=new EntityResolutionCache(4,4);
        var input=new StudioDataInput.Context(){
            public boolean available(VariableDomain d){return true;}
            public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(++reads[0]==1?10:0);}
            public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
        };
        assertEquals("minecraft:sheep",cache.resolve(entity,input).appearance());assertEquals(1,reads[0]);
        assertEquals("minecraft:sheep",cache.resolve(entity,new Context(true,10d)).appearance());assertEquals(1,cache.evaluations());
    }
    @Test void boundedAcrossVariantsAndSameIdDefinitionsAndClearResetsCounters(){
        var cache=new EntityResolutionCache(2,2);var id=UUID.randomUUID();var first=entity(id,"minecraft:sheep",TEXTURE);
        for(int i=0;i<10;i++)cache.resolve(first,new Context(true,(double)i));assertEquals(2,cache.size());
        var second=entity(id,"minecraft:cow",null);cache.resolve(second,new Context(true,8d));cache.resolve(first,new Context(true,9d));
        cache.resolve(entity(id,"minecraft:chicken",null),new Context(true,9d));assertTrue(cache.size()<=4);
        var count=cache.evaluations();cache.resolve(second,new Context(true,8d));assertEquals(count+1,cache.evaluations());
        cache.clear();assertEquals(0,cache.size());assertEquals(0,cache.hits());assertEquals(0,cache.evaluations());
        assertThrows(IllegalArgumentException.class,()->new EntityResolutionCache(0,1));
    }
}
