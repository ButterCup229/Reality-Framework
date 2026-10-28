package com.reality.common.event;

import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventContext;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.selector.TargetSelectorDefinition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central event dispatch pipeline:
 * Event -> Condition -> TargetSelector -> Action[]
 * <p>
 * Enforces pure Java domain rules, recursion budget limit (prevents infinite cascading events),
 * and action dispatch to handlers. Specified in T18 (Gate 2.5).
 */
public class EventDispatcher {

    public interface ActionExecutionHandler {
        void onServerAction(ActionDefinition action, VariableHolder targetHolder, EventContext context);
        void onVisualAction(ActionDefinition action, VariableHolder targetHolder, EventContext context);
    }

    /**
     * Platform adapters resolve selectors that require a live server object.
     * The pure-Java dispatcher intentionally has no fallback target for such
     * selectors: acting on the observer would be unsafe and incorrect.
     */
    @FunctionalInterface
    public interface TargetResolver {
        List<VariableHolder> resolve(TargetSelectorDefinition selector, EventContext context);
    }

    private final List<EventActionRule> rules = new CopyOnWriteArrayList<>();
    private final com.reality.common.script.SandboxedScriptEngine scriptEngine = new com.reality.common.script.SandboxedScriptEngine();
    private ActionExecutionHandler actionExecutionHandler;
    private TargetResolver targetResolver;

