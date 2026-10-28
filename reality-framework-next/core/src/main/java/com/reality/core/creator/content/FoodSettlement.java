package com.reality.core.creator.content;

/** Native hunger bars remain 0..20; configured amounts are NOT capped to that range. */
public final class FoodSettlement {
    private FoodSettlement() {}
    public record Result(int hunger, float saturation) {}
    public static Result apply(int hunger, float saturation, ItemBlueprint.Food food) {
        if (!Float.isFinite(saturation)) throw new IllegalArgumentException("Invalid hunger state");
        int next = (int) Math.max(0L, Math.min(20L, (long) hunger + food.nutrition()));
        float restored = (float) Math.max(0D, Math.min(next, (double) saturation + food.saturation()));
        return new Result(next, restored);
    }
}
