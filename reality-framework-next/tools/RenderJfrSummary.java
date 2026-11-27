import jdk.jfr.consumer.*;
import java.nio.file.*;
import java.util.*;

/** Read-only postprocessor. Stack counts are samples, not measured method durations. */
class RenderJfrSummary {
    record Phase(long epoch,String name,int trial,int budget) {}
    record Key(String phase,int trial,int budget,String group,String type,String stack,String thread) {}
    static class Total {long count;double milliseconds;}
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]);
        var phases=new ArrayList<Phase>();
        var phaseLines=Files.readAllLines(root.resolve("phases.csv"));
        for(String line:phaseLines.subList(1,phaseLines.size())) {
            String[] fields=line.split(",");
            phases.add(new Phase(Long.parseLong(fields[0]),fields[1],Integer.parseInt(fields[2]),Integer.parseInt(fields[3])));
        }
        var totals=new HashMap<Key,Total>();
        var allTypes=new TreeMap<String,Long>();
        long events=0;
        Path recording=root.resolve(args.length>1?args[1]:"render-profile.jfr");
        // Some launchers record the render thread as "main" in JFR. Identify it by
        // the Minecraft loop, then preserve that identity for short/blocked stacks too.
        var renderThreads=new HashSet<Long>();
        try(var input=new RecordingFile(recording)) {
            while(input.hasMoreEvents()) {
                var event=input.readEvent();
                // ThreadStart records a new child thread with its creator's stack.
                // Only execution samples identify the thread actually running Minecraft.
                if(!Set.of("jdk.ExecutionSample","jdk.NativeMethodSample").contains(event.getEventType().getName()))continue;
                var thread=event.hasField("sampledThread")?event.getThread("sampledThread"):event.getThread();
                if(thread==null||event.getStackTrace()==null)continue;
                if(event.getStackTrace().getFrames().stream().anyMatch(frame -> {
                    var method=frame.getMethod();
                    return method.getType().getName().equals("net.minecraft.client.Minecraft")&&method.getName().equals("run");
                }))renderThreads.add(thread.getJavaThreadId());
            }
        }
        try(var input=new RecordingFile(recording)) {
            while(input.hasMoreEvents()) {
                var event=input.readEvent();events++;
                String type=event.getEventType().getName();
                allTypes.merge(type,1L,Long::sum);
                if(!Set.of("jdk.ExecutionSample","jdk.NativeMethodSample","jdk.ThreadPark","jdk.JavaMonitorEnter","jdk.JavaMonitorWait",
                        "jdk.GCPhasePause","jdk.ThreadSleep","jdk.FileRead","jdk.FileWrite").contains(type))continue;
                long stamp=event.getStartTime().toEpochMilli();
                int low=0,high=phases.size();
                while(low<high){int middle=(low+high)>>>1;if(phases.get(middle).epoch<=stamp)low=middle+1;else high=middle;}
                if(low==0)continue;
                var phase=phases.get(low-1);
                // Keep phase identity, including warmups. Consumers choose the relevant measured
                // trials; Sodium, mixed visibility and the older native probe have different warmups.
                if(phase.trial<0||Set.of("LOAD","SETTLE").contains(phase.name))continue;
                RecordedThread thread=event.hasField("sampledThread")?event.getThread("sampledThread"):event.getThread();
                String name=thread==null?"(none)":thread.getJavaName();
                String group=thread!=null&&renderThreads.contains(thread.getJavaThreadId())?"render":name==null?"other":name.equals("Render thread")?"render":name.equals("Server thread")?"server":
                        name.startsWith("Worker-")||name.startsWith("rend_chk_")||name.startsWith("Chunk Render Task Executor #")||name.equals("Section Renderer")
                                ||name.startsWith("Reality-building-compose-")||name.startsWith("Reality-building-cache-")?"worker":"other";
                var frames=event.getStackTrace()==null?List.<RecordedFrame>of():event.getStackTrace().getFrames();
                var stack=new ArrayList<String>();
                for(var frame:frames) {
                    var method=frame.getMethod();
                    stack.add(method.getType().getName()+"."+method.getName());
                    if(stack.size()==12)break;
                }
                var key=new Key(phase.name,phase.trial,phase.budget,group,type,String.join(" <- ",stack),name==null?"unknown":name);
                var total=totals.computeIfAbsent(key,k->new Total());
                total.count++;
                // A wait overlapping a phase boundary is clipped, not assigned wholesale to its start phase.
                long end=Math.min(event.getEndTime().toEpochMilli(),low<phases.size()?phases.get(low).epoch:Long.MAX_VALUE);
                total.milliseconds+=Math.max(0,end-stamp);
            }
        }
        var rows=new ArrayList<>(totals.entrySet());
        rows.sort(Comparator.<Map.Entry<Key,Total>>comparingLong(e->e.getValue().count).reversed());
        var csv=new StringBuilder("phase,trial,budget,group,event,count,event_duration_ms,stack,thread\n");
        for(var entry:rows) {
            var k=entry.getKey();var v=entry.getValue();
            csv.append(k.phase).append(',').append(k.trial).append(',').append(k.budget).append(',').append(k.group).append(',').append(k.type)
                    .append(',').append(v.count).append(',').append(String.format(Locale.ROOT,"%.3f",v.milliseconds))
                    .append(",\"").append(k.stack.replace("\"","\"\"")).append("\",\"").append(k.thread.replace("\"","\"\"")).append("\"\n");
        }
        Files.writeString(root.resolve("jfr-stacks.csv"),csv);
        var info=new StringBuilder("Total events: "+events+"\nStack counts are samples, not exclusive CPU time or method latency.\n");
        allTypes.forEach((type,count)->info.append(type).append(": ").append(count).append('\n'));
        Files.writeString(root.resolve("jfr-events.txt"),info);
        System.out.println("JFR summarized: "+events+" events, "+rows.size()+" phase-tagged stacks");
    }
}
