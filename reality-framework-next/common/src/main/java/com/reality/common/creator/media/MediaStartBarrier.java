package com.reality.common.creator.media;

import java.util.*;

/** Only concurrently active tracks participate. Explicitly queued tracks retain their queue order. */
public final class MediaStartBarrier {
    /** Empty groups retain legacy batch synchronization; explicit groups follow queue unit identity. */
    public record Scope(String source,UUID batch,String channel,String group,String mode,String repeat) {}
    public static Scope scope(MediaPlaybackQueue.Entry entry){
        var action=entry.action();boolean legacy=action.group().isEmpty();
        return new Scope(entry.source(),entry.batch(),legacy?"":action.channel(),action.group(),legacy?"":action.mode(),legacy?"":action.repeat());
    }
    public static boolean affectedByFailure(MediaPlaybackQueue.Entry failed,boolean failedStarted,MediaPlaybackQueue.Entry candidate,boolean candidateStarted){
        return failed.equals(candidate)||!failedStarted&&!candidateStarted&&scope(failed).equals(scope(candidate));
    }
    public record Track<K>(K batch,boolean ready,boolean visual) {}
    public static <K> Set<K> ready(Collection<Track<K>> tracks,boolean rendering) {
        var ready=new HashSet<K>();var blocked=new HashSet<K>();
        for(var track:tracks){ready.add(track.batch());if(!track.ready()||track.visual()&&!rendering)blocked.add(track.batch());}
        ready.removeAll(blocked);return ready;
    }
    private MediaStartBarrier(){}
}
