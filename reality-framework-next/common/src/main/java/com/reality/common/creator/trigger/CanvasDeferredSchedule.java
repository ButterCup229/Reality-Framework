package com.reality.common.creator.trigger;

import java.util.*;

/** In-memory wake-up index. The store remains authoritative; this never executes or persists
 * effects. A sleeping/offline task does not cause a full queue scan on every server tick. */
public final class CanvasDeferredSchedule {
    private enum Source { ITEM, POTION, BLOCK, ENTITY }
    private record Key(Source source,UUID item,UUID program,UUID target,CanvasDeferredStore.Participant participant) {}
    private record ParticipantKey(Source source,UUID item,UUID program,CanvasDeferredStore.Participant participant) {}
    private record Entry(CanvasDeferredStore.Task task, boolean watchRange, long wake) {}
    private final Map<UUID, Entry> entries = new HashMap<>();
    private final Map<Key, Integer> blocked = new HashMap<>();
    private final Set<ParticipantKey> participantBlocked=new HashSet<>();
    private final TreeMap<Long, LinkedHashSet<UUID>> wakeups = new TreeMap<>();
    private final Map<CanvasDeferredStore.Group,LinkedHashSet<UUID>> groups=new HashMap<>();

    public void clear() { entries.clear(); blocked.clear(); participantBlocked.clear(); wakeups.clear();groups.clear(); }

    public void sync(List<CanvasDeferredStore.Task> tasks, Set<UUID> rangeTasks, long now) {
        var retained = new HashSet<UUID>();
        blocked.clear();participantBlocked.clear();
        var halted=new HashSet<CanvasDeferredStore.Group>();for(var task:tasks)if(task.status().equals("EXECUTING"))halted.add(task.group());
        for (var task : tasks) {
            // Sequence guards are sampled separately every tick, not throttled like output
            // execution. A short exit must not disappear behind the output work budget.
            if(task.sequenceWait())continue;
            if (!task.sequenceWait()&&!task.status().equals("FAILED")) {
                var source=task.potionSource()!=null?Source.POTION:task.physicalItem()?Source.ITEM:task.blockSource()!=null?Source.BLOCK:Source.ENTITY;
                blocked.merge(new Key(source,task.item(),task.program(),task.target(),task.waitingParticipant()),1,Integer::sum);
                participantBlocked.add(new ParticipantKey(source,task.item(),task.program(),task.waitingParticipant()));
            }
            if (!task.status().equals("PENDING")||halted.contains(task.group())) continue;
            retained.add(task.id());
            var previous = entries.get(task.id());
            boolean range = rangeTasks.contains(task.id());
            // Preserve retry deadlines and fairness when another task is saved/completed.
            if (previous != null && previous.task().equals(task) && previous.watchRange() == range) continue;
            remove(task.id());
            put(new Entry(task, range, range ? now : task.due()));
        }
        for (UUID id : List.copyOf(entries.keySet())) if (!retained.contains(id)) remove(id);
    }

    /** Physical items remain exclusive across transfers to another holder. */
    public boolean blocked(UUID item,UUID program) { return blocked.containsKey(new Key(Source.ITEM,item,program,null,null)); }
    public boolean blockedPotion(UUID item,UUID program,UUID target){return blocked.containsKey(new Key(Source.POTION,item,program,target,null));}
    public boolean blockedBlock(UUID block,UUID program,UUID target,UUID participant) { return blocked(Source.BLOCK,block,program,target,participant); }
    public boolean blockedEntity(UUID entity,UUID program,UUID target,UUID participant) { return blocked(Source.ENTITY,entity,program,target,participant); }
    /** A paid budget round consumes once for all recipients. Changing the selected audience
     * must not start a second round while any recipient from this participant is waiting. */
    public boolean blockedBlockParticipant(UUID block,UUID program,UUID participant){return blockedParticipant(Source.BLOCK,block,program,participant);}
    public boolean blockedEntityParticipant(UUID entity,UUID program,UUID participant){return blockedParticipant(Source.ENTITY,entity,program,participant);}
    private boolean blockedParticipant(Source source,UUID object,UUID program,UUID participant){
        return participantBlocked.contains(new ParticipantKey(source,object,program,new CanvasDeferredStore.Participant(participant)))
                ||participantBlocked.contains(new ParticipantKey(source,object,program,null));
    }
    private boolean blocked(Source source,UUID object,UUID program,UUID target,UUID participant){
        // A legacy entity wait with no actor cannot reveal who was actually hit. Keep its
        // exact source/object/program/recipient closed until it ends; never guess or replay it.
        return blocked.containsKey(new Key(source,object,program,target,new CanvasDeferredStore.Participant(participant)))
                ||blocked.containsKey(new Key(source,object,program,target,null));
    }
    public long nextWake() { return wakeups.isEmpty() ? Long.MAX_VALUE : wakeups.firstKey(); }

    /** Stable FIFO. A causal group cannot be split merely because the per-tick budget ends. */
    public List<CanvasDeferredStore.Task> poll(long now, int limit) {
        return pollGroups(now,limit).stream().flatMap(Collection::stream).toList();
    }
    public List<List<CanvasDeferredStore.Task>> pollGroups(long now,int limit){
        if (limit < 1) throw new IllegalArgumentException("positive budget required");
        var result = new ArrayList<List<CanvasDeferredStore.Task>>();int used=0;
        while (used < limit && !wakeups.isEmpty() && wakeups.firstKey() <= now) {
            UUID id = wakeups.firstEntry().getValue().iterator().next();
            var group=List.copyOf(groups.get(entries.get(id).task().group()));var batch=new ArrayList<CanvasDeferredStore.Task>();
            for(var member:group){var entry=remove(member);batch.add(entry.task());put(new Entry(entry.task(),entry.watchRange(),Math.max(now+1,entry.wake())));}
            result.add(List.copyOf(batch));used+=batch.size();
        }
        return List.copyOf(result);
    }

    public void retry(UUID id, long when) {
        var entry = remove(id);
        if (entry != null) put(new Entry(entry.task(), entry.watchRange(), when));
    }

    private void put(Entry entry) {
        entries.put(entry.task().id(), entry);
        groups.computeIfAbsent(entry.task().group(),ignored->new LinkedHashSet<>()).add(entry.task().id());
        wakeups.computeIfAbsent(entry.wake(), ignored -> new LinkedHashSet<>()).add(entry.task().id());
    }
    private Entry remove(UUID id) {
        var old = entries.remove(id);
        if (old != null) {
            var group=groups.get(old.task().group());group.remove(id);if(group.isEmpty())groups.remove(old.task().group());
            var bucket = wakeups.get(old.wake());
            bucket.remove(id);
            if (bucket.isEmpty()) wakeups.remove(old.wake());
        }
        return old;
    }
}
