package com.reality.neoforge.client.state;

import java.util.*;

/** Only shared world values referenced by published item states; never another player's state. */
public final class ClientBlueprintWorldValues {
    private static Map<String,Double> values=Map.of();
    private ClientBlueprintWorldValues() {}
    public static Map<String,Double> snapshot(){return values;}
    public static void replace(Map<String,Double> next){var previous=values;values=Map.copyOf(next);var keys=new HashSet<>(previous.keySet());keys.addAll(values.keySet());for(String key:keys)if(!Objects.equals(previous.get(key),values.get(key)))com.reality.neoforge.client.render.block.ClientBlueprintBlocks.changed(com.reality.core.variable.VariableDomain.WORLD,key);}
    public static void clear(){values=Map.of();}
}
