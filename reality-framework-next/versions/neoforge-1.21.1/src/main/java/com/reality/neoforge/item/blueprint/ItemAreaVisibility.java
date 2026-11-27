package com.reality.neoforge.item.blueprint;

import com.reality.neoforge.network.creator.ItemAreaViewPayload;
import com.reality.neoforge.network.creator.ItemAreaViewReply;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Short-lived camera feedback. Server distance, source ownership and building gates
 * are checked independently on every evaluation; unsolicited/replayed replies are ignored. */
public final class ItemAreaVisibility {
    private record Offer(long tick,String dimension,Map<UUID,Vec3> positions){}
    private static final class View {
        final Map<UUID,Vec3> next=new LinkedHashMap<>();
        final LinkedHashMap<Long,Offer> offered=new LinkedHashMap<>();
        Map<UUID,Vec3> visible=Map.of();
        long revision,accepted,expires;
        String dimension="";
    }
    private static final Map<UUID,View> views=new HashMap<>();
    static void clear(){views.clear();}
    static void begin(MinecraftServer server){
        views.keySet().removeIf(id->server.getPlayerList().getPlayer(id)==null);
    }
    static boolean visible(ServerPlayer player,UUID token,Vec3 position){
        var view=views.computeIfAbsent(player.getUUID(),key->new View());
        String dimension=player.level().dimension().location().toString();
        if(!dimension.equals(view.dimension)){view.dimension=dimension;view.visible=Map.of();view.offered.clear();view.next.clear();}
        if(view.next.size()<128||view.next.containsKey(token))view.next.put(token,position);
        var known=view.visible.get(token);
        return player.server.overworld().getGameTime()<=view.expires&&known!=null&&known.distanceToSqr(position)<=.25;
    }
    static void finish(MinecraftServer server){
        long now=server.overworld().getGameTime();if(now%4!=0)return;
        for(var entry:views.entrySet()){
            var player=server.getPlayerList().getPlayer(entry.getKey());if(player==null)continue;
            var view=entry.getValue();if(view.next.isEmpty()){view.visible=Map.of();view.offered.clear();continue;}
            long revision=++view.revision;var offered=Map.copyOf(view.next);
            view.offered.put(revision,new Offer(now,view.dimension,offered));
            while(view.offered.size()>4)view.offered.remove(view.offered.keySet().iterator().next());
            var points=offered.entrySet().stream().map(p->new ItemAreaViewPayload.Point(p.getKey(),p.getValue().x,p.getValue().y,p.getValue().z)).toList();
            PacketDistributor.sendToPlayer(player,new ItemAreaViewPayload(player.level().dimension().location(),revision,points));
            view.next.clear();
        }
    }
    public static void reply(ServerPlayer player,ItemAreaViewReply reply){
        var view=views.get(player.getUUID());if(view==null||reply.revision()<=view.accepted)return;
        var offer=view.offered.remove(reply.revision());long now=player.server.overworld().getGameTime();
        if(offer==null||now-offer.tick()>20||!offer.dimension().equals(player.level().dimension().location().toString())||!offer.positions().keySet().containsAll(reply.visible()))return;
        var selected=new HashMap<UUID,Vec3>();for(var token:reply.visible())selected.put(token,offer.positions().get(token));
        view.visible=Map.copyOf(selected);view.accepted=reply.revision();view.expires=now+10;
    }
    private ItemAreaVisibility(){}
}
