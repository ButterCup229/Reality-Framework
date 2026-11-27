import jdk.jfr.consumer.*;
import java.nio.file.*;
import java.util.*;

/** Attribute execution samples only while a completed worker result awaits the
 * client's main thread. Counts are samples, not CPU durations or lock proofs. */
class BuildingFlowWaitStacks {
    static double time(RecordedEvent e){var t=e.getStartTime();return t.getEpochSecond()*1000d+t.getNano()/1e6;}
    static boolean contains(List<double[]> ranges,double t){
        int lo=0,hi=ranges.size();while(lo<hi){int m=(lo+hi)>>>1;if(ranges.get(m)[0]<=t)lo=m+1;else hi=m;}
        return lo>0&&t<ranges.get(lo-1)[1];
    }
    public static void main(String[] args)throws Exception{
        var root=Path.of(args[0]);var recording=root.resolve("profile.jfr");
        var done=new HashMap<String,Double>();var committed=new HashMap<String,Double>();var threads=new HashSet<Long>();
        try(var input=new RecordingFile(recording)){while(input.hasMoreEvents()){
            var e=input.readEvent();if(!e.getEventType().getName().equals("reality.BuildingFlowPoint"))continue;
            var kind=e.getString("kind");
            if(!(kind.startsWith("C_CONTENT_")||kind.startsWith("C_DIFF_")))continue;
            String key=kind.substring(0,kind.lastIndexOf('_'))+e.getLong("id");
            if(kind.endsWith("_DONE"))done.merge(key,time(e),Math::min);
            if(kind.endsWith("_COMMIT")){committed.merge(key,time(e),Math::min);threads.add(e.getThread().getJavaThreadId());}
        }}
        var waits=new ArrayList<double[]>();done.forEach((key,t)->{var c=committed.get(key);if(c!=null&&c>t)waits.add(new double[]{t,c});});
        waits.sort(Comparator.comparingDouble(a->a[0]));var union=new ArrayList<double[]>();
        for(var range:waits){if(union.isEmpty()||union.getLast()[1]<range[0])union.add(range.clone());else union.getLast()[1]=Math.max(union.getLast()[1],range[1]);}
        var stacks=new HashMap<String,Long>();long samples=0,lighting=0;
        try(var input=new RecordingFile(recording)){while(input.hasMoreEvents()){
            var e=input.readEvent();if(!Set.of("jdk.ExecutionSample","jdk.NativeMethodSample").contains(e.getEventType().getName()))continue;
            var thread=e.getThread("sampledThread");if(thread==null||!threads.contains(thread.getJavaThreadId())||!contains(union,time(e))||e.getStackTrace()==null)continue;
            var frames=e.getStackTrace().getFrames();samples++;
            if(frames.stream().anyMatch(f->f.getMethod().getType().getName().startsWith("net.minecraft.world.level.lighting.")))lighting++;
            var names=new ArrayList<String>();for(var f:frames){names.add(f.getMethod().getType().getName()+"."+f.getMethod().getName());if(names.size()==16)break;}
            stacks.merge(String.join(" <- ",names),1L,Long::sum);
        }}
        var rows=new ArrayList<>(stacks.entrySet());rows.sort(Map.Entry.<String,Long>comparingByValue().reversed());
        var out=new StringBuilder("samples,stack\n");for(var row:rows)out.append(row.getValue()).append(",\"").append(row.getKey().replace("\"","\"\"")).append("\"\n");
        Files.writeString(root.resolve("flow-main-wait-stacks.csv"),out);
        String summary="Worker-result-to-main wait union ms: "+union.stream().mapToDouble(a->a[1]-a[0]).sum()+"\nMain-thread execution samples during that union: "+samples+"\nSamples with native lighting on stack: "+lighting+"\nSampling attribution, not measured exclusive CPU duration.\n";
        Files.writeString(root.resolve("flow-main-wait-stacks.txt"),summary);System.out.println(summary);
    }
}
