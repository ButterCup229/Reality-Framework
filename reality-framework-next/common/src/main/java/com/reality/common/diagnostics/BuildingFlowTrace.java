package com.reality.common.diagnostics;

import jdk.jfr.*;
import java.util.concurrent.atomic.AtomicLong;

/** Opt-in causal timing for the marked, single-observer benchmark. No wire changes,
 * world access, files or private player identifiers. Disabled in ordinary launches. */
public final class BuildingFlowTrace {
    public static final boolean ENABLED = Boolean.getBoolean("reality.outerGodBenchmark")
            && Boolean.getBoolean("reality.buildingFlowTrace");
    private static volatile boolean active;
    private static final AtomicLong ids = new AtomicLong();
    private BuildingFlowTrace() {}
    public static boolean active() { return ENABLED && active; }
    public static long id() { return active() ? ids.incrementAndGet() : 0; }
    public static void start() { if (ENABLED) { active = true; point("BEGIN",0,0,"",0); } }
    public static void stop() { if (active()) { point("END",0,0,"",0); active = false; } }
    public static void point(String kind,long id,long section,String hash,long related) {
        if (!active()) return;
        var e = new Point();
        e.kind=kind;e.id=id;e.section=section;e.hash=hash;e.related=related;e.commit();
    }
    public static Tick tick(String side,long pending,int ready,int queued) {
        if (!active()) return null;
        var e=new Tick();e.side=side;e.pendingBefore=pending;e.readyBefore=ready;e.workerQueued=queued;e.begin();return e;
    }

    @Name("reality.BuildingFlowPoint") @Label("Building flow boundary")
    @Category("Reality") @StackTrace(false)
    public static final class Point extends Event {
        public String kind;
        public long id, section, related;
        public String hash;
    }
    @Name("reality.BuildingFlowTick") @Label("Building scheduling pass")
    @Category("Reality") @StackTrace(false)
    public static final class Tick extends Event {
        public String side;
        public int serverTick=-1;
        public long clientTick=-1;
        public int airClears;
        public boolean repeatInTick;
        public long pendingBefore,pendingAfter;
        public int readyBefore,readyAfter,workerQueued,inspected,completed;
        public long slots,window,bytes,limit,compute;
        public boolean timeLimit,scanLimit;
        public void finish(){end();commit();}
    }
}
