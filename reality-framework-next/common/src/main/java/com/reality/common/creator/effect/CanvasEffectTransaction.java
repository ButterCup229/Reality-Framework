package com.reality.common.creator.effect;

import com.reality.common.creator.effect.CanvasEffectEngine.Write;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableChangeJournal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** Commit/rollback for a fully validated plan. Ordering is shared by every effect source. */
final class CanvasEffectTransaction {
    private record HolderIdentity(HolderType type, String id) {}
    private CanvasEffectTransaction() {}

    // 数值／状态／预算先于原生回调；数值通知要等整次提交成功，避免半成品触发下一条规则。
    // 恢复只能覆盖各目标提供的 before-image；死亡、掉落和第三方回调不能承诺完整逆转。
    static void apply(List<Write> writes) {
        try (var transaction = VariableChangeJournal.batch()) {
            var applied = new ArrayList<Write>();
            try {
                // Numerical/status/budget writes precede all native callbacks.
                for (boolean nativePhase : new boolean[]{false, true}) {
                    for (var write : writes) {
                        if ((write.nativeChange() != null) != nativePhase) continue;
                        // Include a failing write: its callback may have partially changed state.
                        applied.add(write);
                        if (nativePhase) write.nativeChange().apply();
                        else if (write.budgetChange() != null) write.budgetChange().apply();
                        else if (write.statusOnly()) write.holder().modifiers(write.afterModifiers());
                        else set(write, write.after(), write.afterSource());
                    }
                }
            } catch (RuntimeException error) {
                try { restore(applied); }
                catch (RuntimeException rollback) {
                    if (error != rollback) error.addSuppressed(rollback);
                }
                throw error;
            }
            transaction.commit();
        }
    }

    // 先逆序恢复基础绑定，再恢复修饰器；否则重建绑定可能再次移除刚恢复的修饰器。
    // 某项恢复失败也继续处理后续项，附加异常保留在原失败上供排查。
    static void restore(List<Write> writes) {
        RuntimeException failure = null;
        var reverse = new ArrayList<>(writes);
        Collections.reverse(reverse);
        // Restore all bindings before reattaching modifiers removed with a binding.
        for (var write : reverse) {
            try {
                if (write.nativeChange() != null) write.nativeChange().restore();
                else if (write.budgetChange() != null) write.budgetChange().restore();
                else if (!write.statusOnly()) set(write, write.before(), write.beforeSource());
            } catch (RuntimeException error) {
                failure = accumulate(failure, error);
            }
        }
        var restored = new HashSet<HolderIdentity>();
        for (var write : writes) {
            if (write.nativeChange() != null || write.budgetChange() != null) continue;
            var holder = write.holder();
            if (!restored.add(new HolderIdentity(holder.type(), holder.holderId()))) continue;
            try { holder.modifiers(write.beforeModifiers()); }
            catch (RuntimeException error) { failure = accumulate(failure, error); }
        }
        if (failure != null) throw failure;
    }

    private static RuntimeException accumulate(RuntimeException failure, RuntimeException error) {
        if (failure == null) return error;
        // A target may reuse the same exception for multiple callbacks. Self-
        // suppression must not interrupt the remaining rollback operations.
        if (failure != error) failure.addSuppressed(error);
        return failure;
    }

    private static void set(Write write, Double value, String source) {
        if (value == null) write.holder().removeExplicit(write.variable());
        else write.holder().set(write.variable(), value);
        write.holder().grantSource(write.variable(), source);
    }
}
