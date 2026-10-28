package com.reality.common.creator.trigger;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** World-private source clocks. Reads/idle polls do not save, each mutation replaces only
 * one source generation, and original aggregate files remain as exact upgrade backups. */
public final class CanvasTimeBudgetStore {
    // Snapshot/catalog version, not the private format-3 directory marker.
    public static final int FORMAT=3,MAX_BYTES=4_000_000,MAX_ENTRIES=4096;
    public enum Kind { RULE("creator-rule-budgets"), ITEM("creator-item-budgets");
        private final String fileStem;Kind(String fileStem){this.fileStem=fileStem;}
        String fileStem(){return fileStem;}
    }
    public record Key(UUID source,String generation) {
        public Key { Objects.requireNonNull(source);Objects.requireNonNull(generation); }
    }
    public record Catalog(int format,List<CanvasTimeBudgetRuntime.Snapshot> entries) {
        public Catalog {
            entries=List.copyOf(entries);
            if(format<1||format>FORMAT||entries.size()>MAX_ENTRIES)throw new IllegalArgumentException("计时储量版本或容量无效");
            var keys=new HashSet<Key>();
            for(var entry:entries)if(!keys.add(new Key(entry.source(),entry.generation()))||entry.format()>format)
                throw new IllegalArgumentException("重复的计时来源或记录版本不符");
        }
    }
    @FunctionalInterface interface Replacement { void move(Path from,Path to)throws IOException; }
    private final CanvasTimeBudgetRecordStore records;
    public CanvasTimeBudgetStore(Path data)throws IOException {this(data,Kind.RULE);}
    public CanvasTimeBudgetStore(Path data,Kind kind)throws IOException {
        this(data,kind,(from,to)->Files.move(from,to,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING));
    }
    CanvasTimeBudgetStore(Path data,Replacement replacement)throws IOException {this(data,Kind.RULE,replacement);}
    CanvasTimeBudgetStore(Path data,Kind kind,Replacement replacement)throws IOException {
        records=new CanvasTimeBudgetRecordStore(kind,data,replacement);
    }
    public synchronized Catalog catalog(){return records.catalog();}
    public synchronized CanvasTimeBudgetRuntime.Snapshot find(UUID source,String generation){return records.find(source,generation);}
    public synchronized void save(CanvasTimeBudgetRuntime.Snapshot snapshot)throws IOException {records.save(snapshot);}
}
