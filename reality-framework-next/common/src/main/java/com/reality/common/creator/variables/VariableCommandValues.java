package com.reality.common.creator.variables;

import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableDomain;
import java.util.Collection;

/** Exact, scoped command lookup and base-value arithmetic; never mutates a holder. */
public final class VariableCommandValues {
    private VariableCommandValues() {}

    public static VariableDefinition resolve(Collection<VariableDefinition> definitions,
                                             VariableDomain domain, String query) {
        String key = query.trim();
        var exact = definitions.stream().filter(d -> d.id().toString().equals(key)).findFirst();
        if (exact.isPresent()) {
            if (!accepts(exact.get(), domain)) throw new IllegalArgumentException("这个 ID 不属于" + domain.label() + "数值分区");
            return exact.get();
        }
        var matches = definitions.stream().filter(d -> accepts(d, domain) && d.displayName().equals(key)).toList();
        if (matches.isEmpty()) throw new IllegalArgumentException("这个分区没有该数值：" + key + "；请先发布数值库，可按 Tab 补全");
        if (matches.size() > 1) throw new IllegalArgumentException("数值名称重复，请使用完整 ID：" +
                String.join("、", matches.stream().map(d -> d.id().toString()).sorted().toList()));
        return matches.getFirst();
    }

    public static boolean accepts(VariableDefinition definition, VariableDomain domain) {
        return definition.domain() == domain || definition.domain() == VariableDomain.LEGACY;
    }

    /** Explicit set grants a missing binding, matching the original player set command.
     * Add requires membership and always adds to base, not the status-modified value. */
    public static Double next(VariableDefinition definition, Double base, String operation, double input) {
        if (!Double.isFinite(input) || base != null && !Double.isFinite(base))
            throw new IllegalArgumentException("数值必须是有限数字");
        return switch (operation) {
            case "set" -> definition.set(input);
            case "add" -> {
                if (base == null) throw new IllegalArgumentException("目标尚未绑定此数值，请先用 set 设置初始值");
                if (!Double.isFinite(base + input)) throw new IllegalArgumentException("数值计算溢出；本次未修改");
                yield definition.add(base, input);
            }
            case "remove" -> null;
            default -> throw new IllegalArgumentException("未知数值操作：" + operation);
        };
    }
}
