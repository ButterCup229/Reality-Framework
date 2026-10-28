package com.reality.core.script;

import com.reality.core.action.ActionDefinition;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.rule.model.VariableTargetType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Sandboxed, reflection-free AST for Reality Script.
 * As mandated by T18 Sections 39-48:
 * - Completely isolated from JVM reflection and arbitrary Java execution.
 * - Bound by instruction budget and loop iteration limits to guarantee termination.
 */
public final class RealityScriptAst {

    private RealityScriptAst() {}

    public interface AstNode {}

    public interface Statement extends AstNode {
        void execute(ScriptExecutionContext context);
    }

    public interface Expression extends AstNode {
        Object evaluate(ScriptExecutionContext context);
    }

    /**
     * If statement: if (condition) { thenBlock } else { elseBlock }
     */
    public record IfStatement(Expression condition, List<Statement> thenStatements, List<Statement> elseStatements) implements Statement {
        public IfStatement {
            Objects.requireNonNull(condition, "condition must not be null");
            thenStatements = thenStatements != null ? List.copyOf(thenStatements) : List.of();
            elseStatements = elseStatements != null ? List.copyOf(elseStatements) : List.of();
        }

        @Override
        public void execute(ScriptExecutionContext context) {
            context.consumeStep();
            Object condVal = condition.evaluate(context);
            boolean isTrue = Boolean.TRUE.equals(condVal) || (condVal instanceof Number n && n.doubleValue() != 0);
            if (isTrue) {
                for (Statement stmt : thenStatements) {
                    stmt.execute(context);
                }
            } else {
                for (Statement stmt : elseStatements) {
                    stmt.execute(context);
                }
            }
        }
    }

    /**
     * Variable assignment compiled to the same typed variable action used by
     * ordinary rules. Scripts must not mutate holders directly, because that
     * would bypass server authority and definition/action validation.
     */
    public record VariableAssignStatement(VariableTargetType subject, VariableId variableId, String operator, Expression valueExpr) implements Statement {
        public VariableAssignStatement {
            Objects.requireNonNull(subject, "subject must not be null");
            Objects.requireNonNull(variableId, "variableId must not be null");
            Objects.requireNonNull(operator, "operator must not be null");
            Objects.requireNonNull(valueExpr, "valueExpr must not be null");
        }

        @Override
        public void execute(ScriptExecutionContext context) {
            context.consumeStep();
            Object eval = valueExpr.evaluate(context);
            double val = eval instanceof Number n ? n.doubleValue() : 0.0;

            switch (operator) {
                case "=" -> context.recordAction(subject, ActionDefinition.setVariable(variableId, val));
                case "+=" -> context.recordAction(subject, ActionDefinition.addVariable(variableId, val));
                case "-=" -> context.recordAction(subject, ActionDefinition.addVariable(variableId, -val));
                default -> throw new ScriptExecutionException("Unsupported assignment operator: " + operator);
            }
        }
    }

    /**
     * Action execution statement: e.g. executor.effect(...), heldItem.enchant(...), target.kill()
     */
    public record ActionStatement(VariableTargetType targetSubject, ActionDefinition action) implements Statement {
        public ActionStatement {
            Objects.requireNonNull(targetSubject, "targetSubject must not be null");
            Objects.requireNonNull(action, "action must not be null");
        }

        @Override
        public void execute(ScriptExecutionContext context) {
            context.consumeStep();
            context.recordAction(targetSubject, action);
        }
    }

    /**
     * Reads a numeric variable from a subject holder.
     */
    public record VariableExpression(VariableTargetType subject, VariableId variableId) implements Expression {
        public VariableExpression {
            Objects.requireNonNull(subject, "subject must not be null");
            Objects.requireNonNull(variableId, "variableId must not be null");
        }

        @Override
        public Object evaluate(ScriptExecutionContext context) {
            context.consumeStep();
            VariableHolder holder = context.resolveHolder(subject);
            return holder != null ? holder.get(variableId) : 0.0;
        }
    }

    /**
     * Literal constant (number, boolean, string).
     */
    public record LiteralExpression(Object value) implements Expression {
        @Override
        public Object evaluate(ScriptExecutionContext context) {
            return value;
        }
    }

