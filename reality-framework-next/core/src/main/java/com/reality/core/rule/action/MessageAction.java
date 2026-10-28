package com.reality.core.rule.action;

import java.util.Objects;

/**
 * Sends an action bar or chat notification message to the observer.
 */
public record MessageAction(
        String message,
        boolean actionBar
) implements RuleAction {

    public MessageAction {
        Objects.requireNonNull(message, "message must not be null");
    }

    public static MessageAction actionBar(String message) {
        return new MessageAction(message, true);
    }

    public static MessageAction chat(String message) {
        return new MessageAction(message, false);
    }
}
