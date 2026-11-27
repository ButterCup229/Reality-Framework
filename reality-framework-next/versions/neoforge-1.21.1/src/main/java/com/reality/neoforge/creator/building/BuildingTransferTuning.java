package com.reality.neoforge.creator.building;

/** Isolated benchmark variants; ordinary clients/servers always use the validated defaults.
 * Keeps experiment commands reproducible without rewriting production constants between runs. */
public final class BuildingTransferTuning {
    private static final String PROFILE_NAME=Boolean.getBoolean("reality.outerGodBenchmark")
            ? System.getProperty("reality.outerGodTuning","default") : "default";
    // This control changes only sky-source scanning; all scheduling/lighting
    // switches must remain identical to default for a meaningful paired run.
    private static final String PROFILE=PROFILE_NAME.equals("legacy-sky-source")||PROFILE_NAME.equals("legacy-refresh-quota")?"default":PROFILE_NAME;
    private BuildingTransferTuning(){}
    /** Independent placement and encoder comparisons for the isolated outer-god fixture. */
    public static final boolean PLACEMENT_REFERENCE = Boolean.getBoolean("reality.outerGodBenchmark")
            && "1".equals(System.getenv("RF_OUTER_GOD_PLACEMENT_REFERENCE"));
    // The lower fill threshold occasionally left residual block light at a section corner.
    public static final boolean SPARSE_AIR_FILL = Boolean.getBoolean("reality.outerGodBenchmark")
            && "1".equals(System.getenv("RF_OUTER_GOD_SPARSE_AIR_FILL"));
    static int queuedPerEncoder() {
        return Boolean.getBoolean("reality.outerGodBenchmark")
                && "1".equals(System.getenv("RF_OUTER_GOD_EARLY_ENCODERS")) ? 2 : 4;
    }
    public static String profile(){return PROFILE_NAME;}
    public static boolean fullSkySourceScan(){return PROFILE_NAME.equals("legacy-sky-source");}
    public static boolean legacyRefreshQuota(){return PROFILE_NAME.equals("legacy-refresh-quota");}
    private static boolean wide(){return switch(PROFILE){case "wide","parallel","inline-diff","combined" -> true;default -> false;};}
    public static boolean directProgress(){return !PROFILE.equals("legacy-progress");}
    public static int scanWindow(){return wide()||PROFILE.equals("scan-audit")?1024:128;}
    public static int preparing(){return wide()?256:64;}
    // Let the existing 64 preparation slots feed the worker between server ticks.
    // Sending, applying, byte budgets and the shared executor remain unchanged.
    public static int encodeQueue(){return wide()?256:PROFILE.equals("legacy-scheduling")?32:64;}
    public static int encodeThreads(){return PROFILE.equals("parallel")?4:1;}
    public static int decodeThreads(){return PROFILE.equals("parallel")?4:1;}
    /** Independent section-writer comparison in the isolated game, with identical transfer and light settings. */
    public static int measuredSectionWriters() {
        if (!Boolean.getBoolean("reality.outerGodBenchmark")) return 0;
        String count = System.getenv("RF_OUTER_GOD_SECTION_WRITERS");
        return "1".equals(count) ? 1 : "6".equals(count) ? 6 : 0;
    }
    public static int ordinaryWindow(){return wide()?192:128;}
    public static boolean inlineDifference(){return switch(PROFILE){
        case "short-diff","inline-diff","combined" -> true;
        default -> false;
    };}
    /** Runtime capability gating stays in the client compatibility layer. */
    public static boolean buildingWorkflow(){return PROFILE.equals("default")||workflowExperiment();}
    public static boolean workflowExperiment(){return PROFILE.equals("workflow")||(Boolean.getBoolean("reality.buildingCacheSmoke")&&Boolean.getBoolean("reality.buildingWorkflow"));}
    public static boolean frameLightWork(){return PROFILE.equals("default")||PROFILE.equals("workflow");}
    public static boolean lightQueueReuse(){return frameLightWork()||PROFILE.equals("light-queue");}
    public static boolean clientContinuation(){return PROFILE.equals("default")||PROFILE.equals("workflow")||PROFILE.equals("light-pipeline")||PROFILE.equals("legacy-light-work");}
    public static long lightBatchNanos(){return clientContinuation()?50_000_000L:PROFILE.equals("light-batch")?100_000_000L:0;}
    static BuildingPendingSet.Order pendingOrder(){return switch(PROFILE){
        case "column-order"->BuildingPendingSet.Order.COLUMN;
        case "default","workflow","sky-order","short-diff","legacy-scheduling","legacy-diff","scan-audit","light-batch","light-pipeline","legacy-light","legacy-light-work"->BuildingPendingSet.Order.SKY_FRONTIER;
        default->BuildingPendingSet.Order.DISTANCE;
    };}
}
