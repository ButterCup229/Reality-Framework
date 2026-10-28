package com.reality.neoforge.creator.media;

import com.reality.common.creator.media.MediaDraftStore;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.resource.ResourceId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.resource.NeoForgeServerResourceManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.io.IOException;
import java.util.*;

public final class MediaPublication {
    private static MinecraftServer server;private static MediaDraftStore store;
    private static MediaDraftStore store(MinecraftServer current)throws IOException{
        if(server!=current||store==null){store=new MediaDraftStore(RealityMod.getInstance().getPathProvider().resolveWorldPaths(current).dataDir());server=current;}return store;
    }
    public static void clear(){server=null;store=null;}
    public static JsonObject upload(ServerPlayer player,JsonObject body)throws IOException{
        if(!player.hasPermissions(2))throw new IOException("需要创作权限");
        if(body.has("operation")&&body.get("operation").getAsString().equals("read")){
            if(!Set.of("operation","hash","part").equals(body.keySet()))throw new IOException("媒体读取字段无效");
            String hash=body.get("hash").getAsString();int part=body.get("part").getAsBigDecimal().intValueExact();var bytes=store(player.getServer()).read(hash,RealityMod.getInstance().getPathProvider().resolveWorldPaths(player.getServer()).assetsDir());int parts=(bytes.length+MediaDraftStore.CHUNK-1)/MediaDraftStore.CHUNK;
            if(part<0||part>=parts)throw new IOException("媒体读取分片无效");var out=new JsonObject();out.addProperty("parts",parts);out.addProperty("data",Base64.getEncoder().encodeToString(Arrays.copyOfRange(bytes,part*MediaDraftStore.CHUNK,Math.min(bytes.length,(part+1)*MediaDraftStore.CHUNK))));return out;
        }
        if(!Set.of("hash","part","parts","data").equals(body.keySet()))throw new IOException("媒体请求字段无效");
        var hash=body.get("hash").getAsString();String encoded=body.get("data").getAsString();if(encoded.length()>700000)throw new IOException("媒体分片过大");
        var result=store(player.getServer()).upload(player.getUUID(),hash,body.get("part").getAsBigDecimal().intValueExact(),body.get("parts").getAsBigDecimal().intValueExact(),Base64.getDecoder().decode(encoded));
        var out=new JsonObject();out.addProperty("complete",result.isPresent());if(result.isPresent()){var media=result.get();out.addProperty("resource","reality:media/"+hash+".rfm");out.addProperty("hash",hash);out.addProperty("kind",media.kind());out.addProperty("seconds",media.seconds);}return out;
    }
    public static List<CanvasMediaAction> actions(Collection<CanvasEventProgram> programs){return programs.stream().flatMap(p->p.nodes().stream()).filter(n->n.effect()!=null&&n.effect().mediaAction()!=null).map(n->n.effect().mediaAction()).distinct().toList();}
    public static void publish(ServerPlayer player,Collection<CanvasEventProgram> programs)throws IOException{
        var actions=actions(programs);if(actions.isEmpty())return;
        if(!player.hasPermissions(2))throw new IOException("需要创作权限");
        var paths=RealityMod.getInstance().getPathProvider().resolveWorldPaths(player.getServer());store(player.getServer()).publish(actions,paths.assetsDir());
        var resources=new LinkedHashMap<ResourceId,String>();for(var a:actions)if(a.hasResource())resources.put(ResourceId.parse(a.resource()),a.hash());
        NeoForgeServerResourceManager.getInstance().ensureMediaPublished(player.getServer(),resources);
    }
    private MediaPublication(){}
}
