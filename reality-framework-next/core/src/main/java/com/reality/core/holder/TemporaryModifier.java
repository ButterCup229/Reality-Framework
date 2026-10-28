package com.reality.core.holder;

import com.reality.core.id.VariableId;
import java.math.BigDecimal;
import java.util.*;

/** Independent additive status. Expiration uses persistent game time, never wall time. */
public record TemporaryModifier(String id, String variable, double amount, long expiresAt, RuleEffectSource source,com.reality.core.creator.effect.CanvasStatusPresentation presentation) {
    public TemporaryModifier(String id,String variable,double amount,long expiresAt,RuleEffectSource source){this(id,variable,amount,expiresAt,source,null);}
    public TemporaryModifier(String id, String variable, double amount, long expiresAt) { this(id, variable, amount, expiresAt, null); }
    public TemporaryModifier {
        VariableId.parse(id);
        VariableId.parse(variable);
        if (!Double.isFinite(amount) || expiresAt < 0) throw new IllegalArgumentException("Invalid temporary modifier");
    }
    public static List<TemporaryModifier> validate(Collection<TemporaryModifier> entries) {
        var sorted = new TreeMap<String, TemporaryModifier>();
        for (var entry : entries) {
            Objects.requireNonNull(entry);
            if (sorted.put(entry.id(), entry) != null) throw new IllegalArgumentException("Duplicate status ID: " + entry.id());
        }
        return List.copyOf(sorted.values());
    }
    public static List<TemporaryModifier> withoutVariable(List<TemporaryModifier> entries, VariableId id) {
        if (entries.isEmpty()) return entries;
        return entries.stream().filter(e -> !e.variable().equals(id.toString())).toList();
    }
    /** No per-item tuning or authored cap; only saturate at the finite double representation boundary. */
    public static double value(List<TemporaryModifier> entries, VariableId id, double base, long now) {
        if (entries.isEmpty()) return base;
        double value = base;
        String key = id.toString();
        for (var entry : entries) if (entry.expiresAt() > now && entry.variable().equals(key)) value += entry.amount();
        if (Double.isFinite(value)) return value;
        BigDecimal exact = BigDecimal.valueOf(base);
        for (var entry : entries) if (entry.expiresAt() > now && entry.variable().equals(key)) exact = exact.add(BigDecimal.valueOf(entry.amount()));
        double result = exact.doubleValue();
        return Double.isFinite(result) ? result : Math.copySign(Double.MAX_VALUE, result);
    }
}
