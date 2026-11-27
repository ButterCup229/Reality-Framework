package com.reality.neoforge.client.render.block;

/** Ordinary play uses the wire batch and the client application queue. Only an
 * explicit isolated comparison may substitute its own placement fence. */
public final class BuildingLightCadenceTrial {
    private static final String MODE = selectMode(Boolean.getBoolean("reality.outerGodBenchmark"),System.getenv("RF_LIGHT_CADENCE"));
    static String selectMode(boolean fixture,String requested){
        return fixture && requested!=null && !requested.isBlank()?requested:"client-presets";
    }
    static final boolean CLIENT_PRESETS = MODE.equals("client-presets");
    public static final boolean PACED = MODE.equals("paced");
    static final boolean STAGED_SWITCH = MODE.equals("adaptive");
    static final boolean FINAL_PROOF = MODE.equals("presets-final");
    static final boolean PRESETS_FIRST = MODE.equals("presets") || FINAL_PROOF;
    private static boolean placing;
    private static long refreshPeak;

    private BuildingLightCadenceTrial() {}

    public static void begin() {
        placing = PRESETS_FIRST || MODE.equals("separate");
        if (PRESETS_FIRST) SpatialBuildingLight.beginEarly();
        refreshPeak = 0;
    }
    public static void placed() {
        if (placing && FINAL_PROOF) SpatialBuildingLight.finishEarlyInputs();
        placing = false;
    }
    static boolean placing() { return placing; }
    public static void dispatched(long count) { refreshPeak = Math.max(refreshPeak, count); }
    public static String mode() { return MODE; }
    public static long refreshPeak() { return refreshPeak; }
}
