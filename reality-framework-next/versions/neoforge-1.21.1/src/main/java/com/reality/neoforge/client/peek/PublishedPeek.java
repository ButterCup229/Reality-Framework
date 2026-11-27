package com.reality.neoforge.client.peek;

import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.client.render.block.ClientBlueprintBlocks;
import com.reality.neoforge.client.resource.ClientPublishedEntityTextures;
import com.reality.neoforge.network.peek.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Thin client transport. Geometry/cache/rendering remain in the existing isolated peek renderer. */
public final class PublishedPeek {
    private record Source(String dimension,int mode,BlockPos pos,CanvasPeek profile){}
    private static Source source;
    private static Source failedSource;
    private static net.minecraft.client.multiplayer.ClientLevel probeLevel;
    private static final Map<BlockPos,Long> nativeWindows=new LinkedHashMap<>();
    private static PeekWindowProbe lastProbe;
    private static long nextProbe;
    public static void windowReply(PeekWindowProbe.Reply reply){
        var level=Minecraft.getInstance().level;
        if(level==null||level!=probeLevel||!reply.query().equals(lastProbe)||!level.dimension().location().equals(lastProbe.dimension()))return;
        nativeWindows.put(lastProbe.pos(),reply.bound()?level.getGameTime()+40:-(level.getGameTime()+80));
        lastProbe=null;
        while(nativeWindows.size()>64)nativeWindows.remove(nativeWindows.keySet().iterator().next());
    }
    private static CanvasPeek authorized;
    private static String identity="";
    private static int token,cursor,minimumToken,lastAccepted=-1;
    private static long requested=Long.MIN_VALUE,received=Long.MIN_VALUE;
    private static UUID subscription=UUID.randomUUID();
    private static PeekRequestPayload subscribedQuery;
    private static PeekProjectionPayload deltaBaseline;
    private static long deltaRevision,lastSubscriptionUpdate;
    private static boolean resync;
    private static boolean streaming(){var c=Minecraft.getInstance().getConnection();return c!=null&&c.hasChannel(PeekSubscriptionPayload.TYPE)&&c.hasChannel(PeekDeltaPayload.TYPE);}
    private static final Map<BlockPos,BlockState> blocks=new HashMap<>();
    private static Map<BlockPos,BlockState> blockSnapshot=Map.of();
    private static final Map<BlockPos,VisualAssetReference> textures=new HashMap<>();
    private static Map<BlockPos,VisualAssetReference> textureSnapshot=Map.of();
    private static Map<UUID,PeekProjectionPayload.Visual> entities=Map.of();
    private static Map<UUID,PeekProjectionPayload.ItemVisual> items=Map.of();
    private static Map<UUID,PeekProjectionPayload.PlayerVisual> players=Map.of();
    private static List<UUID> visibleEntities=List.of();
    public static boolean active(){var mc=Minecraft.getInstance();return source!=null&&!identity.isEmpty()&&mc.level!=null&&received!=Long.MIN_VALUE&&mc.level.getGameTime()>=received&&mc.level.getGameTime()-received<=30;}
    static boolean hasSource(){return source!=null;}
    static UUID subscription(){return subscription;}
    static CanvasPeek.Surface surface(){return active()&&authorized!=null?authorized.surface():null;}
    static boolean watch(){var mc=Minecraft.getInstance();return source!=null&&source.mode<2&&mc.player!=null&&(source.mode==0?mc.player.getMainHandItem():mc.player.getOffhandItem()).getItem() instanceof com.reality.neoforge.item.animation.TimepieceItem;}
    static BlockPos surfaceBlock(){return source!=null&&source.mode==2?source.pos:null;}
    static boolean surfaceHand(net.minecraft.world.item.ItemStack stack,net.minecraft.world.item.ItemDisplayContext display){
        if(!active()||watch()||source.mode>=2||!display.firstPerson())return false;
        var player=Minecraft.getInstance().player;if(player==null)return false;
        boolean right=player.getMainArm()==net.minecraft.world.entity.HumanoidArm.RIGHT;
        if(source.mode==1)right=!right;
        return (display==net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_RIGHT_HAND)==right
            &&net.minecraft.world.item.ItemStack.matches(stack,source.mode==0?player.getMainHandItem():player.getOffhandItem());
    }
    static Map<BlockPos,BlockState> blocks(){return blockSnapshot;}
    static Map<BlockPos,VisualAssetReference> textures(){return textureSnapshot;}
    static Map<UUID,PeekProjectionPayload.Visual> entities(){return entities;}
    static Map<UUID,PeekProjectionPayload.ItemVisual> items(){return items;}
    static Map<UUID,PeekProjectionPayload.PlayerVisual> players(){return players;}
    static void entities(List<? extends net.minecraft.world.entity.Entity> visible){visibleEntities=visible.stream().map(net.minecraft.world.entity.Entity::getUUID).limit(64).toList();}
    private static void clearProjection(){identity="";blocks.clear();blockSnapshot=Map.of();textures.clear();textureSnapshot=Map.of();entities=Map.of();items=Map.of();players=Map.of();received=Long.MIN_VALUE;ClientPublishedEntityTextures.clearPeekReferences();}
    public static void clear(){
        PeekBuildingCache.clear();
        if(subscribedQuery!=null&&streaming())PacketDistributor.sendToServer(new PeekSubscriptionPayload(subscription,PeekSubscriptionPayload.STOP,null));
        subscription=UUID.randomUUID();subscribedQuery=null;deltaBaseline=null;deltaRevision=0;resync=false;
        source=null;failedSource=null;clearProjection();visibleEntities=List.of();requested=Long.MIN_VALUE;cursor=0;token=token==Integer.MAX_VALUE?0:token+1;minimumToken=token;lastAccepted=-1;
    }
    static void disconnect(){clear();probeLevel=null;nativeWindows.clear();lastProbe=null;nextProbe=0;}
    /** A packet refresh must not turn a broken renderer back on every ten ticks. */
    static void failSource(){failedSource=source;clearProjection();visibleEntities=List.of();}
    private static Source select(){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;
        for(int hand=0;hand<2;hand++){
            var stack=hand==0?mc.player.getMainHandItem():mc.player.getOffhandItem();var d=BlueprintItem.definition(stack,mc.level).orElse(null);if(d==null)continue;
            var peek=d.resolve(new BlueprintContext(stack,mc.level,mc.player,d.references())).capabilities().peek();
            if(peek==null)continue;
            if(stack.getItem() instanceof com.reality.neoforge.item.animation.TimepieceItem){
                if(!com.reality.neoforge.item.animation.TimepieceItem.isOpen(stack))continue;
            }else if(peek.surface()==null&&!PublishedMeshPeek.canSeeThrough(stack))continue;
            return new Source(mc.level.dimension().location().toString(),hand,BlockPos.ZERO,peek);
        }
        // Looking at a published block selects that physical window; walking around it keeps it selected.
        boolean previousBlock=source!=null&&source.mode==2&&source.dimension.equals(mc.level.dimension().location().toString());
        var candidate=mc.hitResult instanceof BlockHitResult hit&&hit.getType()==HitResult.Type.BLOCK?hit.getBlockPos():previousBlock?source.pos:null;
        var selected=block(candidate);if(selected!=null)return selected;
        return previousBlock?block(source.pos):null;
    }
    private static Source block(BlockPos pos){
        var mc=Minecraft.getInstance();if(pos==null||pos.distToCenterSqr(mc.player.position())>32*32||!mc.level.hasChunkAt(pos))return null;
        if(mc.level.getBlockEntity(pos) instanceof BlueprintBlockEntity b){
            var d=b.definition().orElse(null);if(d==null)return null;
            var peek=d.canvas().resolve("","",b.context(mc.player,d)).capabilities().peek();
            return peek==null||peek.surface()==null&&!PublishedMeshPeek.canSeeThrough(pos)?null:new Source(mc.level.dimension().location().toString(),2,pos.immutable(),peek);
        }
        if(probeLevel!=mc.level){probeLevel=mc.level;nativeWindows.clear();lastProbe=null;nextProbe=0;}
        if(mc.getConnection()==null||!mc.getConnection().hasChannel(PeekWindowProbe.TYPE))return null;
        long now=mc.level.getGameTime(),expires=nativeWindows.getOrDefault(pos,0L);
        boolean known=expires>0&&now<=expires;
        if(!known&&expires<0&&now < -expires)return null;
        if((!known||expires-now<=10)&&now>=nextProbe&&mc.hitResult instanceof BlockHitResult hit
                &&hit.getType()==HitResult.Type.BLOCK&&pos.equals(hit.getBlockPos())){
            lastProbe=new PeekWindowProbe(mc.level.dimension().location(),pos.immutable());nextProbe=now+5;
            PacketDistributor.sendToServer(lastProbe);
        }
        // A live subscription reauthorizes the placed window independently of the ray.
        if(!known&&!(active()&&source.mode==2&&source.pos.equals(pos)))return null;
        return PublishedMeshPeek.canSeeThrough(pos)?new Source(mc.level.dimension().location().toString(),2,pos.immutable(),null):null;
    }
    static void tick(){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null){clear();return;}
        Source next;try{next=select();}catch(RuntimeException invalid){next=null;}
        if(!Objects.equals(next,source)){
            boolean was=source!=null;clear();source=next;
            if(was||next!=null)PeekSession.resetPublished();
        }
        if(source==null||Objects.equals(source,failedSource))return;
        PeekBuildingCache.tick();
        long now=mc.level.getGameTime();
        if(received!=Long.MIN_VALUE&&(now<received||now-received>30)){entities=Map.of();items=Map.of();players=Map.of();received=Long.MIN_VALUE;ClientPublishedEntityTextures.clearPeekReferences();}
        if(requested!=Long.MIN_VALUE&&now>=requested&&now-requested<10)return;requested=now;
        var loaded=ClientBlueprintBlocks.peekPositions(mc.player.blockPosition(),PeekSession.renderDistance());var retained=new HashSet<>(loaded);
        if(source.mode==2)retained.add(source.pos);
        if(blocks.keySet().retainAll(retained))blockSnapshot=Map.copyOf(blocks);
        if(textures.keySet().retainAll(retained))textureSnapshot=Map.copyOf(textures);
        if(cursor>=loaded.size())cursor=0;var batch=loaded.subList(cursor,Math.min(loaded.size(),cursor+256));cursor+=batch.size();
        if(token==Integer.MAX_VALUE){clear();PeekSession.resetPublished();return;}
        if(streaming()){
            if(subscribedQuery!=null&&subscribedQuery.blocks().equals(batch)&&subscribedQuery.entities().equals(visibleEntities)
                    &&now>=lastSubscriptionUpdate&&now-lastSubscriptionUpdate<40){
                PacketDistributor.sendToServer(new PeekSubscriptionPayload(subscription,resync?PeekSubscriptionPayload.RESYNC:PeekSubscriptionPayload.RENEW,null));resync=false;
            }else{
                token++;subscribedQuery=new PeekRequestPayload(token,source.mode,source.pos,batch,visibleEntities);
                deltaBaseline=null;resync=false;lastSubscriptionUpdate=now;
                PacketDistributor.sendToServer(new PeekSubscriptionPayload(subscription,PeekSubscriptionPayload.UPDATE,subscribedQuery));
            }
        }else{token++;PacketDistributor.sendToServer(new PeekRequestPayload(token,source.mode,source.pos,batch,visibleEntities));}
    }
    public static void accept(PeekProjectionPayload payload){
        accept(payload,false);
    }
    public static void acceptDelta(PeekDeltaPayload delta){
        var mc=Minecraft.getInstance();
        if(!streaming()||source==null||subscribedQuery==null||!delta.session().equals(subscription)||delta.revision()<=deltaRevision
                ||delta.changes().token()!=subscribedQuery.token()||mc.level==null||!delta.changes().dimension().equals(mc.level.dimension().location().toString()))return;
        PeekProjectionPayload next;
        try{next=delta.apply(deltaBaseline,deltaRevision);}catch(IllegalArgumentException mismatch){
            deltaBaseline=null;resync=true;clearProjection();PeekSession.resetPublished();return;
        }
        deltaBaseline=next;deltaRevision=delta.revision();
        boolean removed=false,removedTexture=false;
        for(var pos:subscribedQuery.blocks())if(!next.blocks().containsKey(pos.asLong())){
            removed|=blocks.remove(pos)!=null;removedTexture|=textures.remove(pos)!=null;
        }
        if(removed)blockSnapshot=Map.copyOf(blocks);if(removedTexture)textureSnapshot=Map.copyOf(textures);
        accept(next,true);
    }
    private static void accept(PeekProjectionPayload payload,boolean stream){
        var mc=Minecraft.getInstance();if(source==null||Objects.equals(source,failedSource)||mc.player==null||mc.level==null||payload.token()<minimumToken||payload.token()>token||(stream?payload.token()<lastAccepted:payload.token()<=lastAccepted)||!payload.dimension().equals(mc.level.dimension().location().toString()))return;
        lastAccepted=payload.token();
        if(payload.profile()==null||source.profile!=null&&!payload.profile().equals(source.profile)||payload.identity().isEmpty()){
            boolean wasActive=!identity.isEmpty();clearProjection();if(wasActive)PeekSession.resetPublished();return;
        }
        authorized=payload.profile();
        boolean fresh=!identity.equals(payload.identity());if(fresh){blocks.clear();textures.clear();entities=Map.of();}
        identity=payload.identity();received=mc.level.getGameTime();
        boolean changed=fresh;
        for(var entry:payload.blocks().entrySet()){
            var pos=BlockPos.of(entry.getKey());
            var state=Block.stateById(entry.getValue());
            if(blocks.put(pos,state)!=state)changed=true;
        }
        boolean texturesChanged=mergeTextures(textures,payload)||fresh;
        if(changed)blockSnapshot=Map.copyOf(blocks);
        if(texturesChanged)textureSnapshot=Map.copyOf(textures);
        entities=payload.entities();
        items=payload.items();var refs=new HashSet<>(entityTextureReferences(entities));for(var item:items.values())if(item.asset()!=null)refs.add(item.asset());
        players=payload.players();for(var player:players.values())for(var entry:player.entries())if(entry.skinAsset()!=null)refs.add(entry.skinAsset());
        for(var view:players.values())for(var item:view.equipment().values())if(item.asset()!=null)refs.add(item.asset());
        for(var view:entities.values())for(var item:view.equipment().values())if(item.asset()!=null)refs.add(item.asset());
        ClientPublishedEntityTextures.peekReferencesChanged(refs);
        PeekSession.enabled=true;PeekSession.demo=false;PeekSession.timepiece=watch();PeekSession.hand=source.mode<2;PeekSession.dimension=payload.dimension();
        PeekSession.overrides.clear();PeekSession.overrides.putAll(payload.profile().overrides());
        if(source.mode==2&&fresh){
            var at=Vec3.atCenterOf(source.pos);var delta=mc.player.position().subtract(at);var normal=Math.abs(delta.x)>Math.abs(delta.z)?new Vec3(Math.signum(delta.x),0,0):new Vec3(0,0,Math.signum(delta.z)==0?1:Math.signum(delta.z));
            PeekSession.normal=normal;PeekSession.right=new Vec3(-normal.z,0,normal.x);PeekSession.center=at.add(normal.scale(.502));
        }
        if(fresh)PeekRenderer.invalidate();
    }
    /** Each packet replaces only its block batch, including an explicit return to native sprites. */
    static boolean mergeTextures(Map<BlockPos,VisualAssetReference> target,PeekProjectionPayload payload){
        boolean changed=false;
        for(var key:payload.blocks().keySet()){
            var pos=BlockPos.of(key);var texture=payload.textures().get(key);
            // An absent reference here never means "use the ordinary observer's texture".
            var previous=texture==null?target.remove(pos):target.put(pos,texture);
            if(!Objects.equals(previous,texture))changed=true;
        }
        return changed;
    }
    /** A full entity reply replaces the peek set; a missing ref explicitly means native, never normal view. */
    static Set<VisualAssetReference> entityTextureReferences(Map<UUID,PeekProjectionPayload.Visual> views){
        var references=new HashSet<VisualAssetReference>();
        for(var view:views.values())if(view.visible()){if(view.visualAsset()!=null)references.add(view.visualAsset());if(view.details()!=null)references.addAll(view.details().layerTextures().values());}
        return Set.copyOf(references);
    }
    private PublishedPeek(){}
}
