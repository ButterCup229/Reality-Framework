package com.reality.common.script;

import com.reality.core.action.ActionDefinition;
import com.reality.core.id.VariableId;
import com.reality.core.rule.model.VariableTargetType;
import com.reality.core.script.RealityScriptAst;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sandboxed compiler and runtime engine for Reality Script.
 * <p>
 * Strictly implements security requirements of T18 Sections 39-48:
 * - Rejects any reflection, arbitrary Java classes, file I/O or system execution.
 * - Parses safe AST statements and expressions.
 * - Bound by instruction budget limits (500 steps).
 */
public class SandboxedScriptEngine {

    public static final int MAX_SOURCE_CHARACTERS = 16_384;
    public static final int MAX_SOURCE_LINES = 512;

    private static final Set<String> FORBIDDEN_TOKENS = Set.of(
            "import", "package", "class", "interface", "extends", "implements",
            "runtime", "exec", "system", "file", "files", "path", "classloader",
            "reflect", "method", "field", "constructor", "thread", "runnable",
            "process", "socket", "http", "url", "net", "io", "nio", "unsafe"
    );

    private static final Pattern ASSIGN_PATTERN = Pattern.compile(
            "^\\s*([a-zA-Z_]+)\\.([a-zA-Z0-9_:-]+)\\s*([+\\-]?=)\\s*([0-9a-zA-Z_:.\\-+*/]+)\\s*;?\\s*$"
    );

    private static final Pattern ACTION_PATTERN = Pattern.compile(
            "^\\s*([a-zA-Z_]+)\\.([a-zA-Z_]+)\\s*\\((.*)\\)\\s*;?\\s*$"
    );

    private static final Pattern IF_PATTERN = Pattern.compile(
            "^\\s*if\\s*\\((.*)\\)\\s*\\{?\\s*$"
    );

    public record ScriptValidationResult(boolean isValid, List<String> errors) {
        public static ScriptValidationResult ok() {
            return new ScriptValidationResult(true, List.of());
        }

        public static ScriptValidationResult error(String error) {
            return new ScriptValidationResult(false, List.of(error));
        }

        public static ScriptValidationResult errors(List<String> errors) {
            return new ScriptValidationResult(false, List.copyOf(errors));
        }
    }

    public ScriptValidationResult validate(String scriptText) {
        if (scriptText == null || scriptText.isBlank()) {
            return ScriptValidationResult.ok();
        }

        if (scriptText.length() > MAX_SOURCE_CHARACTERS) {
            return ScriptValidationResult.error("Script exceeds the " + MAX_SOURCE_CHARACTERS + " character sandbox limit.");
        }

        List<String> errors = new ArrayList<>();
        String[] lines = scriptText.split("\\r?\\n");
        if (lines.length > MAX_SOURCE_LINES) {
            return ScriptValidationResult.error("Script exceeds the " + MAX_SOURCE_LINES + " line sandbox limit.");
        }

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            int lineNum = i + 1;
            if (line.isEmpty() || line.startsWith("//") || line.startsWith("#")) {
                continue;
            }

            // Security token check
            String lower = line.toLowerCase(Locale.ROOT);
            for (String forbidden : FORBIDDEN_TOKENS) {
                if (Pattern.compile("\\b" + forbidden + "\\b").matcher(lower).find()) {
                    errors.add("Line " + lineNum + ": Forbidden token '" + forbidden + "' detected. Script execution is strictly sandboxed.");
                }
            }
        }

        if (!errors.isEmpty()) {
            return ScriptValidationResult.errors(errors);
        }

        try {
            compile(scriptText);
        } catch (Exception e) {
            errors.add("Syntax Error: " + e.getMessage());
            return ScriptValidationResult.errors(errors);
        }

