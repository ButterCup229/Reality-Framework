package com.reality.core.action;

import com.reality.core.id.VariableId;

import java.util.Objects;
import java.util.Optional;

/**
 * Immutable definition of an action to execute.
 * Decouples actions from engine implementation.
 */
public record ActionDefinition(
        ActionType type,
        String key,
        double numberValue,
        String textValue
) {

    public ActionDefinition {
        Objects.requireNonNull(type, "type must not be null");
        if (type == ActionType.PLAY_ITEM_ANIMATION) {
            if (!("offhand".equals(key) || "mainhand".equals(key)))
                throw new IllegalArgumentException("Animation hand must be offhand or mainhand");
            if (!("open".equals(textValue) || "close".equals(textValue)
                    || "activate".equals(textValue) || "stop".equals(textValue)))
                throw new IllegalArgumentException("Unsupported item animation");
        }
        if (!Double.isFinite(numberValue)) {
            throw new IllegalArgumentException("numberValue must be finite");
        }
    }

    public static ActionDefinition setVariable(VariableId id, double value) {
        return new ActionDefinition(ActionType.SET_VARIABLE, id.asString(), value, null);
    }

    public static ActionDefinition playItemAnimation(String hand, String clip) {
        return new ActionDefinition(ActionType.PLAY_ITEM_ANIMATION, hand, 0, clip);
    }

    public static ActionDefinition addVariable(VariableId id, double delta) {
        return new ActionDefinition(ActionType.ADD_VARIABLE, id.asString(), delta, null);
    }

    public static ActionDefinition resetVariable(VariableId id) {
        return new ActionDefinition(ActionType.RESET_VARIABLE, id.asString(), 0.0, null);
    }

    public static ActionDefinition removeVariable(VariableId id) {
        return new ActionDefinition(ActionType.REMOVE_VARIABLE, id.asString(), 0.0, null);
    }

    public static ActionDefinition potionBuff(String effectId, int durationTicks, int amplifier) {
        return new ActionDefinition(ActionType.POTION_BUFF, effectId, durationTicks, String.valueOf(amplifier));
    }

    public static ActionDefinition damage(double amount) {
        return new ActionDefinition(ActionType.DAMAGE, null, amount, null);
    }

    public static ActionDefinition heal(double amount) {
        return new ActionDefinition(ActionType.HEAL, null, amount, null);
    }

    public static ActionDefinition kill() {
        return new ActionDefinition(ActionType.KILL, null, 0.0, null);
    }

    public static ActionDefinition enchantment(String enchantmentId, int level) {
        return new ActionDefinition(ActionType.ENCHANTMENT, enchantmentId, level, null);
    }

    public static ActionDefinition setModel(String modelPath) {
        return new ActionDefinition(ActionType.SET_MODEL, "model", 0.0, modelPath);
    }

    public static ActionDefinition setTexture(String texturePath) {
        return new ActionDefinition(ActionType.SET_TEXTURE, "texture", 0.0, texturePath);
    }

    public static ActionDefinition setGlow(boolean glow) {
        return new ActionDefinition(ActionType.SET_GLOW, "glow", glow ? 1.0 : 0.0, String.valueOf(glow));
    }

    public static ActionDefinition setVisible(boolean visible) {
        return new ActionDefinition(ActionType.SET_VISIBLE, "visible", visible ? 1.0 : 0.0, String.valueOf(visible));
    }

    public Optional<String> getKey() {
        return Optional.ofNullable(key);
    }

    public Optional<String> getTextValue() {
        return Optional.ofNullable(textValue);
    }
}
