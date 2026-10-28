package com.reality.common.rule.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.reality.core.rule.condition.AndCondition;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.condition.EnvironmentCondition;
import com.reality.core.rule.condition.HasVariableCondition;
import com.reality.core.rule.condition.NotCondition;
import com.reality.core.rule.condition.NotHasVariableCondition;
import com.reality.core.rule.condition.OrCondition;
import com.reality.core.rule.condition.PlayerIdentityCondition;
import com.reality.core.rule.model.VariableReference;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Lossless JSON serialization and deserialization for all Reality Framework Condition trees.
 * Used across RuleStore and EventRuleStore to guarantee identical syntax and prevent lossy writes.
 */
public final class ConditionJsonCodec {

    private ConditionJsonCodec() {}

    public static JsonObject serialize(Condition condition) {
        Objects.requireNonNull(condition, "condition must not be null");
        JsonObject obj = new JsonObject();

        if (condition instanceof ComparisonCondition comp) {
            obj.addProperty("type", "comparison");
            obj.addProperty("variable", comp.variable().asString());
            obj.addProperty("operator", comp.operator().symbol());
            obj.addProperty("threshold", comp.threshold());
        } else if (condition instanceof EnvironmentCondition env) {
            obj.addProperty("type", "environment");
            obj.addProperty("property", env.environmentProperty());
            obj.addProperty("operator", env.operator().symbol());
            obj.addProperty("threshold", env.threshold());
        } else if (condition instanceof AndCondition and) {
            obj.addProperty("type", "and");
            JsonArray arr = new JsonArray();
            for (Condition c : and.conditions()) {
                arr.add(serialize(c));
            }
            obj.add("conditions", arr);
        } else if (condition instanceof OrCondition or) {
            obj.addProperty("type", "or");
            JsonArray arr = new JsonArray();
            for (Condition c : or.conditions()) {
                arr.add(serialize(c));
            }
            obj.add("conditions", arr);
        } else if (condition instanceof NotCondition not) {
            obj.addProperty("type", "not");
            obj.add("condition", serialize(not.inner()));
        } else if (condition instanceof HasVariableCondition hasVar) {
            obj.addProperty("type", "has_variable");
            obj.addProperty("variable", hasVar.variable().asString());
        } else if (condition instanceof NotHasVariableCondition notHasVar) {
            obj.addProperty("type", "not_has_variable");
            obj.addProperty("variable", notHasVar.variable().asString());
        } else if (condition instanceof PlayerIdentityCondition pid) {
            obj.addProperty("type", "player_identity");
            obj.addProperty("player_uuid", pid.targetPlayerUuid().toString());
            obj.addProperty("negated", pid.negated());
        } else {
            throw new IllegalArgumentException("Unsupported condition type for serialization: " + condition.getClass().getName());
        }

        return obj;
    }

    public static Condition deserialize(JsonObject obj) {
        Objects.requireNonNull(obj, "JSON object must not be null");
        if (!obj.has("type")) {
            throw new IllegalArgumentException("Condition JSON missing required 'type' field");
        }

        String type = obj.get("type").getAsString().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "comparison" -> {
                String varStr = obj.get("variable").getAsString();
                String opStr = obj.get("operator").getAsString();
                double threshold = obj.get("threshold").getAsDouble();
                yield new ComparisonCondition(
                        VariableReference.parse(varStr),
                        ComparisonOperator.fromSymbol(opStr),
                        threshold
                );
            }
            case "environment" -> {
                String prop = obj.get("property").getAsString();
                String opStr = obj.get("operator").getAsString();
                double threshold = obj.get("threshold").getAsDouble();
                yield new EnvironmentCondition(
                        prop,
                        ComparisonOperator.fromSymbol(opStr),
                        threshold
                );
            }
            case "has_variable" -> {
                String varStr = obj.get("variable").getAsString();
                yield new HasVariableCondition(VariableReference.parse(varStr));
            }
            case "not_has_variable" -> {
                String varStr = obj.get("variable").getAsString();
                yield new NotHasVariableCondition(VariableReference.parse(varStr));
            }
            case "player_identity" -> {
                UUID uuid = UUID.fromString(obj.get("player_uuid").getAsString());
                boolean negated = obj.has("negated") && obj.get("negated").getAsBoolean();
                yield new PlayerIdentityCondition(uuid, negated);
            }
            case "and" -> {
                JsonArray arr = obj.getAsJsonArray("conditions");
                List<Condition> list = new ArrayList<>();
                for (JsonElement elem : arr) {
                    list.add(deserialize(elem.getAsJsonObject()));
                }
                yield new AndCondition(list);
            }
            case "or" -> {
                JsonArray arr = obj.getAsJsonArray("conditions");
                List<Condition> list = new ArrayList<>();
                for (JsonElement elem : arr) {
                    list.add(deserialize(elem.getAsJsonObject()));
                }
                yield new OrCondition(list);
            }
            case "not" -> {
                JsonObject inner = obj.getAsJsonObject("condition");
                yield new NotCondition(deserialize(inner));
            }
            default -> throw new IllegalArgumentException("Unknown condition type: " + type);
        };
    }
}
