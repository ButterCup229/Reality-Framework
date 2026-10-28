package com.reality.core.creator.trigger;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasBudgetDisplayTest {
    private CanvasTimeBudget value(){return new CanvasTimeBudget("pause_ready","player","tick",10,.1,.5,2,1,.5);}
    @Test void disclosureIsExplicitAndReadinessIncludesCost(){
        var privateBinding=new CanvasTimeBudgetBinding(true,"test:charge","储量",value());
        assertNull(privateBinding.display());assertFalse(privateBinding.playerVisible());
        assertThrows(IllegalArgumentException.class,()->CanvasBudgetDisplay.of("item",UUID.randomUUID(),"物品",privateBinding,value().start(0)));
        var shown=new CanvasTimeBudgetBinding(true,"test:charge","储量",value(),true);var row=CanvasBudgetDisplay.of("item",UUID.randomUUID(),"主手",shown,value().start(0));
        assertEquals("0.5 / 2",row.formatted());assertFalse(row.ready(),"threshold alone is not enough to pay the independent cost");
        assertEquals(privateBinding,shown.privateDefinition());
        assertFalse(new CanvasTimeBudgetBinding(false,"test:charge","储量",value(),true).playerVisible());
    }
    @Test void sourceKindsOriginalsAndBindingsNeverShareAPin(){
        UUID source=UUID.randomUUID();var first=new CanvasBudgetDisplay.Key("item",source,"test:charge");
        assertEquals(first,CanvasBudgetDisplay.Key.fromPin(first.pin()));
        assertNotEquals(first,new CanvasBudgetDisplay.Key("rule",source,"test:charge"));
        assertNotEquals(first,new CanvasBudgetDisplay.Key("item",UUID.randomUUID(),"test:charge"));
        assertNotEquals(first,new CanvasBudgetDisplay.Key("item",source,"test:other"));
        for(String pin:List.of("","item|bad|test:x","player|"+source+"|test:x",first.pin()+"|x"))assertThrows(RuntimeException.class,()->CanvasBudgetDisplay.Key.fromPin(pin));
    }
    @Test void invalidNumbersDuplicateRowsAndOversizedCollectionsAreRejected(){
        var key=new CanvasBudgetDisplay.Key("block",UUID.randomUUID(),"test:x");
        for(double balance:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-1,3})assertThrows(IllegalArgumentException.class,()->new CanvasBudgetDisplay(key,"source","name",false,balance,2,false));
        var row=new CanvasBudgetDisplay(key,"source","name",false,.25,2,false);
        assertThrows(IllegalArgumentException.class,()->CanvasBudgetDisplay.validate(List.of(row,row)));
        assertThrows(IllegalArgumentException.class,()->CanvasBudgetDisplay.validate(Collections.nCopies(257,row)));
        assertThrows(IllegalArgumentException.class,()->new CanvasBudgetDisplay(key,"source\nname","name",false,0,2,false));
    }
    @Test void displayRemovesFormattingControlsAndBoundsNumbersWithoutChangingValue(){
        var b=new CanvasTimeBudgetBinding(true,"test:x","储\n量§",value(),true);
        var row=CanvasBudgetDisplay.of("entity",UUID.randomUUID(),"§来源\n"+"很长".repeat(100),b,value().start(0));
        assertTrue(row.sourceName().length()<=160);assertEquals("储量",row.name());assertEquals(.5,row.balance());
        var huge=new CanvasBudgetDisplay(row.key(),"来源","储量",true,1e200,1e300,false);assertTrue(huge.formatted().length()<30);assertEquals(1e200,huge.balance());
    }
}
