package com.reality.neoforge.client.refresh;

import java.util.List;

/**
 * A shader-instance-local mirror of its already resolved sampler table. No GL calls,
 * global program-ID cache or per-lookup name scans. Render thread only.
 */
public final class SamplerLocationTable {
    public static final int MISS = Integer.MIN_VALUE;
    private int program = -1;
    private String[] names = new String[0];
    private int[] locations = new int[0];
    private boolean valid;

    public void invalidate() { valid = false; }

    public void capture(int linkedProgram, List<String> currentNames, List<Integer> currentLocations) {
        invalidate();
        if (linkedProgram <= 0 || currentNames.size() != currentLocations.size()) return;
        var nextNames = new String[currentNames.size()];
        var nextLocations = new int[nextNames.length];
        for (int index = 0; index < nextNames.length; index++) {
            String name = currentNames.get(index);
            Integer location = currentLocations.get(index);
            if (name == null || location == null || location < 0) return;
            nextNames[index] = name;
            nextLocations[index] = location;
        }
        program = linkedProgram;
        names = nextNames;
        locations = nextLocations;
        valid = true;
    }

    public int lookup(int queriedProgram, String queriedName, int index,
            List<String> currentNames, List<Integer> currentLocations) {
        if (!valid || queriedProgram != program || index < 0 || index >= names.length
                || currentNames.size() != names.length || currentLocations.size() != names.length) return MISS;
        if (!names[index].equals(queriedName) || !names[index].equals(currentNames.get(index))) return MISS;
        Integer current = currentLocations.get(index);
        return current != null && current == locations[index] ? locations[index] : MISS;
    }
}
