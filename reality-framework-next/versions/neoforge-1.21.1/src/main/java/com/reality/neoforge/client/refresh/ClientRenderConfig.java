package com.reality.neoforge.client.refresh;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client-local scheduling only. Does not change server state, lighting or renderer ownership. */
public final class ClientRenderConfig {
    public enum RefreshOrder { VISIBLE_FIRST, NEAR_FIRST, FIFO }

    private static final int DEFAULT_SECTIONS_PER_TICK = 16;
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.EnumValue<com.reality.neoforge.creator.building.BuildingUpdateOrder> BUILDING_ORDER = BUILDER
            .comment("Building replacement and refresh order within the same layer priority.",
                    "NEAR_FIRST / FAR_FIRST / TOP_DOWN / BOTTOM_UP. Server preparation and client",
                    "application use the same preference when the server supports building-order-1.",
                    "Does not change overlap contents, quality, or per-frame/tick budgets.")
            .translation("reality.configuration.buildingUpdateOrder")
            .defineEnum("buildingUpdateOrder", com.reality.neoforge.creator.building.BuildingUpdateOrder.TOP_DOWN);
    private static final ModConfigSpec.BooleanValue AUTOMATIC_WORK = BUILDER
            .comment("Client-local CPU task admission: use 1-2 immutable composition tasks according to",
                    "available logical processors and render pressure; yield preview tasks to a busy renderer.",
                    "Does not bind cores, resize Sodium workers, change visual quality or network rates.",
                    "False retains one composition task and two owned preview slots.")
            .translation("reality.configuration.automaticWorkAllocation")
            .define("automaticWorkAllocation", true);
    private static final ModConfigSpec.IntValue INTERVAL = BUILDER
            .comment("Minimum client ticks between repeated refreshes of one section; new edits",
                    "are coalesced, never replayed as a queue of old visual states.")
            .translation("reality.configuration.buildingRefreshIntervalTicks")
            .defineInRange("buildingRefreshIntervalTicks", 4, 1, 20);
    private static final ModConfigSpec.EnumValue<RefreshOrder> ORDER = BUILDER
            .comment("VISIBLE_FIRST prioritizes sections intersecting the main camera frustum, with",
                    "bounded offscreen progress. NEAR_FIRST uses camera distance; FIFO uses insertion order.",
                    "Visible and offscreen work share one count budget. All are progressive.",
                    "Unknown/stale visibility falls back to NEAR_FIRST without offscreen throttling.")
            .translation("reality.configuration.buildingRefreshOrder")
            .defineEnum("buildingRefreshOrder", RefreshOrder.VISIBLE_FIRST);
    private static final ModConfigSpec.IntValue SECTIONS = BUILDER
            .comment("Shared visible/offscreen building work admission per client tick (not mesh worker count).",
                    "Structure processing consumes this allowance before work; its completed refreshes do not pay again.",
                    "Clearing actual blocks to air uses one section; matching air can update ownership immediately.",
                    "0 applies all ready structure. Refresh notifications have no time deadline.",
                    "High values can trade higher mesh/upload spikes for faster completion.")
            .translation("reality.configuration.buildingRefreshSectionsPerTick")
            .defineInRange("buildingRefreshSectionsPerTick", DEFAULT_SECTIONS_PER_TICK, 0, Integer.MAX_VALUE);
    private static final ModConfigSpec.BooleanValue SECTION_REPLACEMENT = BUILDER
            .comment("Apply complete structural cache sections through native palette decoding.",
                    "Existing block entities and sparse edits use the individual block update path.")
            .translation("reality.configuration.buildingSectionReplacement")
            .define("buildingSectionReplacement", true);
    private static final ModConfigSpec.IntValue BUILDING_CACHE_MIB = BUILDER
            .comment("Total decoded building-cache budget for this client, in MiB; shared by all sections.",
                    "Allocated on demand. Disk cache, vanilla chunks, meshes and GPU memory are separate.",
                    "Larger budgets retain more reusable states for repeated building switches.")
            .translation("reality.configuration.buildingCacheMemoryMiB")
            .defineInRange("buildingCacheMemoryMiB", 256, 16, 1024);
    private static final ModConfigSpec.IntValue APPLY_WAIT = BUILDER
            .comment("Coalesce this mod's cache-application refreshes until one section finishes.",
                    "Maximum wait from its first dirty notification; continuous edits never reset it.",
                    "0 disables staging. Only rendering notifications wait; world data is applied normally.")
            .translation("reality.configuration.buildingRefreshApplyWaitTicks")
            .defineInRange("buildingRefreshApplyWaitTicks", 2, 0, 4);
    public static final ModConfigSpec SPEC = BUILDER.build();

    private ClientRenderConfig() {}

    /** Keep Screen-typed lambda signatures out of the common mod entrypoint. */
    public static void register(net.neoforged.fml.ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, SPEC, "reality-render-client.toml");
        container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                (mod, parent) -> new net.neoforged.neoforge.client.gui.ConfigurationScreen(mod, parent));
    }

    public static RefreshOrder order() { return SPEC.isLoaded() ? ORDER.get() : RefreshOrder.VISIBLE_FIRST; }
    public static com.reality.neoforge.creator.building.BuildingUpdateOrder buildingOrder(){return SPEC.isLoaded()?BUILDING_ORDER.get():com.reality.neoforge.creator.building.BuildingUpdateOrder.NEAR_FIRST;}
    public static boolean automaticWorkAllocation() { return !SPEC.isLoaded() || AUTOMATIC_WORK.get(); }
    public static int interval() { return SPEC.isLoaded() ? INTERVAL.get() : 4; }
    public static int sections() { return SPEC.isLoaded() ? SECTIONS.get() : DEFAULT_SECTIONS_PER_TICK; }
    /** Compatibility for diagnostics: no separate stored/background setting. */
    public static int backgroundSections() { return sections(); }
    public static boolean sectionReplacement() { return !SPEC.isLoaded() || SECTION_REPLACEMENT.get(); }
    public static long buildingCacheBytes() { return (SPEC.isLoaded()?BUILDING_CACHE_MIB.get():256)*1048576L; }
    public static int applyWaitTicks() { return SPEC.isLoaded() ? APPLY_WAIT.get() : 2; }
}
