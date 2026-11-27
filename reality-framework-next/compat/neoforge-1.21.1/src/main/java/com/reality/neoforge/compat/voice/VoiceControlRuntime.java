package com.reality.neoforge.compat.voice;

import com.reality.common.creator.media.VoiceControlState;
import com.reality.common.creator.media.VoiceControlState.Policy;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.VoicePolicyPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** No linkage to optional API here: absent Voice Chat must not break startup or ordinary media. */
public final class VoiceControlRuntime {
    public interface Adapter { void groups(Map<UUID,Policy> policies,Set<UUID> online); }
    private static volatile Adapter adapter;
    private static volatile Map<UUID,Policy> snapshot = Map.of();
    private static volatile Map<UUID,String> names=Map.of();
    public static String name(UUID id){return names.get(id);}
    private static final VoiceControlState controls = new VoiceControlState();
    private static final Map<UUID,ClientVoiceState.State> sent = new HashMap<>();
    private static long tick;
    private static MinecraftServer activeServer;
    public static void install(Adapter value) { adapter=value; }
    public static boolean available() { return adapter!=null; }
    public static Policy policy(UUID player) { return snapshot.getOrDefault(player,Policy.DEFAULT); }
    public static void apply(ServerPlayer player,String source,CanvasEventProgram.Effect effect) {
        if (!available()) return;
        try { controls.apply(player.getUUID(),source,effect.mediaAction(),effect.priority(),tick); }
        catch (IllegalArgumentException e) { RealityMod.LOGGER.warn("Voice rule rejected: {}",e.getMessage());player.displayClientMessage(net.minecraft.network.chat.Component.literal(e.getMessage()),false); }
    }
    public static void stopSource(String source) { controls.stopSource(source); }
    public static void logout(UUID player) { controls.remove(player);sent.remove(player); }
    public static void tick(MinecraftServer server) {
        tick++;activeServer=server;
        if(controls.empty()&&snapshot.isEmpty()&&sent.isEmpty())return;
        var identities=new HashMap<UUID,String>();for(var p:server.getPlayerList().getPlayers())identities.put(p.getUUID(),p.getGameProfile().getName());names=Map.copyOf(identities);
        if (!available()) controls.clear();
        var next=controls.snapshot(tick);boolean changed=!next.equals(snapshot);snapshot=next;
        var online=new HashSet<UUID>();
        for (var p:server.getPlayerList().getPlayers()) {
            var id=p.getUUID();online.add(id);var policy=policy(id);
            var value=new ClientVoiceState.State(policy.send(),policy.receive(),policy.inputGain(),policy.outputGain(),policy.inputPitch(),policy.outputPitch(),policy.inputEffects(),policy.outputEffects());
            // No unsolicited packets to unaffected players on servers without this optional mod.
            if (!value.equals(sent.getOrDefault(id,ClientVoiceState.DEFAULT))) send(p,value);
        }
        var current=adapter;
        if (current!=null&&(changed||tick%20==0)) try { current.groups(next,Set.copyOf(online)); }
        catch (RuntimeException error) { RealityMod.LOGGER.warn("Voice group update failed: {}",error.toString()); }
    }
    public static void stop() {
        if(activeServer!=null)for(var id:List.copyOf(sent.keySet())){var player=activeServer.getPlayerList().getPlayer(id);if(player!=null)send(player,ClientVoiceState.DEFAULT);}
        var current=adapter;if(current!=null)try{current.groups(Map.of(),Set.of());}catch(RuntimeException e){RealityMod.LOGGER.warn("Voice group restore failed: {}",e.toString());}
        controls.clear();snapshot=Map.of();names=Map.of();sent.clear();tick=0;activeServer=null;
    }
    private static void send(ServerPlayer player,ClientVoiceState.State value) {
        try { PacketDistributor.sendToPlayer(player,new VoicePolicyPayload(value));if(value.equals(ClientVoiceState.DEFAULT))sent.remove(player.getUUID());else sent.put(player.getUUID(),value); }
        catch (RuntimeException e) { RealityMod.LOGGER.warn("Voice state synchronization failed: {}",e.toString()); }
    }
    private VoiceControlRuntime() {}
}
