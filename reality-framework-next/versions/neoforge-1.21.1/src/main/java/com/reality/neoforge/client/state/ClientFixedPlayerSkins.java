package com.reality.neoforge.client.state;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.reality.core.creator.player.PlayerIdentity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Native profile/skin loading, shared across targets and peek views; never blocks rendering. */
public final class ClientFixedPlayerSkins {
    private static final class Source {
        PlayerInfo online;
        CompletableFuture<PlayerSkin> loading;
        long retryAt;
        PlayerSkin own, borrowed, result;
    }
    private static final Cache<String,Source> SOURCES=CacheBuilder.newBuilder().maximumSize(256)
            .expireAfterAccess(Duration.ofMinutes(10)).build();

    public static PlayerSkin skin(String requested,PlayerSkin original) {
        String id=PlayerIdentity.normalize(requested).toLowerCase(Locale.ROOT);
        if(id.isEmpty())return original;
        Source source=SOURCES.getIfPresent(id);
        if(source==null){source=new Source();SOURCES.put(id,source);}
        var mc=Minecraft.getInstance();var connection=mc.getConnection();
        // The cache key is case-folded, but vanilla's getPlayerInfo(String) is
        // case-sensitive. Match the online profile before consulting external
        // accounts, including offline/LAN players whose UUID differs from Mojang's.
        var info=connection==null?null:id.length()==36?connection.getPlayerInfo(UUID.fromString(id)):
                connection.getOnlinePlayers().stream().filter(p->p.getProfile().getName().equalsIgnoreCase(id)).findFirst().orElse(null);
        if(info!=null)source.online=info;
        PlayerSkin borrowed;
        if(source.online!=null)borrowed=source.online.getSkin();
        else {
            if(source.loading==null||source.loading.isDone()&&source.loading.getNow(null)==null&&System.nanoTime()>=source.retryAt){
                source.retryAt=System.nanoTime()+Duration.ofMinutes(1).toNanos();
                var profile=id.length()==36?SkullBlockEntity.fetchGameProfile(UUID.fromString(id)):SkullBlockEntity.fetchGameProfile(id);
                source.loading=profile.thenComposeAsync(p->p.isPresent()?mc.getSkinManager().getOrLoad(p.get()):CompletableFuture.completedFuture(null),mc)
                        .exceptionally(error->null);
            }
            borrowed=source.loading.getNow(null);
        }
        if(borrowed==null)return original;
        if(!borrowed.equals(source.borrowed)||!original.equals(source.own)){
            source.borrowed=borrowed;source.own=original;
            source.result=new PlayerSkin(borrowed.texture(),borrowed.textureUrl(),original.capeTexture(),original.elytraTexture(),borrowed.model(),borrowed.secure());
        }
        return source.result;
    }
    static void clear(){SOURCES.invalidateAll();}
    private ClientFixedPlayerSkins() {}
}
