package com.reality.neoforge.compat;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Unproven shader tuning is opt-in at launch. Disabled means no shader hot-path injection. */
public final class RenderTuningMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (mixin.endsWith(".SodiumPeekContextMixin") || mixin.endsWith(".SodiumPeekSliceMixin") || mixin.endsWith(".SodiumPeekMetricsMixin") || mixin.endsWith(".SodiumUploadMetricsMixin")) {
            if((mixin.endsWith(".SodiumPeekMetricsMixin")||mixin.endsWith(".SodiumUploadMetricsMixin"))&&!Boolean.getBoolean("reality.pipelineMetrics"))return false;
            var mods = FMLLoader.getLoadingModList().getMods();
            String sodium = mods.stream().filter(mod -> mod.getModId().equals("sodium"))
                    .map(mod -> mod.getVersion().toString()).findFirst().orElse("");
            String minecraft = mods.stream().filter(mod -> mod.getModId().equals("minecraft"))
                    .map(mod -> mod.getVersion().toString()).findFirst().orElse("");
            return com.reality.neoforge.compat.sodium.SodiumPeekGate.supports(
                    com.reality.neoforge.compat.sodium.SodiumPeekGate.hooksRequested(), minecraft, sodium,
                    mods.stream().filter(mod -> mod.getModId().equals("iris")).map(mod -> mod.getVersion().toString()).findFirst().orElse(""),
                    mods.stream().anyMatch(mod -> mod.getModId().equals("oculus")));
        }
        if (mixin.endsWith(".SectionCompileMetricsMixin") || mixin.endsWith(".VertexUploadMetricsMixin"))
            return Boolean.getBoolean("reality.nativeRenderMetrics")
                    && FMLLoader.getLoadingModList().getMods().stream().noneMatch(mod ->
                    Set.of("sodium", "embeddium", "rubidium", "iris", "oculus").contains(mod.getModId()));
        if (!mixin.endsWith(".ShaderSamplerLocationMixin")) return true;
        return Boolean.getBoolean("reality.reuseShaderSamplerLocations")
                && FMLLoader.getLoadingModList().getMods().stream()
                .noneMatch(mod -> mod.getModId().equals("iris") || mod.getModId().equals("oculus"));
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