    /**
     * Binary operation (+, -, *, /, <, <=, >, >=, ==, !=, &&, ||).
     */
    public record BinaryExpression(Expression left, String operator, Expression right) implements Expression {
        public BinaryExpression {
            Objects.requireNonNull(left, "left must not be null");
            Objects.requireNonNull(operator, "operator must not be null");
            Objects.requireNonNull(right, "right must not be null");
        }

        @Override
        public Object evaluate(ScriptExecutionContext context) {
            context.consumeStep();
            Object lVal = left.evaluate(context);
            Object rVal = right.evaluate(context);

            if (operator.equals("&&")) {
                return isTruthy(lVal) && isTruthy(rVal);
            }
            if (operator.equals("||")) {
                return isTruthy(lVal) || isTruthy(rVal);
            }

            if (lVal instanceof Number n1 && rVal instanceof Number n2) {
                double d1 = n1.doubleValue();
                double d2 = n2.doubleValue();
                return switch (operator) {
                    case "+" -> d1 + d2;
                    case "-" -> d1 - d2;
                    case "*" -> d1 * d2;
                    case "/" -> d2 == 0 ? 0.0 : d1 / d2;
                    case "<" -> d1 < d2;
                    case "<=" -> d1 <= d2;
                    case ">" -> d1 > d2;
                    case ">=" -> d1 >= d2;
                    case "==" -> Math.abs(d1 - d2) < 1e-9;
                    case "!=" -> Math.abs(d1 - d2) >= 1e-9;
                    default -> throw new ScriptExecutionException("Unknown operator: " + operator);
                };
            }

            if (operator.equals("==")) {
                return Objects.equals(lVal, rVal);
            }
            if (operator.equals("!=")) {
                return !Objects.equals(lVal, rVal);
            }

            throw new ScriptExecutionException("Incompatible types for operator " + operator + ": " + lVal + ", " + rVal);
        }

        private boolean isTruthy(Object obj) {
            return Boolean.TRUE.equals(obj) || (obj instanceof Number n && n.doubleValue() != 0.0);
        }
    }

    /**
     * Execution context tracking step budget and resulting actions.
     */
    public static class ScriptExecutionContext {
        private final VariableHolder observer;
        private final VariableHolder executor;
        private final VariableHolder target;
        private final VariableHolder heldItem;
        private final VariableHolder world;

        private int remainingSteps;
        private final List<TargetedAction> emittedActions = new ArrayList<>();

        public static final int DEFAULT_MAX_STEPS = 500;

        public ScriptExecutionContext(VariableHolder observer, VariableHolder executor, VariableHolder target,
                                      VariableHolder heldItem, VariableHolder world) {
            this(observer, executor, target, heldItem, world, DEFAULT_MAX_STEPS);
        }

        public ScriptExecutionContext(VariableHolder observer, VariableHolder executor, VariableHolder target,
                                      VariableHolder heldItem, VariableHolder world, int maxSteps) {
            this.observer = observer;
            this.executor = executor;
            this.target = target;
            this.heldItem = heldItem;
            this.world = world;
            this.remainingSteps = maxSteps;
        }

        public void consumeStep() {
            if (--remainingSteps < 0) {
                throw new ScriptExecutionException("Execution budget exceeded (max instructions limit reached). Potential infinite loop or budget exhaustion.");
            }
        }

        public VariableHolder resolveHolder(VariableTargetType subject) {
            return switch (subject) {
                case OBSERVER, PLAYER_SELF -> observer != null ? observer : executor;
                case EXECUTOR -> executor != null ? executor : observer;
                case TARGET -> target;
                case HELD_ITEM -> heldItem;
                case WORLD, GLOBAL -> world;
                case SOURCE, HOLDER -> target != null ? target : executor;
            };
        }

        public void recordAction(VariableTargetType targetSubject, ActionDefinition action) {
            emittedActions.add(new TargetedAction(targetSubject, action));
        }

        public List<TargetedAction> getEmittedActions() {
            return Collections.unmodifiableList(emittedActions);
        }

        public int getRemainingSteps() {
            return remainingSteps;
        }
    }

    public record TargetedAction(VariableTargetType subject, ActionDefinition action) {}

    public static class ScriptExecutionException extends RuntimeException {
        public ScriptExecutionException(String message) {
            super(message);
        }
    }
}
