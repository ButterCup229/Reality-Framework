package com.reality.common.creator.authoring;
import com.reality.common.creator.script.PhysicalScriptPrograms;

import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PhysicalScriptProgramsTest {
    static final String PRIVATE_SOURCE="// private source marker\nactor.add('qa:secret', 2);";
    static CanvasJavaScript script(UUID id,String source){
        var access=new CanvasJavaScript.Access(Map.of("qa:secret",new CanvasJavaScript.Binding("qa:secret",VariableDomain.PLAYER)),Set.of("qa:secret"),Set.of("qa:secret"),Set.of(),Set.of());
        return new CanvasJavaScript(id,source,Map.of("actor",access));
    }
    static CanvasEventProgram program(UUID owner,EventType event,CanvasJavaScript script){
        return new CanvasEventProgram(owner,event,List.of(
            new CanvasEventProgram.Node(List.of(),true,0,null,List.of(new CanvasItemProgram.Edge(1,true)),null,true,null),
            new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,false,script)),UUID.randomUUID(),null);
    }
    static ExternalContentCompiler.Product product(List<CanvasEventProgram> programs){
        UUID owner=programs.getFirst().owner();
        var canvas=new CanvasItemProgram(List.of(new CanvasItemProgram.Node(owner,"外观","minecraft:apple",null,true,List.of(),0,List.of())));
        var item=new ItemBlueprint(UUID.randomUUID(),"代码物品","minecraft:apple","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),canvas,programs,Map.of());
        return new ExternalContentCompiler.Product(item.id(),item.name(),"item",item.appearance(),item);
    }
    @Test void sharedCodeIsValidatedOnceAndConflictingIdentityIsRejected(){
        var code=script(UUID.randomUUID(),PRIVATE_SOURCE);var owner=UUID.randomUUID();
        var p=product(List.of(program(owner,EventType.ON_USE_AIR,code),program(owner,EventType.ON_DAMAGE,code)));
        assertEquals(2,PhysicalScriptPrograms.programs(p).size());assertEquals(List.of(code),PhysicalScriptPrograms.scripts(p));
        var other=script(code.id(),"actor.add('qa:secret', 3);");
        assertThrows(IllegalArgumentException.class,()->PhysicalScriptPrograms.scripts(product(List.of(program(owner,EventType.ON_USE_AIR,code),program(owner,EventType.ON_DAMAGE,other)))));
    }
    @Test void placementsAreIncludedInSyntaxAuthorityAndPublicViewRemovesAllCode(){
        var owner=UUID.randomUUID();var hand=program(owner,EventType.ON_USE_AIR,script(UUID.randomUUID(),PRIVATE_SOURCE));var base=product(List.of(hand));
        var blockOwner=UUID.randomUUID();var canvas=new CanvasItemProgram(List.of(new CanvasItemProgram.Node(blockOwner,"放置","minecraft:stone",null,true,List.of(),0,List.of())));
        var code=script(UUID.randomUUID(),"// placement private marker\nactor.add('qa:secret', 3);");
        var placed=program(blockOwner,EventType.ON_INTERACT,code);
        var block=new BlockBlueprint(UUID.randomUUID(),canvas,Map.of(),Map.of(),List.of(new CanvasBlockEvent(placed,new CanvasBlockEvent.Players("user",null))));
        var i=base.item();var item=new ItemBlueprint(i.id(),i.name(),i.appearance(),i.description(),i.capabilities(),i.states(),i.initialValues(),i.layout(),i.canvas(),i.events(),Map.of(owner,block));
        var p=new ExternalContentCompiler.Product(item.id(),item.name(),"item",item.appearance(),item);
        assertEquals(Set.of(hand.nodes().getLast().script(),code),Set.copyOf(PhysicalScriptPrograms.scripts(p)));
        var view=ItemDefinitionProjection.create(item);assertTrue(ItemDefinitionProjection.isPublic(view));
        String encoded=com.reality.common.creator.schema.CreatorJson.JSON.toJson(view);assertFalse(encoded.contains("private marker"));assertFalse(encoded.contains("private source marker"));assertFalse(encoded.contains("qa:secret"));
        assertTrue(item.events().getFirst().nodes().getLast().script().source().contains("private source marker"),"public projection must not mutate original server code");
    }
    @Test void totalCodeLimitCannotBeBypassedBySplittingIntoEvents(){
        var owner=UUID.randomUUID();var programs=new ArrayList<CanvasEventProgram>();
        for(int i=0;i<17;i++)programs.add(program(owner,EventType.ON_USE_AIR,script(UUID.randomUUID(),PRIVATE_SOURCE)));
        assertThrows(IllegalArgumentException.class,()->PhysicalScriptPrograms.scripts(product(programs)));
    }
    @Test void temporaryItemSelfMappingsAreRemappedWithoutRewritingJavaScriptOrOtherRoles(){
        var actor=script(UUID.randomUUID(),PRIVATE_SOURCE).permissions("actor");
        var own=new CanvasJavaScript.Access(Map.of("source.alias",new CanvasJavaScript.Binding("qa:own",VariableDomain.ITEM)),Set.of("source.alias"),Set.of("source.alias"),Set.of(),Set.of("qa:buff"));
        var code=new CanvasJavaScript(UUID.randomUUID(),"self.add('source.alias', -1);",Map.of("actor",actor,"self",own));
        for(var domain:List.of(VariableDomain.BLOCK,VariableDomain.ENTITY)){
            var mapped=ExternalObjectEventCompiler.remapScript(code,Set.of("qa:own"),domain);
            assertEquals(domain,mapped.permissions("self").variables().get("source.alias").domain());assertEquals(code.source(),mapped.source());assertEquals(code.id(),mapped.id());assertEquals(actor,mapped.permissions("actor"));assertEquals(own.read(),mapped.permissions("self").read());assertEquals(own.write(),mapped.permissions("self").write());assertEquals(own.buffs(),mapped.permissions("self").buffs());
        }
        assertEquals(VariableDomain.ITEM,own.variables().get("source.alias").domain());
        assertThrows(IllegalArgumentException.class,()->ExternalObjectEventCompiler.remapScript(code,Set.of(),VariableDomain.BLOCK));
    }
}
