package com.reality.neoforge.compat;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import net.neoforged.fml.loading.FMLLoader;

/** Do not load optional mod classes (especially client renderers) during discovery. */
public final class OptionalCompatMixinPlugin implements IMixinConfigPlugin {
    /** Both optional packet guards and the reflection adapter share this gate. */
    public static boolean sophisticatedInventorySupported(){
        var mods=FMLLoader.getLoadingModList().getMods();
        return mods.stream().anyMatch(mod->mod.getModId().equals("sophisticatedbackpacks")&&mod.getVersion().toString().equals("3.26.21"))
                &&mods.stream().anyMatch(mod->mod.getModId().equals("sophisticatedcore")&&mod.getVersion().toString().equals("1.5.35"));
    }
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if(mixin.contains("SophisticatedInventory"))return sophisticatedInventorySupported();
        if(mixin.contains("SoundPhysicsFilter"))return FMLLoader.getLoadingModList().getMods().stream().anyMatch(mod->mod.getModId().equals("sound_physics_remastered")&&mod.getVersion().toString().equals("1.21.1-1.5.1"));
        if(mixin.contains("Axiom"))return FMLLoader.getLoadingModList().getMods().stream().anyMatch(mod->mod.getModId().equals("axiom")&&mod.getVersion().toString().equals("6.1.3"));
        if(mixin.contains("AdAstraFloodFill"))return FMLLoader.getLoadingModList().getMods().stream().anyMatch(mod->mod.getModId().equals("ad_astra")&&mod.getVersion().toString().equals("1.16.26"));
        if(mixin.contains("Ysm")&&Boolean.getBoolean("reality.compatSmokeBaseline"))return false;
        String id = mixin.contains("Ysm") ? "yes_steve_model" : "jade";
        return FMLLoader.getLoadingModList().getMods().stream().anyMatch(mod ->
                mod.getModId().equals(id) && (id.equals("jade")
                        ? mod.getVersion().toString().startsWith("15.")
                        : mod.getVersion().toString().equals(mixin.contains("Ysm241")?"2.4.1":"2.6.5-neoforge+mc1.21.1")));
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
