package com.reality.neoforge.client.render.entity;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.client.resource.ClientPublishedEntityTextures;
import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import java.util.Objects;

/** Render-thread scope for an exact displayed body, including independent peek dummies.
 * A null reference explicitly requests the native texture; it never borrows the normal view.
 * This scope does not request resources, evaluate conditions or alter any physical entity. */
public final class ClientEntityTextureOverride {
    private static Scope current;
    public static final class Scope implements AutoCloseable {
        private final Entity displayed;
        private final VisualAssetReference reference;
        private final java.util.Map<String,VisualAssetReference> layers;
        private final Scope previous;
        private ResourceLocation preview;
        private java.util.Map<String,ResourceLocation> previewLayers=java.util.Map.of();
        private boolean closed;
        private Scope(Entity displayed,VisualAssetReference reference,java.util.Map<String,VisualAssetReference> layers){this.displayed=Objects.requireNonNull(displayed);this.reference=reference;this.layers=java.util.Map.copyOf(layers);previous=current;current=this;}
        @Override public void close(){if(closed)return;closed=true;if(current==this)current=previous;}
    }
    public static Scope push(Entity displayed,VisualAssetReference reference){return push(displayed,reference,java.util.Map.of());}
    public static Scope push(Entity displayed,VisualAssetReference reference,java.util.Map<String,VisualAssetReference> layers){return new Scope(displayed,reference,layers);}
    public static Scope preview(Entity displayed,ResourceLocation texture,java.util.Map<String,ResourceLocation> layers){var scope=new Scope(displayed,null,java.util.Map.of());scope.preview=texture;scope.previewLayers=java.util.Map.copyOf(layers);return scope;}
    public static ResourceLocation layer(ResourceLocation original){
        if(current==null||!original.getNamespace().equals("minecraft"))return original;
        String key=com.reality.core.creator.appearance.NativeEntityLayers.layer(original.getPath());
        if(key!=null&&current.previewLayers.containsKey(key))return current.previewLayers.get(key);
        var texture=key==null?null:ClientPublishedEntityTextures.texture(current.layers.get(key));return texture==null?original:texture;
    }
    public static boolean active(Entity displayed){return current!=null&&current.displayed==displayed;}
    public static ResourceLocation texture(Entity displayed,ResourceLocation vanilla){
        if(displayed instanceof Player)return vanilla;
        if(active(displayed)&&current.preview!=null)return current.preview;
        VisualAssetReference ref;
        if(active(displayed))ref=current.reference;
        else {
            var view=ClientEntityProjectionCache.get(displayed);
            // If a different-species disguise failed, the native body must keep its own UV
            // texture. Successfully displayed disguise copies always have an explicit scope.
            if(view==null||!view.disguise().isBlank()
                    &&!BuiltInRegistries.ENTITY_TYPE.getKey(displayed.getType()).equals(ResourceLocation.tryParse(view.disguise())))return vanilla;
            ref=view.visualAsset();
        }
        var texture=ClientPublishedEntityTextures.texture(ref);return texture==null?vanilla:texture;
    }
    public static void clear(){current=null;}
    private ClientEntityTextureOverride(){}
}
