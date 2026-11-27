package com.reality.common.creator.media;

import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.media.CanvasVoiceAction;
import com.reality.core.creator.media.AudioEffectChain;
import java.util.*;

/** Server-thread leases. Audio threads only receive immutable snapshots, never game objects. */
public final class VoiceControlState {
    public record Group(String mode, String name, String type, boolean locked) {}
    public record Policy(boolean send, boolean receive, Double distance, Double whisperDistance,
                         double inputGain, double outputGain, Group group, List<String> sendTo, List<String> receiveFrom,
                         double inputPitch, double outputPitch, AudioEffectChain inputEffects, AudioEffectChain outputEffects) {
        public Policy(boolean send,boolean receive,Double distance,Double whisperDistance,double inputGain,double outputGain,Group group,List<String> sendTo,List<String> receiveFrom,double inputPitch,double outputPitch){this(send,receive,distance,whisperDistance,inputGain,outputGain,group,sendTo,receiveFrom,inputPitch,outputPitch,AudioEffectChain.EMPTY,AudioEffectChain.EMPTY);}
        public Policy(boolean send,boolean receive,Double distance,Double whisperDistance,double inputGain,double outputGain,Group group){this(send,receive,distance,whisperDistance,inputGain,outputGain,group,List.of(),List.of());}
        public Policy(boolean send,boolean receive,Double distance,Double whisperDistance,double inputGain,double outputGain,Group group,List<String> sendTo,List<String> receiveFrom){this(send,receive,distance,whisperDistance,inputGain,outputGain,group,sendTo,receiveFrom,0,0);}
        public Policy{
            Objects.requireNonNull(inputEffects);Objects.requireNonNull(outputEffects);
            sendTo=List.copyOf(sendTo);receiveFrom=List.copyOf(receiveFrom);
            if(!Double.isFinite(inputPitch)||inputPitch < -12||inputPitch > 12
                    ||!Double.isFinite(outputPitch)||outputPitch < -12||outputPitch > 12)
                throw new IllegalArgumentException("Invalid voice pitch");
        }
        public boolean permitsSendTo(UUID id,String name){return permits(sendTo,id,name);}
        public boolean permitsReceiveFrom(UUID id,String name){return permits(receiveFrom,id,name);}
        private static boolean permits(List<String> list,UUID id,String name){return list.isEmpty()||id!=null&&list.stream().anyMatch(s->com.reality.core.creator.player.PlayerIdentity.matches(s,id,name));}
        public static final Policy DEFAULT = new Policy(true, true, null, null, 1, 1, null);
    }
    private record Key(UUID player, String source, String channel) {}
    private record Lease(CanvasVoiceAction action, int priority, long order, long expires) {}
    private final Map<Key, Lease> leases = new HashMap<>();
    private long sequence;

    public void apply(UUID player, String source, CanvasMediaAction media, int priority, long now) {
        if (media.voice() == null) throw new IllegalArgumentException("不是语音控制");
        var key = new Key(Objects.requireNonNull(player), Objects.requireNonNull(source), media.channel());
        if (media.mode().equals("stop")) { leases.remove(key); return; }
        var old = leases.get(key);
        if (old == null && (leases.size() >= 4096 || leases.keySet().stream().filter(k -> k.player.equals(player)).count() >= 64))
            throw new IllegalArgumentException("语音控制容量已满（每名玩家最多 64 层）");
        long order = old != null && old.action.equals(media.voice()) && old.priority == priority ? old.order : ++sequence;
        leases.put(key, new Lease(media.voice(), priority, order, Math.addExact(now, (long)Math.ceil(media.duration() * 20))));
    }
    public boolean empty() { return leases.isEmpty(); }
    public void stopSource(String source) { leases.keySet().removeIf(k -> k.source.equals(source)); }
    public void remove(UUID player) { leases.keySet().removeIf(k -> k.player.equals(player)); }
    public void clear() { leases.clear(); sequence = 0; }
    public Map<UUID, Policy> snapshot(long now) {
        leases.values().removeIf(l -> l.expires <= now);
        var grouped = new HashMap<UUID, List<Lease>>();
        leases.forEach((k, v) -> grouped.computeIfAbsent(k.player, x -> new ArrayList<>()).add(v));
        var out = new HashMap<UUID, Policy>();
        grouped.forEach((player, entries) -> {
            entries.sort(Comparator.comparingInt(Lease::priority).thenComparingLong(Lease::order));
            boolean send = true, receive = true; Double distance = null, whisper = null;
            double input = 1, output = 1, inputPitch = 0, outputPitch = 0; Group group = null;List<String> sendTo=List.of(),receiveFrom=List.of();
            AudioEffectChain inputEffects = AudioEffectChain.EMPTY, outputEffects = AudioEffectChain.EMPTY;
            for (var lease : entries) {
                var a = lease.action;
                if (!a.send().equals("keep")) send = a.send().equals("allow");
                if (!a.receive().equals("keep")) receive = a.receive().equals("allow");
                if (a.distance() != null) distance = a.distance();
                if (a.whisperDistance() != null) whisper = a.whisperDistance();
                if (a.inputGain() != null) input = a.inputGain();
                if (a.outputGain() != null) output = a.outputGain();
                if (a.inputPitch() != null) inputPitch = a.inputPitch();
                if (a.inputEffects() != null) inputEffects = a.inputEffects();
                if (a.outputEffects() != null) outputEffects = a.outputEffects();
                if (a.outputPitch() != null) outputPitch = a.outputPitch();
                if (!a.groupMode().equals("keep")) group = new Group(a.groupMode(), a.groupName(), a.groupType(), a.lockGroup());
                if(!a.sendTo().isEmpty())sendTo=a.sendTo();if(!a.receiveFrom().isEmpty())receiveFrom=a.receiveFrom();
            }
            out.put(player, new Policy(send, receive, distance, whisper, input, output, group,sendTo,receiveFrom,inputPitch,outputPitch,inputEffects,outputEffects));
        });
        return Map.copyOf(out);
    }
    /** Bounded PCM gain; no recording, encoding, or persistence of microphone data. */
    public static short[] gain(short[] samples, double gain) {
        if (!Double.isFinite(gain) || gain < 0 || gain > 4) throw new IllegalArgumentException("Invalid voice gain");
        if (gain == 1) return samples;
        var copy = new short[samples.length];
        for (int i = 0; i < samples.length; i++) copy[i] = (short)Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(samples[i] * gain)));
        return copy;
    }
}
