package com.reality.neoforge.client.peek;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.Entity;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.Entry;
import com.reality.neoforge.network.peek.PeekProjectionPayload;
import java.util.*;

/** A transient player proxy can read only its alternate-view projection, never normal-view caches. */
public final class PeekPlayerScope implements AutoCloseable {
    private static PeekPlayerScope current;
    private final PeekPlayerScope previous;
    private final AbstractClientPlayer player;
    private final AbstractClientPlayer source;
    private final Map<String,Entry> entries;
    PeekPlayerScope(AbstractClientPlayer player,PeekProjectionPayload.PlayerVisual view){
        this(player,view,player);
    }
    PeekPlayerScope(AbstractClientPlayer player,PeekProjectionPayload.PlayerVisual view,AbstractClientPlayer source){
        previous=current;this.player=player;this.source=source;
        var mc=Minecraft.getInstance();double distance=mc.player==null?Double.POSITIVE_INFINITY:player.distanceTo(mc.player);Boolean[] sight={null};
        this.entries=com.reality.neoforge.client.state.PlayerViewSelection.select(view.entries(),e->{
            // Candidates were clipped to the current window; also recheck camera-dependent rules
            // between the bounded server snapshots, exactly as the ordinary player display does.
            if(e.range().equals("distance")&&distance>e.distance())return false;
            if(!e.requireSight())return true;
            if(sight[0]==null){var camera=mc.getCameraEntity()==null?mc.player:mc.getCameraEntity();sight[0]=mc.level!=null&&camera!=null&&mc.level.clip(new net.minecraft.world.level.ClipContext(mc.gameRenderer.getMainCamera().getPosition(),player.getEyePosition(),net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,camera)).getType()==net.minecraft.world.phys.HitResult.Type.MISS;}
            return sight[0];
        });current=this;
    }
    public static boolean active(Entity player){return current!=null&&current.player==player;}
    public static net.minecraft.world.entity.player.Player original(net.minecraft.world.entity.player.Player player){return active(player)?current.source:player;}
    public static Map<String,Entry> entries(Entity player){return active(player)?current.entries:Map.of();}
    public static PlayerSkin skin(AbstractClientPlayer target,PlayerSkin original){
        var entry=entries(target).get("skin");if(entry==null||!entry.enabled()||entry.ysm()!=null)return original;
        if(!entry.skinPlayer().isEmpty())return com.reality.neoforge.client.state.ClientFixedPlayerSkins.skin(entry.skinPlayer(),original);
        if(entry.skinAsset()!=null){var location=com.reality.neoforge.client.resource.ClientPublishedEntityTextures.texture(entry.skinAsset());return location==null?original:new PlayerSkin(location,null,original.capeTexture(),original.elytraTexture(),entry.skinModel().equals("slim")?PlayerSkin.Model.SLIM:PlayerSkin.Model.WIDE,false);}
        var connection=Minecraft.getInstance().getConnection();var info=connection==null?null:connection.getPlayerInfo(entry.skinSource());if(info==null)return original;var borrowed=info.getSkin();
        return new PlayerSkin(borrowed.texture(),borrowed.textureUrl(),original.capeTexture(),original.elytraTexture(),borrowed.model(),borrowed.secure());
    }
    @Override public void close(){current=previous;}
}
