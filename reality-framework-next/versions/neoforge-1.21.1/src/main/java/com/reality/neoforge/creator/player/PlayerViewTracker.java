package com.reality.neoforge.creator.player;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.player.CanvasPlayerObjects;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.player.PlayerIdentity;
import com.reality.core.creator.player.PlayerSkinChoices;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTimeWindow;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Native tracking bounds recipients; only resolved, explicitly authored display values leave the server. */
@EventBusSubscriber(modid="reality")
public final class PlayerViewTracker {
    private static final class Tracking {
        final ResourceLocation dimension;final ArrayDeque<UUID> targets=new ArrayDeque<>();
        final Map<UUID,Memo> memos=new HashMap<>();final Map<UUID,List<ClientboundPlayerViewPayload.Entry>> sent=new HashMap<>();
        final Map<UUID,PlayerSkinChoices> skins=new HashMap<>();
        long lastWarning=Long.MIN_VALUE/2;
        Tracking(ServerPlayer player){dimension=player.level().dimension().location();targets.add(player.getUUID());}
    }
    private record Snapshot(Map<StudioDataInput,OptionalDouble> values,Map<String,CanvasRegion.Position> positions) implements StudioDataInput.Context {
        public boolean available(VariableDomain d){return d==VariableDomain.WORLD;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return variable(new StudioDataInput.Subject(d,null),id);}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
        public boolean available(StudioDataInput.Subject s){return s.domain()==VariableDomain.WORLD||s.domain()==VariableDomain.PLAYER&&(s.role()==StudioDataInput.Role.OBSERVER||s.role()==StudioDataInput.Role.TARGET);}
        public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return values.getOrDefault(StudioDataInput.variable(s,id.toString()),OptionalDouble.empty());}
        public OptionalDouble builtin(StudioDataInput.Subject s,String key){return values.getOrDefault(StudioDataInput.builtin(s,key),OptionalDouble.empty());}
        public CanvasRegion.Position position(String role){return positions.get(role);}
    }
    private record Reference(StudioDataInput input,VariableId id){}
    private record Plan(List<CanvasPlayerView> rules,List<Reference> refs,boolean positions,List<CanvasTimeWindow> windows){}
    private record Memo(Plan plan,Snapshot input,List<Boolean> windows,List<CanvasPlayerView.Output> outputs){}
    private static Plan plan=new Plan(List.of(),List.of(),false,List.of());
    private static final Map<UUID,Tracking> TRACKING=new HashMap<>();
    private record PeekTracking(CanvasPeek profile,Tracking tracking){}
    private static final Map<ServerPlayer,PeekTracking> PEEK=new WeakHashMap<>();
    private static long evaluations;
    public static long evaluations(){return evaluations;}
    private static Tracking tracking(ServerPlayer player){return TRACKING.compute(player.getUUID(),(id,old)->old!=null&&old.dimension.equals(player.level().dimension().location())?old:new Tracking(player));}
    @SubscribeEvent public static void start(PlayerEvent.StartTracking event){if(event.getEntity() instanceof ServerPlayer observer&&event.getTarget() instanceof ServerPlayer target){var t=tracking(observer);if(!t.targets.contains(target.getUUID()))t.targets.addLast(target.getUUID());}}
    @SubscribeEvent public static void stop(PlayerEvent.StopTracking event){if(event.getEntity() instanceof ServerPlayer observer){var t=TRACKING.get(observer.getUUID());if(t==null)return;var id=event.getTarget().getUUID();t.targets.remove(id);t.memos.remove(id);t.skins.remove(id);if(t.sent.remove(id)!=null)send(observer,new ClientboundPlayerViewPayload(t.dimension,id,true,List.of()));}}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){TRACKING.remove(event.getEntity().getUUID());PEEK.remove(event.getEntity());}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event){TRACKING.remove(event.getEntity().getUUID());PEEK.remove(event.getEntity());}
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){TRACKING.clear();PEEK.clear();plan=new Plan(List.of(),List.of(),false,List.of());evaluations=0;}
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event){
        if(!(event.getEntity() instanceof ServerPlayer observer)||observer.tickCount%5!=0)return;var t=tracking(observer);
        var rules=ExternalRuleService.playerViews();int count=Math.min(64,t.targets.size());
        for(int i=0;i<count;i++){var id=t.targets.removeFirst();var entity=observer.serverLevel().getEntity(id);if(!(entity instanceof ServerPlayer target)||target.isRemoved()){t.memos.remove(id);t.skins.remove(id);if(t.sent.remove(id)!=null)send(observer,new ClientboundPlayerViewPayload(t.dimension,id,true,List.of()));continue;}t.targets.addLast(id);
            List<ClientboundPlayerViewPayload.Entry> entries;
            try{entries=project(observer,target,rules,t);}catch(RuntimeException error){entries=List.of();t.skins.remove(id);long now=observer.serverLevel().getGameTime();if(now-t.lastWarning>=100){t.lastWarning=now;RealityMod.LOGGER.warn("玩家显示未执行，未发送私有输入：{}",error.toString());}}
            if(entries.isEmpty()){if(t.sent.remove(id)!=null)send(observer,new ClientboundPlayerViewPayload(t.dimension,id,true,List.of()));}
            else if(!entries.equals(t.sent.get(id))){t.sent.put(id,entries);send(observer,new ClientboundPlayerViewPayload(t.dimension,id,false,entries));}
        }
    }
    public static List<ClientboundPlayerViewPayload.Entry> supported(ServerPlayer observer,List<ClientboundPlayerViewPayload.Entry> entries){
        if(entries.stream().noneMatch(e->e.kind().equals("hide"))||observer.connection.hasChannel(com.reality.neoforge.network.entity.PlayerVisibilityPayload.TYPE))return entries;
        return entries.stream().filter(e->!e.kind().equals("hide")).toList();
    }
    static boolean hasHideEntry(ServerPlayer observer,ServerPlayer owner){
        var tracking=TRACKING.get(observer.getUUID());
        if(tracking==null||!tracking.dimension.equals(owner.level().dimension().location()))return false;
        var sent=tracking.sent.get(owner.getUUID());
        return sent!=null&&sent.stream().anyMatch(e->e.kind().equals("hide")&&e.enabled());
    }
    private static void send(ServerPlayer observer,ClientboundPlayerViewPayload payload){
        if(payload.entries().stream().noneMatch(e->e.kind().equals("hide"))){PacketDistributor.sendToPlayer(observer,payload);return;}
        var entries=supported(observer,payload.entries());
        if(entries==payload.entries())PacketDistributor.sendToPlayer(observer,new com.reality.neoforge.network.entity.PlayerVisibilityPayload(payload));
        else PacketDistributor.sendToPlayer(observer,new ClientboundPlayerViewPayload(payload.dimension(),payload.target(),entries.isEmpty(),entries));
    }
    /** Exact same path used by the tracker; tests may pass a chosen tracked pair without a client socket. */
    public static List<ClientboundPlayerViewPayload.Entry> project(ServerPlayer observer,ServerPlayer target){return project(observer,target,ExternalRuleService.playerViews(),tracking(observer));}
    private static List<ClientboundPlayerViewPayload.Entry> project(ServerPlayer observer,ServerPlayer target,List<CanvasPlayerView> rules,Tracking tracking){
        return project(observer,target,rules,tracking,null);
    }
    public static List<ClientboundPlayerViewPayload.Entry> preview(ServerPlayer observer,ServerPlayer target,CanvasPeek profile){
        var state=PEEK.get(observer);
        if(state==null||!state.profile().equals(profile)||!state.tracking().dimension.equals(observer.level().dimension().location())){state=new PeekTracking(profile,new Tracking(observer));PEEK.put(observer,state);}
        var tracking=state.tracking();
        if(tracking.memos.size()>=64&&!tracking.memos.containsKey(target.getUUID())){tracking.memos.clear();tracking.skins.clear();}
        return project(observer,target,ExternalRuleService.playerViews(),tracking,profile);
    }
    private static List<ClientboundPlayerViewPayload.Entry> project(ServerPlayer observer,ServerPlayer target,List<CanvasPlayerView> rules,Tracking tracking,CanvasPeek preview){
        var eventOutputs=PlayerDisplayEvents.outputs(target);
        var memos=tracking.memos;
        if(observer.level()!=target.level()||observer.isRemoved()||target.isRemoved()){memos.remove(target.getUUID());tracking.skins.remove(target.getUUID());return List.of();}
        if(rules.isEmpty()&&eventOutputs.isEmpty()){memos.remove(target.getUUID());var choices=tracking.skins.get(target.getUUID());if(choices!=null)choices.update(null,target.getUUID(),List::of,java.util.concurrent.ThreadLocalRandom.current());return List.of();}
        // Rebuild dependency metadata only on publication/toggle, not once for every observed pair.
        if(plan.rules()!=rules){var refs=new LinkedHashSet<StudioDataInput>();var windows=new LinkedHashSet<CanvasTimeWindow>();boolean positions=false;for(var rule:rules){refs.addAll(rule.references());positions|=rule.nodes().stream().anyMatch(n->n.region()!=null);rule.nodes().stream().map(CanvasPlayerView.Node::timeWindow).filter(Objects::nonNull).forEach(windows::add);}plan=new Plan(rules,refs.stream().map(r->new Reference(r,r.kind()==StudioDataInput.Kind.BUILTIN?null:VariableId.parse(r.key()))).toList(),positions,List.copyOf(windows));}
        var mod=RealityMod.getInstance();var service=mod.getPlayerStateManager().getPlayerStateService();
        // Display projection must not register holders or apply automatic bindings. Read the
        // already active states once per pair; missing states/variables remain missing.
        var observerState=service==null?null:service.get(observer.getUUID()).orElse(null);
        var targetState=service==null?null:service.get(target.getUUID()).orElse(null);
        var values=new LinkedHashMap<StudioDataInput,OptionalDouble>();
        for(var r:plan.refs()){
            var ref=r.input();OptionalDouble value;
            if(PlayerIdentity.input(ref)){var player=ref.role()==StudioDataInput.Role.OBSERVER?observer:target;value=PlayerIdentity.read(ref.key(),player.getUUID(),player.getGameProfile().getName());}
            else if(CanvasPlayerObjects.input(ref))value=PlayerObjectRuntime.read(ref.role()==StudioDataInput.Role.OBSERVER?observer:target,ref.key());else if(ref.source()==VariableDomain.WORLD)value=mod.getHolderBridge().ofLevel(observer.level()).effectiveRaw(r.id());
            else{var state=ref.role()==StudioDataInput.Role.OBSERVER?observerState:ref.role()==StudioDataInput.Role.TARGET?targetState:null;value=state==null?OptionalDouble.empty():state.effectiveRaw(r.id());}
            values.put(ref,value);
        }
        // A one-shot event owns its lifetime. Target and viewer conditions still read live bindings.
        for(var output:eventOutputs)for(var ref:output.display().visibilityReferences()){
            if(values.containsKey(ref))continue;
            var state=ref.role()==StudioDataInput.Role.OBSERVER?observerState:targetState;
            values.put(ref,state==null?OptionalDouble.empty():state.effectiveRaw(VariableId.parse(ref.key())));
        }
        for(var output:eventOutputs)if(output.display().kind().equals("value")){var id=VariableId.parse(output.display().variable());values.put(StudioDataInput.variable(new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.TARGET),id.toString()),targetState==null?OptionalDouble.empty():targetState.effectiveRaw(id));}
        var locations=plan.positions()?Map.of("observer",position(observer),"target",position(target)):Map.<String,CanvasRegion.Position>of();
        if(preview!=null){var context=preview.view(new Snapshot(Map.copyOf(values),locations));values.replaceAll((ref,value)->ref.read(context));}
        var snapshot=new Snapshot(Map.copyOf(values),locations);var previous=memos.get(target.getUUID());
        // The clock itself is not a dependency: only window open/closed transitions invalidate a view.
        long day=observer.serverLevel().getDayTime();var windows=plan.windows().stream().map(w->w.contains(day)).toList();
        if(previous==null||previous.plan()!=plan||!previous.input().equals(snapshot)||!previous.windows().equals(windows)){var outputs=new ArrayList<CanvasPlayerView.Output>();for(var rule:rules)if(rule.matchesPlayer(target.getUUID(),target.getGameProfile().getName()))outputs.addAll(rule.evaluate(snapshot,day));previous=new Memo(plan,snapshot,windows,List.copyOf(outputs));memos.put(target.getUUID(),previous);evaluations++;}
        var result=new LinkedHashSet<ClientboundPlayerViewPayload.Entry>();Boolean sight=null;double distance=observer.distanceToSqr(target);CanvasPlayerView.Output skinBest=null;boolean skinConflict=false;
        var outputs=new ArrayList<>(previous.outputs());outputs.addAll(eventOutputs);var eventSources=new HashSet<String>();eventOutputs.forEach(o->eventSources.add(o.source()));
        for(var output:outputs){var d=output.display();if(d.range().equals("distance")&&Math.sqrt(distance)>d.distance())continue;if(d.requireSight()){if(sight==null)sight=observer.hasLineOfSight(target);if(!sight)continue;}
            if(d.kind().equals("skin")){if(skinBest==null||output.priority()>skinBest.priority()){skinBest=output;skinConflict=false;}else if(output.priority()==skinBest.priority()){if(d.enabled()!=skinBest.display().enabled()||d.enabled()&&!d.skin().equals(skinBest.display().skin()))skinConflict=true;else if(eventSources.contains(output.source())&&!eventSources.contains(skinBest.source())||eventSources.contains(output.source())==eventSources.contains(skinBest.source())&&output.source().compareTo(skinBest.source())<0)skinBest=output;}continue;}
            if(d.viewerCanSee(snapshot))continue;
            if(d.hideTarget()!=null){
                var selector=d.hideTarget();
                if(!com.reality.core.creator.player.PlayerIdentity.matches(selector.playerId(),target.getUUID(),target.getGameProfile().getName()))continue;
                if(selector.variable()!=null&&snapshot.values().getOrDefault(selector.binding(),OptionalDouble.empty()).isEmpty())continue;
            }
            double value=0;if(d.kind().equals("value")){var ref=StudioDataInput.variable(new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.TARGET),d.variable());var shown=snapshot.values().getOrDefault(ref,OptionalDouble.empty());if(shown.isEmpty())continue;value=shown.getAsDouble();}
            result.add(new ClientboundPlayerViewPayload.Entry(d.kind().equals("value")?"value:"+d.variable():d.kind(),d.kind(),d.label(),value,d.enabled(),d.color(),output.priority(),d.range(),d.distance(),d.requireSight()));
            if(result.size()>64)throw new IllegalArgumentException("同一目标的显示输出超过64项安全容量，请拆分条件");
        }
        var choices=tracking.skins.get(target.getUUID());
        if(skinBest!=null&&!skinConflict){
            if(choices==null){choices=new PlayerSkinChoices();tracking.skins.put(target.getUUID(),choices);}
            var policy=skinBest.display().enabled()?skinBest.display().skin():null;
            if(policy!=null&&!policy.playerId().isEmpty()){
                choices.update(null,target.getUUID(),List::of,java.util.concurrent.ThreadLocalRandom.current());
                result.add(new ClientboundPlayerViewPayload.Entry("skin","skin","",0,true,0xffffff,skinBest.priority(),"loaded",0,false,null,null,null,null,policy.playerId()));
            }else if(policy!=null&&policy.ysm()!=null){
                choices.update(null,target.getUUID(),List::of,java.util.concurrent.ThreadLocalRandom.current());
                result.add(new ClientboundPlayerViewPayload.Entry("skin","skin","",0,true,0xffffff,skinBest.priority(),"loaded",0,false,null,null,null,policy.ysm()));
            }else if(policy!=null&&policy.asset()!=null){
                choices.update(null,target.getUUID(),List::of,java.util.concurrent.ThreadLocalRandom.current());
                result.add(new ClientboundPlayerViewPayload.Entry("skin","skin","",0,true,0xffffff,skinBest.priority(),"loaded",0,false,null,policy.asset(),policy.model()));
            }else{
                var source=choices.update(skinBest.source(),policy,target.getUUID(),()->observer.server.getPlayerList().getPlayers().stream().map(ServerPlayer::getUUID).toList(),java.util.concurrent.ThreadLocalRandom.current());
                result.add(new ClientboundPlayerViewPayload.Entry("skin","skin","",0,source!=null,0xffffff,skinBest.priority(),"loaded",0,false,source));
            }
        }else if(choices!=null)choices.update(null,target.getUUID(),List::of,java.util.concurrent.ThreadLocalRandom.current());
        if(result.size()>64)throw new IllegalArgumentException("同一目标的显示输出超过64项安全容量，请拆分条件");
        return List.copyOf(result);
    }
    private static CanvasRegion.Position position(ServerPlayer p){return new CanvasRegion.Position(p.getX(),p.getY(),p.getZ(),p.level().dimension().location().toString());}
    private PlayerViewTracker(){}
}
