package com.reality.common.script.javascript;

import java.util.List;
import java.util.Objects;

public record JavaScriptResult(long requestId, long generation, Outcome outcome,
                               List<JavaScriptAction> actions, String error,
                               long totalMillis, long executionMillis) {
    public enum Outcome { OK, SCRIPT_ERROR, TIMEOUT, WORKER_LOST, WORKER_UNAVAILABLE, PROTOCOL_ERROR, OUTPUT_REJECTED, SERVICE_CLOSED }
    public JavaScriptResult {
        Objects.requireNonNull(outcome); Objects.requireNonNull(error); actions = List.copyOf(actions);
        if (actions.size() > 500 || error.length() > 512 || (outcome != Outcome.OK && !actions.isEmpty()))
            throw new IllegalArgumentException("INVALID_SCRIPT_RESULT");
    }
    public boolean successful() { return outcome == Outcome.OK; }
}
