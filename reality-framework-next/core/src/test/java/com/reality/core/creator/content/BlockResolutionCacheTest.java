package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BlockResolutionCacheTest {
    private static final UUID ROOT=UUID.randomUUID(),CHANGED=UUID.randomUUID();
    private static BlockBlueprint block(UUID id,String appearance){
        var test=new CanvasItemProgram.Test(StudioDataInput.variable(VariableDomain.PLAYER,"test:score"),">",StudioDataInput.constant(5));
        var root=new CanvasItemProgram.Node(ROOT,"基础","minecraft:stone",null,true,List.of(),0,List.of(new CanvasItemProgram.Edge(1,true)));
        var check=new CanvasItemProgram.Node(UUID.randomUUID(),"检查",null,null,true,List.of(test),1,List.of(new CanvasItemProgram.Edge(2,true)));
        var changed=new CanvasItemProgram.Node(CHANGED,"变化",appearance,null,true,List.of(),0,List.of());
        return new BlockBlueprint(id,new CanvasItemProgram(List.of(root,check,changed)),Map.of(),Map.of());
    }
    private record Context(Double score) implements StudioDataInput.Context {
        public boolean available(VariableDomain d){return d==VariableDomain.PLAYER;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return score==null?OptionalDouble.empty():OptionalDouble.of(score);}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
    }
    @Test void manyInstancesShareEvaluationButPlayersAndHotEditsStayIndependent(){
        var id=UUID.randomUUID();var block=block(id,"minecraft:dirt");var cache=new BlockResolutionCache(4,4);
        for(int i=0;i<10000;i++)assertEquals("minecraft:dirt",cache.resolve(block,new Context(10d)).appearance());
        assertEquals(1,cache.evaluations());assertEquals(9999,cache.hits());
        assertEquals("minecraft:stone",cache.resolve(block,new Context(0d)).appearance());assertEquals(2,cache.evaluations());
        assertEquals("minecraft:dirt",cache.resolve(block,new Context(10d)).appearance());
        var edit=block(id,"minecraft:gold_block");assertEquals("minecraft:gold_block",cache.resolve(edit,new Context(10d)).appearance());assertEquals(3,cache.evaluations());
    }
    @Test void boundedAndMissingIsNotZero(){
        var cache=new BlockResolutionCache(2,2);var block=block(UUID.randomUUID(),"minecraft:dirt");
        cache.resolve(block,new Context(null));cache.resolve(block,new Context(0d));assertEquals(2,cache.evaluations());
        for(int i=0;i<10;i++)cache.resolve(block,new Context((double)i));assertTrue(cache.size()<=2);
        cache.resolve(block(UUID.randomUUID(),"minecraft:dirt"),new Context(1d));cache.resolve(block(UUID.randomUUID(),"minecraft:dirt"),new Context(1d));assertTrue(cache.size()<=4);
        cache.clear();assertEquals(0,cache.size());assertEquals(0,cache.evaluations());
    }
    @Test void sameFlowIdentityWithDifferentInstanceDefinitionsDoesNotAliasOrThrash(){
        var id=UUID.randomUUID();var template=block(id,"minecraft:dirt");var override=block(id,"minecraft:gold_block");var cache=new BlockResolutionCache(4,4);
        for(int i=0;i<10000;i++){assertEquals("minecraft:dirt",cache.resolve(template,new Context(10d)).appearance());assertEquals("minecraft:gold_block",cache.resolve(override,new Context(10d)).appearance());}
        assertEquals(2,cache.evaluations());assertEquals(19998,cache.hits());assertEquals(id,override.id());
    }
}