    private static final int MAX_RECURSION_DEPTH = 5;
    private final ThreadLocal<Integer> callDepth = ThreadLocal.withInitial(() -> 0);
    private static final int DEDUPLICATION_CACHE_LIMIT = 4_096;
    private final Map<String, Boolean> processedEventKeys = Collections.synchronizedMap(
            new LinkedHashMap<>(DEDUPLICATION_CACHE_LIMIT + 1, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > DEDUPLICATION_CACHE_LIMIT;
                }
            });

    public EventDispatcher() {}

    public void setActionExecutionHandler(ActionExecutionHandler handler) {
        this.actionExecutionHandler = handler;
    }

    public void setTargetResolver(TargetResolver targetResolver) {
        this.targetResolver = targetResolver;
    }

    public void registerRule(EventActionRule rule) {
        Objects.requireNonNull(rule, "rule must not be null");
        rules.add(rule);
    }

    public void unregisterRule(String ruleId) {
        rules.removeIf(r -> r.ruleId().equals(ruleId));
    }

    public void clearRules() {
        rules.clear();
    }

    public List<EventActionRule> getRules() {
        return Collections.unmodifiableList(rules);
    }

    public DispatchResult dispatch(EventContext context) {
        Objects.requireNonNull(context, "context must not be null");
        long startedAt = System.nanoTime();

        if (isDuplicate(context)) {
            return new DispatchResult(List.of(), List.of(), false,
                    List.of(new DispatchTraceEntry("<event>", DispatchTraceStatus.DUPLICATE, 0, 0, "duplicate key")),
                    System.nanoTime() - startedAt);
        }

        int currentDepth = callDepth.get();
        if (currentDepth >= MAX_RECURSION_DEPTH) {
            return new DispatchResult(List.of(), List.of(), true,
                    List.of(new DispatchTraceEntry("<event>", DispatchTraceStatus.DEPTH_LIMIT, 0, 0, "recursion depth limit")),
                    System.nanoTime() - startedAt);
        }

        callDepth.set(currentDepth + 1);
        try {
            List<EventActionRule> matchedRules = new ArrayList<>();
            List<ExecutedAction> executedActions = new ArrayList<>();
            List<DispatchTraceEntry> trace = new ArrayList<>();

            List<EventActionRule> candidateRules = rules.stream()
                    .filter(r -> r.matchesEvent(context.eventType(), context.eventId()))
                    .sorted(Comparator.comparingInt(EventActionRule::priority).reversed())
                    .toList();

            for (EventActionRule rule : candidateRules) {
                int actionsBefore = executedActions.size();
                try {
                    if (rule.condition() != null && !rule.condition().evaluate(context)) {
                        trace.add(new DispatchTraceEntry(rule.ruleId(), DispatchTraceStatus.CONDITION_FALSE, 0, 0, null));
                        continue;
                    }

                    matchedRules.add(rule);
                    List<VariableHolder> targetHolders = resolveTargets(rule.targetSelector(), context);

                    for (VariableHolder targetHolder : targetHolders) {
                        for (ActionDefinition action : rule.actions()) {
                            executeAction(action, targetHolder, context);
                            executedActions.add(new ExecutedAction(rule.ruleId(), action, targetHolder));
                        }
                    }

                    String scriptError = rule.hasScript() ? executeScript(rule, context, executedActions) : null;
                    int actionCount = executedActions.size() - actionsBefore;
                    trace.add(new DispatchTraceEntry(rule.ruleId(),
                            scriptError == null ? DispatchTraceStatus.EXECUTED : DispatchTraceStatus.SCRIPT_ERROR,
                            targetHolders.size(), actionCount, scriptError));
                } catch (RuntimeException ex) {
                    trace.add(new DispatchTraceEntry(rule.ruleId(), DispatchTraceStatus.ERROR, 0,
                            executedActions.size() - actionsBefore, safeError(ex)));
                }
            }

            return new DispatchResult(matchedRules, executedActions, false, List.copyOf(trace), System.nanoTime() - startedAt);
        } finally {
            callDepth.set(currentDepth);
        }
    }

    private String executeScript(EventActionRule rule, EventContext context, List<ExecutedAction> executedActions) {
        try {
            List<com.reality.core.script.RealityScriptAst.Statement> statements = scriptEngine.compile(rule.scriptSource());
            VariableHolder observer = context.observerHolder().orElse(null);
            VariableHolder executor = context.executorHolder().orElse(null);
            VariableHolder target = context.targetHolder().orElse(null);
            VariableHolder heldItem = context.heldItemHolder().orElse(null);
            VariableHolder world = context.worldHolder().orElse(null);

            com.reality.core.script.RealityScriptAst.ScriptExecutionContext scriptContext =
                    new com.reality.core.script.RealityScriptAst.ScriptExecutionContext(observer, executor, target, heldItem, world);

            for (com.reality.core.script.RealityScriptAst.Statement stmt : statements) {
                stmt.execute(scriptContext);
            }

            for (com.reality.core.script.RealityScriptAst.TargetedAction targetedAction : scriptContext.getEmittedActions()) {
                VariableHolder targetHolder = scriptContext.resolveHolder(targetedAction.subject());
                if (targetHolder != null) {
                    executeAction(targetedAction.action(), targetHolder, context);
                    executedActions.add(new ExecutedAction(rule.ruleId(), targetedAction.action(), targetHolder));
                }
            }
            return null;
        } catch (Exception error) {
            // Script runtime error is isolated to avoid breaking event loop, but
            // is returned in the in-memory debug trace rather than disappearing.
            return safeError(error);
        }
    }

    private static String safeError(Exception error) {
        String message = error.getMessage();
        return error.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }

    private void executeAction(ActionDefinition action, VariableHolder holder, EventContext context) {
        if (action.type().isVariableAction()) {
            if (holder != null && action.key() != null) {
                VariableId varId = VariableId.parse(action.key());
                switch (action.type()) {
                    case SET_VARIABLE -> holder.set(varId, action.numberValue());
                    case ADD_VARIABLE -> holder.add(varId, action.numberValue());
                    case RESET_VARIABLE -> holder.reset(varId);
                    case CLAMP_VARIABLE -> {
                        double min = action.numberValue();
                        double max = Double.MAX_VALUE;
                        if (action.textValue() != null) {
                            try {
                                max = Double.parseDouble(action.textValue());
                            } catch (NumberFormatException ignored) {}
                        }
                        if (Double.isFinite(min) && Double.isFinite(max)) {
                            if (min > max) {
                                double tmp = min;
                                min = max;
                                max = tmp;
                            }
                            double current = holder.get(varId);
                            double clamped = Math.max(min, Math.min(max, current));
                            if (Double.isFinite(clamped)) {
                                holder.set(varId, clamped);
                            }
                        }
                    }
                }
            }
        } else if (action.type().isServerAction()) {
            if (actionExecutionHandler != null) {
                actionExecutionHandler.onServerAction(action, holder, context);
            }
        } else if (action.type().isVisualAction()) {
            if (actionExecutionHandler != null) {
                actionExecutionHandler.onVisualAction(action, holder, context);
            }
        }
    }

    private List<VariableHolder> resolveTargets(TargetSelectorDefinition selector, EventContext context) {
        List<VariableHolder> targets = new ArrayList<>();
        switch (selector.type()) {
            case CURRENT_PLAYER -> context.observerHolder().or(context::executorHolder).ifPresent(targets::add);
            case CURRENT_TARGET -> context.targetHolder().ifPresent(targets::add);
            case EXECUTOR -> context.executorHolder().or(context::observerHolder).ifPresent(targets::add);
            case HELD_ITEM -> context.heldItemHolder().ifPresent(targets::add);
            case WORLD -> context.worldHolder().ifPresent(targets::add);
            case ALL_PLAYERS_WITH_VARIABLE, ENTITIES_BY_TYPE, ENTITIES_BY_TAG, RADIUS -> {
                if (targetResolver != null) {
                    List<VariableHolder> resolved = targetResolver.resolve(selector, context);
                    if (resolved != null) {
                        resolved.stream().filter(Objects::nonNull).forEach(targets::add);
                    }
                }
            }
        }
        return targets;
    }

    private boolean isDuplicate(EventContext context) {
        return context.deduplicationKey().map(key -> context.eventType().name() + ":" + key).map(key -> {
            synchronized (processedEventKeys) {
                if (processedEventKeys.containsKey(key)) {
                    return true;
                }
                processedEventKeys.put(key, Boolean.TRUE);
                return false;
            }
        }).orElse(false);
    }

    public record ExecutedAction(String ruleId, ActionDefinition action, VariableHolder targetHolder) {}

    public enum DispatchTraceStatus {
        DUPLICATE,
        DEPTH_LIMIT,
        CONDITION_FALSE,
        EXECUTED,
        SCRIPT_ERROR,
        ERROR
    }

    /**
     * Ephemeral diagnostic data only: callers may surface it in a debug UI or
     * test, but the dispatcher never writes one record per event to disk.
     */
    public record DispatchTraceEntry(
            String ruleId,
            DispatchTraceStatus status,
            int targetCount,
            int actionCount,
            String detail
    ) {}

    public record DispatchResult(
            List<EventActionRule> matchedRules,
            List<ExecutedAction> executedActions,
            boolean depthExceeded,
            List<DispatchTraceEntry> trace,
            long durationNanos
    ) {}
}
