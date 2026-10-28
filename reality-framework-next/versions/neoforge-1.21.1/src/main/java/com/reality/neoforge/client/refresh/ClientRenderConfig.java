package com.reality.neoforge.client.refresh;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client-local scheduling only. Does not change server state, lighting or renderer ownership. */
public final class ClientRenderConfig {
    public enum RefreshOrder { VISIBLE_FIRST, NEAR_FIRST, FIFO }

    private static final int DEFAULT_SECTIONS_PER_TICK = 16;
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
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
                    "All are progressive with bounded work, never an atomic scene-presentation barrier.",
                    "Unknown/stale visibility falls back to NEAR_FIRST without offscreen throttling.")
            .translation("reality.configuration.buildingRefreshOrder")
            .defineEnum("buildingRefreshOrder", RefreshOrder.VISIBLE_FIRST);
    private static final ModConfigSpec.IntValue SECTIONS = BUILDER
            .comment("Maximum refresh queue entries processed per client tick (not mesh worker count).",
                    "High values can trade higher mesh/upload spikes for faster completion.")
            .translation("reality.configuration.buildingRefreshSectionsPerTick")
            .defineInRange("buildingRefreshSectionsPerTick", DEFAULT_SECTIONS_PER_TICK, 1, 64);
    private static final ModConfigSpec.IntValue BACKGROUND_SECTIONS = BUILDER
            .comment("VISIBLE_FIRST only: maximum offscreen or first-mesh-wait entries per tick,",
                    "including FIFO fairness. This is part of, not additional to, the total budget.",
                    "Default 16 avoids stretching invalidation when native terrain is already visibility-deferred.",
                    "Lower values are optional: they limit notifications/polling, not GPU uploads or turn-time builds.")
            .translation("reality.configuration.buildingRefreshBackgroundSectionsPerTick")
            .defineInRange("buildingRefreshBackgroundSectionsPerTick", DEFAULT_SECTIONS_PER_TICK, 1, 64);
    private static final ModConfigSpec.DoubleValue MILLIS = BUILDER
            .comment("Soft CPU budget for dispatching refresh notifications. One dispatch cannot be",
                    "preempted. Mesh compilation, GPU upload and light propagation have separate costs.")
            .translation("reality.configuration.buildingRefreshDispatchMillis")
            .defineInRange("buildingRefreshDispatchMillis", 1.0, 0.1, 4.0);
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
    public static boolean automaticWorkAllocation() { return !SPEC.isLoaded() || AUTOMATIC_WORK.get(); }
    public static int interval() { return SPEC.isLoaded() ? INTERVAL.get() : 4; }
    public static int sections() { return SPEC.isLoaded() ? SECTIONS.get() : DEFAULT_SECTIONS_PER_TICK; }
    public static int backgroundSections() { return SPEC.isLoaded() ? BACKGROUND_SECTIONS.get() : DEFAULT_SECTIONS_PER_TICK; }
    public static long nanos() { return (long) ((SPEC.isLoaded() ? MILLIS.get() : 1.0) * 1_000_000); }
    public static int applyWaitTicks() { return SPEC.isLoaded() ? APPLY_WAIT.get() : 2; }
}
