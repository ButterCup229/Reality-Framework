package com.reality.neoforge.client.ui.player;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BudgetPanelModelTest {
    @Test void unavailablePinRemainsRemovableButCannotBecomeAFabricatedZero(){
        var key=new CanvasBudgetDisplay.Key("item",UUID.randomUUID(),"test:charge");
        var row=BudgetPanelModel.rows(List.of(),List.of(key.pin()),"").getFirst();
        assertEquals(key,row.key());assertNull(row.current());assertEquals("暂无可读值",row.formatted());assertFalse(row.ready());
        assertTrue(BudgetPanelModel.rows(List.of(),List.of(key.pin()),"原物品").size()==1);
        assertTrue(BudgetPanelModel.rows(List.of(),List.of(),"").isEmpty());
    }
    @Test void currentAuthorizedValueReplacesPlaceholderWithoutDuplicatingOrBorrowingAnotherOriginal(){
        var key=new CanvasBudgetDisplay.Key("item",UUID.randomUUID(),"test:charge");
        var other=new CanvasBudgetDisplay.Key("item",UUID.randomUUID(),"test:charge");
        var value=new CanvasBudgetDisplay(key,"副手 · 物品","能力储量",false,.5,2,false);
        var rows=BudgetPanelModel.rows(List.of(value),List.of(key.pin(),other.pin()),"");
        assertEquals(2,rows.size());assertEquals(value,rows.getFirst().current());assertNull(rows.getLast().current());
        assertEquals(1,BudgetPanelModel.rows(List.of(value),List.of(key.pin(),other.pin()),"能力储量").size());
    }
}
