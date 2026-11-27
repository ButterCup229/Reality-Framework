package com.reality.neoforge.creator.building;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-owned cache setting, independent of each client's render/cache budget. */
public final class BuildingMemoryConfig {
    private static final ModConfigSpec.Builder BUILDER=new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue DECODED=BUILDER
            .comment("Total on-demand saved-building decoded index cache, shared by all players, in MiB.",
                    "Old entries are automatically evicted as new views need space. Compressed sources,",
                    "unsaved edits, native chunks, client caches and meshes are separate; no forced GC.")
            .translation("reality.configuration.buildingDecodedCacheMemoryMiB")
            .defineInRange("buildingDecodedCacheMemoryMiB",128,16,1024);
    public static final ModConfigSpec SPEC=BUILDER.build();
    public static void register(net.neoforged.fml.ModContainer container){container.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER,SPEC,"reality-building-server.toml");}
    public static long bytes(){return (SPEC.isLoaded()?DECODED.get():128)*1048576L;}
    private BuildingMemoryConfig(){}
}
