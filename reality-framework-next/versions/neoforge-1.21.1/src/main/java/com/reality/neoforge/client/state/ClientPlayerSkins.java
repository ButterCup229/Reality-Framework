package com.reality.neoforge.client.state;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.Entry;

/** Uses the original, native player-list skin. Never chains through another disguised entity. */
public final class ClientPlayerSkins {
    private static final class Choice {
        final UUID source; final PlayerInfo original;
        final com.reality.core.creator.appearance.VisualAssetReference asset;final String model;
        String playerId="";
        PlayerSkin own, borrowed, result;
        Choice(UUID source,PlayerInfo original){this(source,original,null,null);}
        Choice(UUID source,PlayerInfo original,com.reality.core.creator.appearance.VisualAssetReference asset,String model){this.source=source;this.original=original;this.asset=asset;this.model=model;}
    }
    private static final Map<UUID, Choice> CHOICES = new HashMap<>();
    private ClientPlayerSkins() {}

    static void accept(UUID target, List<Entry> entries) {
        // Skin qualification is resolved by server-side check/range cards. The compiler/core
        // allow only loaded/no-sight skin entries; glow/value camera filters are not skin gates.
        var entry = PlayerViewSelection.select(entries, ignored -> true).get("skin");
        if (entry == null || !entry.enabled() || entry.ysm()!=null) { remove(target); return; }
        var previous = CHOICES.get(target);
        com.reality.neoforge.client.resource.ClientPublishedEntityTextures.projectionChanged(target,entry.skinAsset());
        if(!entry.skinPlayer().isEmpty()){
            if(previous!=null&&previous.playerId.equals(entry.skinPlayer()))return;
            var choice=new Choice(null,null);choice.playerId=entry.skinPlayer();CHOICES.put(target,choice);return;
        }
        if(entry.skinAsset()!=null){
            if(previous!=null&&entry.skinAsset().equals(previous.asset)&&entry.skinModel().equals(previous.model))return;
            CHOICES.put(target,new Choice(null,null,entry.skinAsset(),entry.skinModel()));return;
        }
        if (previous != null && Objects.equals(previous.source,entry.skinSource()) && previous.original != null) return;
        var connection = Minecraft.getInstance().getConnection();
        CHOICES.put(target, new Choice(entry.skinSource(), connection == null ? null : connection.getPlayerInfo(entry.skinSource())));
    }

    public static PlayerSkin override(AbstractClientPlayer target, PlayerSkin original) {
        if(com.reality.neoforge.client.peek.PeekPlayerScope.active(target))return com.reality.neoforge.client.peek.PeekPlayerScope.skin(target,original);
        ClientPlayerViewCache.syncLevel();
        if (target.isRemoved() || target.level() != Minecraft.getInstance().level) return original;
        var choice = CHOICES.get(target.getUUID());
        if (choice == null) return original;
        if(!choice.playerId.isEmpty())return ClientFixedPlayerSkins.skin(choice.playerId,original);
        if(choice.asset!=null){
            var location=com.reality.neoforge.client.resource.ClientPublishedEntityTextures.texture(choice.asset);
            if(location==null)return original;
            if(choice.result==null||!original.equals(choice.own)||!choice.result.texture().equals(location)){
                choice.own=original;choice.result=new PlayerSkin(location,null,original.capeTexture(),original.elytraTexture(),choice.model.equals("slim")?PlayerSkin.Model.SLIM:PlayerSkin.Model.WIDE,false);
            }
            return choice.result;
        }
        var connection = Minecraft.getInstance().getConnection();
        var info = connection == null ? null : connection.getPlayerInfo(choice.source);
        // A reconnect/profile refresh replaces PlayerInfo without changing the source UUID
        // or server projection. Retain the old supplier only while the donor is offline.
        if (info != null && info != choice.original) {
            choice = new Choice(choice.source, info); CHOICES.put(target.getUUID(), choice);
        }
        if (choice.original == null) return original;
        // Keeping PlayerInfo retains vanilla's asynchronous skin supplier if the source logs out.
        // Only the skin and arm model change: the target keeps its own cape/elytra and all identity.
        var skin = choice.original.getSkin();
        if (!skin.equals(choice.borrowed) || !original.equals(choice.own)) {
            choice.borrowed=skin;choice.own=original;
            choice.result=new PlayerSkin(skin.texture(), skin.textureUrl(), original.capeTexture(),
                    original.elytraTexture(), skin.model(), skin.secure());
        }
        return choice.result;
    }

    static void remove(UUID target) { CHOICES.remove(target);com.reality.neoforge.client.resource.ClientPublishedEntityTextures.removeProjection(target); }
    static void clear() { for(var id:List.copyOf(CHOICES.keySet()))remove(id);ClientFixedPlayerSkins.clear(); }
}
