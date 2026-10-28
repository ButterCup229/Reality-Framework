package com.reality.core.creator.effect;

import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerBehaviorAction;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.TemporaryModifier;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasStatusPresentationTest {
    @Test void acceptsOnlyRegistryOrResourcePackIcons(){
        for(String icon:List.of("","item:minecraft:apple","item:custom:tools/hammer","texture:custom:textures/gui/power.png"))assertDoesNotThrow(()->new CanvasStatusPresentation(true,"力量","完整描述",icon));
        for(String icon:List.of("https://host/a.png","file:///C:/a.png","C:\\a.png","texture:minecraft:../secret.png","texture:minecraft:other/a.png","texture:minecraft:textures/a.jpg","item:minecraft:../secret"))assertThrows(IllegalArgumentException.class,()->new CanvasStatusPresentation(true,"x","",icon),icon);
        assertThrows(IllegalArgumentException.class,()->new CanvasStatusPresentation(true,"x".repeat(129),"",""));
    }
    @Test void absentOrHiddenPresentationDoesNotChangeBuffValue(){
        assertNull(new CanvasEventProgram.Status("test:s",20,true).presentation());
        assertNull(new CanvasEventProgram.NativeStatus("minecraft:speed",20,1,true).presentation());
        assertFalse(CanvasStatusPresentation.shown(null));
        var hidden=new CanvasStatusPresentation(false,"隐形加成","","item:minecraft:apple");
        assertFalse(CanvasStatusPresentation.shown(hidden));var id=VariableId.parse("test:value");
        assertEquals(12,TemporaryModifier.value(List.of(new TemporaryModifier("test:s",id.toString(),2,10,null,hidden)),id,10,1));
    }
    @Test void displayRowsRejectDuplicatesAndExpireWithoutChangingEffects(){
        var row=new CanvasStatusDisplay("own","buff","自定义名称","描述","",20,0);
        assertFalse(row.expired(19));assertTrue(row.expired(20));assertThrows(IllegalArgumentException.class,()->CanvasStatusDisplay.validate(List.of(row,row)));
        assertFalse(new CanvasStatusDisplay("behavior","behavior","禁止交互","","",-1,0).expired(Long.MAX_VALUE));
        var huge=new ArrayList<CanvasStatusDisplay>();for(int i=0;i<40;i++)huge.add(new CanvasStatusDisplay("id"+i,"buff","名称","x".repeat(1024),"",20,0));
        assertThrows(IllegalArgumentException.class,()->CanvasStatusDisplay.validate(huge));
    }
    @Test void behaviorOutputPreservesDisplayMetadataAndLegacyNull(){
        var p=new CanvasStatusPresentation(true,"暂时不能交互","请等待","item:minecraft:barrier");
        var action=new CanvasPlayerBehaviorAction(UUID.randomUUID(),"n",CanvasPlayerBehavior.Action.INTERACT_BLOCK,false,null,20,p);
        assertEquals(p,action.output(5).node().presentation());assertFalse(action.output(5).node().allowed());
        assertNull(new CanvasPlayerBehaviorAction(UUID.randomUUID(),"n",CanvasPlayerBehavior.Action.JUMP,false,null,20).presentation());
    }
}
