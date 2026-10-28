package com.reality.neoforge.creator.editor;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasObjectChangeWatch;
import com.reality.neoforge.creator.content.ContentDefinitionValidation;

import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityDefinitionValidationTest {
    private static final UUID ROOT=UUID.randomUUID();
    private static EntityBlueprint entity(Map<String,Double> initial,List<CanvasEntityEvent> events){
        var root=new CanvasItemProgram.Node(ROOT,"根","minecraft:pig",null,true,List.of(),0,List.of());
        return new EntityBlueprint(UUID.randomUUID(),"生物","minecraft:pig",new CanvasItemProgram(List.of(root)),Map.of(ROOT,EntityBlueprint.Properties.defaults()),initial,events);
    }
    private static VariableDefinition variable(String id,VariableDomain domain){return new VariableDefinition(VariableId.parse(id),id,VariableType.FLOAT,0,100,0,"",domain,true,true);}
    private static void validate(EntityBlueprint entity,VariableDefinition... definitions){
        var index=new HashMap<VariableId,VariableDefinition>();for(var definition:definitions)index.put(definition.id(),definition);
        ContentDefinitionValidation.validateEntityVariables(entity,id->Optional.ofNullable(index.get(id)));
    }
    private static CanvasEntityEvent effect(String id,VariableDomain domain){
        var effect=new CanvasEventProgram.Effect("add",domain,id,1,0);
        var node=new CanvasEventProgram.Node(List.of(),true,0,effect,List.of());
        return new CanvasEntityEvent(new CanvasEventProgram(ROOT,EventType.ON_INTERACT,List.of(node),UUID.randomUUID(),null),new CanvasEntityEvent.Players("user",null));
    }
    @Test void initialValuesMustFitRealExistingDefinitionsWithoutSilentClamping(){
        var definition=variable("test:health",VariableDomain.ENTITY);
        assertDoesNotThrow(()->validate(entity(Map.of("test:health",20d),List.of()),definition));
        assertThrows(IllegalArgumentException.class,()->validate(entity(Map.of("test:health",101d),List.of()),definition));
        assertThrows(IllegalArgumentException.class,()->validate(entity(Map.of("test:health",20d),List.of()),variable("test:health",VariableDomain.PLAYER)));
        assertThrows(IllegalArgumentException.class,()->validate(entity(Map.of("test:health",20d),List.of())));
        var unbounded=new VariableDefinition(definition.id(),"未设范围",VariableType.FLOAT,0,1,0,"",VariableDomain.ENTITY,false,false);
        assertDoesNotThrow(()->validate(entity(Map.of("test:health",1e30),List.of()),unbounded));
    }
    @Test void effectOnlyVariableCannotBypassExistenceOrDomainValidation(){
        var entity=entity(Map.of(),List.of(effect("test:world",VariableDomain.WORLD)));
        assertThrows(IllegalArgumentException.class,()->validate(entity));
        assertThrows(IllegalArgumentException.class,()->validate(entity,variable("test:world",VariableDomain.ENTITY)));
        assertDoesNotThrow(()->validate(entity,variable("test:world",VariableDomain.WORLD)));
    }
    @Test void changeWatchVariablesAreValidatedEvenWithoutVisualOrEffectReferences(){
        var watch=new CanvasObjectChangeWatch(false,List.of(StudioDataInput.variable(VariableDomain.ENTITY,"test:self")));
        var node=new CanvasEventProgram.Node(List.of(),true,0,null,List.of());
        var program=new CanvasEventProgram(ROOT,EventType.VARIABLE_CHANGED,List.of(node),UUID.randomUUID(),null,null,null,null,watch);
        var entity=entity(Map.of(),List.of(new CanvasEntityEvent(program,new CanvasEntityEvent.Players("none",null))));
        assertThrows(IllegalArgumentException.class,()->validate(entity));
        assertDoesNotThrow(()->validate(entity,variable("test:self",VariableDomain.ENTITY)));
    }
    @Test void nativeStatusIsNotMisreadAsANullVariableReference(){
        var status=new CanvasEventProgram.NativeStatus("minecraft:strength",100,1,true);
        var effect=new CanvasEventProgram.Effect("status",VariableDomain.PLAYER,null,0,0,null,null,null,null,status);
        var program=new CanvasEventProgram(ROOT,EventType.ON_INTERACT,List.of(new CanvasEventProgram.Node(List.of(),true,0,effect,List.of())),UUID.randomUUID(),null);
        assertDoesNotThrow(()->validate(entity(Map.of(),List.of(new CanvasEntityEvent(program,new CanvasEntityEvent.Players("user",null))))));
    }
}
