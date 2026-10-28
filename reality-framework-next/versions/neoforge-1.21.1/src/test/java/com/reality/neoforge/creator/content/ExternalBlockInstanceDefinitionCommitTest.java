package com.reality.neoforge.creator.content;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExternalBlockInstanceDefinitionCommitTest {
    @Test void laterWriteFailureRetainsImportedDefinitionsAndReportsUnappliedInstance(){
        var registered=new ArrayList<String>();var diskFailure=new IOException("instance disk unavailable");
        var error=assertThrows(IllegalStateException.class,()->ExternalBlockInstanceEditor.commitWithDefinitionReceipt(()->List.copyOf(registered),()->true,()->{
            registered.add("test:energy");throw diskFailure;
        }));
        assertEquals(List.of("test:energy"),registered);assertSame(diskFailure,error.getCause());
        assertTrue(error.getMessage().contains("数值定义已注册：test:energy"));assertTrue(error.getMessage().contains("实例未应用，原配置仍保留"));
    }
    @Test void failedImportWithNoNewDefinitionsPreservesOriginalFailure(){
        var failure=new IOException("definition disk unavailable");
        assertSame(failure,assertThrows(IOException.class,()->ExternalBlockInstanceEditor.commitWithDefinitionReceipt(List::of,()->{fail("No instance probe is necessary before registration");return false;},()->{throw failure;})));
    }
    @Test void missingTargetDoesNotClaimTheInstanceWasUnchanged(){
        var error=assertThrows(IllegalStateException.class,()->ExternalBlockInstanceEditor.commitWithDefinitionReceipt(()->List.of("test:energy"),()->{throw new IllegalStateException("unloaded");},()->{throw new IOException("write failed");}));
        assertTrue(error.getMessage().contains("实例结果待确认"));assertFalse(error.getMessage().contains("原配置仍保留"));
    }
    @Test void successfulCommitReturnsReceiptWithoutRunningFailureDiagnostics()throws Exception{
        var receipt=new Object();assertSame(receipt,ExternalBlockInstanceEditor.commitWithDefinitionReceipt(()->{fail("success is not a partial failure");return List.of();},()->{fail("success needs no re-read");return false;},()->receipt));
    }
}
