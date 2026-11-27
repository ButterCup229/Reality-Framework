package com.reality.neoforge.compat;

import java.nio.file.Path;
import net.neoforged.fml.ModList;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;

/** Resolve the engine selected by NeoForge, including when the mod file was renamed. */
public final class KubeJsRuntime {
    private KubeJsRuntime() {}

    public static Path rhinoJar() {
        var mods = ModList.get();
        if (!mods.isLoaded("kubejs") || !mods.isLoaded("rhino")) {
            throw new IllegalStateException("这张高级代码卡需要在运行世界的一端安装 KubeJS 和 Rhino。");
        }
        requireVersion(mods, "kubejs", "2101.7.2-build.381");
        requireVersion(mods, "rhino", "2101.2.7-build.85");
        return mods.getModFileById("rhino").getFile().getFilePath();
    }

    private static void requireVersion(ModList mods, String id, String minimum) {
        var installed = mods.getModContainerById(id).orElseThrow().getModInfo().getVersion();
        if (installed.compareTo(new DefaultArtifactVersion(minimum)) < 0
                || installed.compareTo(new DefaultArtifactVersion("2102")) >= 0) {
            throw new IllegalStateException("高级代码卡需要兼容的 " + id + " 版本，当前为 " + installed
                    + "，支持范围为 [" + minimum + ", 2102)。");
        }
    }
}
