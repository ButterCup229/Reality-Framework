package com.reality.common.creator.effect;

import com.reality.common.creator.effect.CanvasEffectEngine.Write;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.id.VariableId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasEffectTransactionTest {
    private static final VariableId VALUE = VariableId.parse("test:value");

    @Test void nativeCallbacksRunAfterNumericalWritesEvenWhenTheListHasThemFirst() {
        var holder = SimpleVariableHolder.player("p");
        holder.set(VALUE, 10);
        var calls = new ArrayList<String>();
        var change = new ReversibleChange() {
            public void apply() { assertEquals(20, holder.get(VALUE)); calls.add("native"); }
            public void restore() { calls.add("restore"); }
        };
        var writes = List.of(nativeWrite(change), new Write(holder, VALUE, 10d, 20d));
        var engine = new CanvasEffectEngine();
        engine.apply(writes);
        assertEquals(List.of("native"), calls);
        engine.restore(writes);
        assertEquals(10, holder.get(VALUE));
        assertEquals(List.of("native", "restore"), calls);
    }

    @Test void failingNativeWriteIsRestoredAndNoPartialChangeNotificationEscapes() {
        var holder = SimpleVariableHolder.player("p");
        holder.set(VALUE, 10);
        var notifications = new ArrayList<VariableChangeJournal.Change>();
        var calls = new ArrayList<String>();
        var failure = new IllegalStateException("apply failure");
        var rollbackFailure = new IllegalStateException("restore failure");
        var first = new ReversibleChange() {
            public void apply() { calls.add("first"); }
            public void restore() { calls.add("restore first"); }
        };
        var last = new ReversibleChange() {
            public void apply() { calls.add("last"); throw failure; }
            public void restore() { calls.add("restore last"); throw rollbackFailure; }
        };
        VariableChangeJournal.listen(notifications::addAll);
        try {
            var writes = List.of(new Write(holder, VALUE, 10d, 20d), nativeWrite(first), nativeWrite(last));
            assertSame(failure, assertThrows(IllegalStateException.class, () -> new CanvasEffectEngine().apply(writes)));
            assertEquals(List.of("first", "last", "restore last", "restore first"), calls);
            assertEquals(10, holder.get(VALUE), "A native rollback failure must not stop restoring base values");
            assertArrayEquals(new Throwable[]{rollbackFailure}, failure.getSuppressed());
            assertTrue(notifications.isEmpty(), "A failed event must not trigger a downstream value-change event");
        } finally {
            VariableChangeJournal.listen(null);
        }
    }

    @Test void repeatedExceptionInstanceNeverInterruptsRollbackOrReplacesTheOriginalFailure() {
        var holder = SimpleVariableHolder.player("p");
        holder.set(VALUE, 10);
        var failure = new IllegalStateException("shared target failure");
        var restored = new ArrayList<String>();
        var first = new ReversibleChange() {
            public void apply() {}
            public void restore() { restored.add("first"); throw failure; }
        };
        var last = new ReversibleChange() {
            public void apply() { throw failure; }
            public void restore() { restored.add("last"); throw failure; }
        };
        var writes = List.of(new Write(holder, VALUE, 10d, 20d), nativeWrite(first), nativeWrite(last));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> new CanvasEffectEngine().apply(writes)));
        assertEquals(List.of("last", "first"), restored);
        assertEquals(10, holder.get(VALUE));
        assertEquals(0, failure.getSuppressed().length);
    }

    private static Write nativeWrite(ReversibleChange change) {
        return new Write(null, null, null, null, null, null, List.of(), null, false, change, null);
    }
}