        return ScriptValidationResult.ok();
    }

    public List<RealityScriptAst.Statement> compile(String scriptText) {
        List<RealityScriptAst.Statement> statements = new ArrayList<>();
        if (scriptText == null || scriptText.isBlank()) {
            return statements;
        }

        if (scriptText.length() > MAX_SOURCE_CHARACTERS) {
            throw new IllegalArgumentException("Script exceeds source character limit");
        }

        String[] lines = scriptText.split("\\r?\\n");
        if (lines.length > MAX_SOURCE_LINES) {
            throw new IllegalArgumentException("Script exceeds source line limit");
        }
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("//") || line.startsWith("#") || line.equals("}") || line.equals("{")) {
                continue;
            }

            // Check assign: subject.var += value
            Matcher assignMatcher = ASSIGN_PATTERN.matcher(line);
            if (assignMatcher.matches()) {
                VariableTargetType subject = parseSubject(assignMatcher.group(1));
                VariableId varId = VariableId.parse(assignMatcher.group(2));
                String op = assignMatcher.group(3);
                String valStr = assignMatcher.group(4);
                RealityScriptAst.Expression expr = parseSimpleExpression(valStr);
                statements.add(new RealityScriptAst.VariableAssignStatement(subject, varId, op, expr));
                continue;
            }

            // Check action call: subject.action(...)
            Matcher actionMatcher = ACTION_PATTERN.matcher(line);
            if (actionMatcher.matches()) {
                VariableTargetType subject = parseSubject(actionMatcher.group(1));
                String actionName = actionMatcher.group(2).toLowerCase(Locale.ROOT);
                String argsStr = actionMatcher.group(3).trim();
                ActionDefinition action = parseActionCall(actionName, argsStr);
                statements.add(new RealityScriptAst.ActionStatement(subject, action));
                continue;
            }

            // Check if statement: if (condition) { ... }
            Matcher ifMatcher = IF_PATTERN.matcher(line);
            if (ifMatcher.matches()) {
                String condStr = ifMatcher.group(1).trim();
                RealityScriptAst.Expression condExpr = parseConditionExpression(condStr);
                // Collect inner statements until '}'
                List<RealityScriptAst.Statement> thenStmts = new ArrayList<>();
                int j = i + 1;
                while (j < lines.length && !lines[j].trim().equals("}")) {
                    String innerLine = lines[j].trim();
                    if (!innerLine.isEmpty() && !innerLine.startsWith("//")) {
                        thenStmts.addAll(compile(innerLine));
                    }
                    j++;
                }
                if (j == lines.length) {
                    throw new IllegalArgumentException("Unclosed if block");
                }
                i = j; // skip block
                statements.add(new RealityScriptAst.IfStatement(condExpr, thenStmts, List.of()));
                continue;
            }

            throw new IllegalArgumentException("Unrecognized statement: " + line);
        }

        return statements;
    }

    /**
     * Runs a script only after validation and through the bounded AST runtime.
     * Callers receive the emitted, typed actions and must route them through the
     * same server-authoritative action validation path as ordinary rules.
     */
    public ScriptExecutionResult execute(String scriptText, RealityScriptAst.ScriptExecutionContext context) {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        ScriptValidationResult validation = validate(scriptText);
        if (!validation.isValid()) {
            throw new IllegalArgumentException("Script validation failed: " + String.join("; ", validation.errors()));
        }
        List<RealityScriptAst.Statement> statements = compile(scriptText);
        for (RealityScriptAst.Statement statement : statements) {
            statement.execute(context);
        }
        return new ScriptExecutionResult(statements.size(), context.getEmittedActions(), context.getRemainingSteps());
    }

    public record ScriptExecutionResult(
            int topLevelStatementCount,
            List<RealityScriptAst.TargetedAction> emittedActions,
            int remainingSteps
    ) {
        public ScriptExecutionResult {
            emittedActions = List.copyOf(emittedActions);
        }
    }

    private VariableTargetType parseSubject(String str) {
        return switch (str.toLowerCase(Locale.ROOT)) {
            case "player", "player_self", "me" -> VariableTargetType.PLAYER_SELF;
            case "observer" -> VariableTargetType.OBSERVER;
            case "executor" -> VariableTargetType.EXECUTOR;
            case "target" -> VariableTargetType.TARGET;
            case "helditem", "held_item", "item" -> VariableTargetType.HELD_ITEM;
            case "world" -> VariableTargetType.WORLD;
            case "source" -> VariableTargetType.SOURCE;
            default -> throw new IllegalArgumentException("Unknown script subject: " + str);
        };
    }

    private RealityScriptAst.Expression parseSimpleExpression(String exprStr) {
        exprStr = exprStr.trim();
        if (exprStr.equalsIgnoreCase("true")) return new RealityScriptAst.LiteralExpression(true);
        if (exprStr.equalsIgnoreCase("false")) return new RealityScriptAst.LiteralExpression(false);
        try {
            return new RealityScriptAst.LiteralExpression(Double.parseDouble(exprStr));
        } catch (NumberFormatException e) {
            // Check variable reference: subject.var
            int dotIdx = exprStr.indexOf('.');
            if (dotIdx > 0) {
                VariableTargetType subject = parseSubject(exprStr.substring(0, dotIdx));
                VariableId varId = VariableId.parse(exprStr.substring(dotIdx + 1));
                return new RealityScriptAst.VariableExpression(subject, varId);
            }
            return new RealityScriptAst.LiteralExpression(exprStr);
        }
    }

    private RealityScriptAst.Expression parseConditionExpression(String condStr) {
        condStr = condStr.trim();
        // Boolean operators are deliberately limited to the safe expression
        // grammar below.  They are parsed before comparisons so a condition
        // such as "executor.SAN < 20 && heldItem.kills >= 5" cannot degrade
        // into a string literal and then fail silently at runtime.
        int orIndex = condStr.indexOf("||");
        if (orIndex > 0) {
            return new RealityScriptAst.BinaryExpression(
                    parseConditionExpression(condStr.substring(0, orIndex)),
                    "||",
                    parseConditionExpression(condStr.substring(orIndex + 2))
            );
        }
        int andIndex = condStr.indexOf("&&");
        if (andIndex > 0) {
            return new RealityScriptAst.BinaryExpression(
                    parseConditionExpression(condStr.substring(0, andIndex)),
                    "&&",
                    parseConditionExpression(condStr.substring(andIndex + 2))
            );
        }
        // Check comparison: a < b, a >= b, a == b, etc.
        for (String op : List.of("<=", ">=", "==", "!=", "<", ">")) {
            int opIdx = condStr.indexOf(op);
            if (opIdx > 0) {
                String left = condStr.substring(0, opIdx).trim();
                String right = condStr.substring(opIdx + op.length()).trim();
                return new RealityScriptAst.BinaryExpression(
                        parseSimpleExpression(left),
                        op,
                        parseSimpleExpression(right)
                );
            }
        }
        return parseSimpleExpression(condStr);
    }

    private ActionDefinition parseActionCall(String actionName, String argsStr) {
        String[] parts = argsStr.isEmpty() ? new String[0] : argsStr.split("\\s*,\\s*");
        for (int i = 0; i < parts.length; i++) {
            parts[i] = parts[i].trim().replaceAll("^\"|\"$", "");
        }

        return switch (actionName) {
            case "effect", "buff" -> {
                String id = parts.length > 0 ? parts[0] : "minecraft:speed";
                int duration = parts.length > 1 ? Integer.parseInt(parts[1]) : 200;
                int amp = parts.length > 2 ? Integer.parseInt(parts[2]) : 1;
                yield ActionDefinition.potionBuff(id, duration, amp);
            }
            case "damage" -> {
                double amount = parts.length > 0 ? Double.parseDouble(parts[0]) : 1.0;
                yield ActionDefinition.damage(amount);
            }
            case "heal" -> {
                double amount = parts.length > 0 ? Double.parseDouble(parts[0]) : 1.0;
                yield ActionDefinition.heal(amount);
            }
            case "kill" -> ActionDefinition.kill();
            case "enchant" -> {
                String id = parts.length > 0 ? parts[0] : "minecraft:sharpness";
                int lvl = parts.length > 1 ? Integer.parseInt(parts[1]) : 1;
                yield ActionDefinition.enchantment(id, lvl);
            }
            case "setglow" -> {
                boolean glow = parts.length <= 0 || Boolean.parseBoolean(parts[0]);
                yield ActionDefinition.setGlow(glow);
            }
            case "setvisible" -> {
                boolean vis = parts.length <= 0 || Boolean.parseBoolean(parts[0]);
                yield ActionDefinition.setVisible(vis);
            }
            default -> throw new IllegalArgumentException("Unsupported script action function: " + actionName);
        };
    }
}
