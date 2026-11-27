import jdk.jfr.consumer.*;
import java.nio.file.Path;
import java.util.*;

/** Streaming read-only GC/allocation evidence; sampled weights are estimates, not retained sizes. */
class SummarizeMovementJfr {
    public static void main(String[] args)throws Exception {
        long from=args.length>1?Long.parseLong(args[1]):Long.MIN_VALUE;
        long to=args.length>2?Long.parseLong(args[2]):Long.MAX_VALUE;
        if(from>=to)throw new IllegalArgumentException("Expected increasing epoch-millisecond interval");
        var allocations=new HashMap<String,Long>();var classes=new HashMap<String,Long>();var seenThreads=new HashSet<Long>();
        try(var file=new RecordingFile(Path.of(args[0]))){
            while(file.hasMoreEvents()){
                var event=file.readEvent();String name=event.getEventType().getName();
                long stamp=event.getStartTime().toEpochMilli();
                if(stamp<from||stamp>=to)continue;
                if(name.equals("jdk.GarbageCollection"))System.out.println("GC "+event.getStartTime()+" id="+event.getInt("gcId")+" "+event.getString("name")+" cause="+event.getString("cause")+" durationMs="+event.getDuration().toMillis()+" pauseMs="+event.getDuration("sumOfPauses").toMillis());
                if(name.equals("jdk.GCHeapSummary"))System.out.println("HEAP id="+event.getInt("gcId")+" "+event.getString("when")+" usedMiB="+event.getLong("heapUsed")/1048576);
                if(name.equals("jdk.SystemGC"))System.out.println("SYSTEM_GC "+event);
                if(name.equals("jdk.ObjectAllocationSample")){
                    // The first sample's weight can include allocations made before recording began.
                    if(event.getThread()!=null&&seenThreads.add(event.getThread().getJavaThreadId()))continue;
                    long weight=event.getLong("weight");var type=event.getClass("objectClass");String cls=type==null?"?":type.getName();classes.merge(cls,weight,Long::sum);
                    var stack=event.getStackTrace();var frames=stack==null?List.<String>of():stack.getFrames().stream().limit(32).map(f->f.getMethod().getType().getName()+"."+f.getMethod().getName()).toList();
                    String thread=event.getThread()==null?"?":event.getThread().getJavaName();allocations.merge(thread+" "+cls+" "+String.join(" <- ",frames),weight,Long::sum);
                }
            }
        }
        top("ALLOCATION CLASSES ESTIMATED MiB",classes,20);top("ALLOCATION STACKS ESTIMATED MiB",allocations,30);
    }
    private static void top(String title,Map<String,Long> values,int limit){System.out.println(title);values.entrySet().stream().sorted(Map.Entry.<String,Long>comparingByValue().reversed()).limit(limit).forEach(e->System.out.printf(Locale.ROOT,"%.2f %s%n",e.getValue()/1048576d,e.getKey()));}
}
