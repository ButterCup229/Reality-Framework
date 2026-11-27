import jdk.jfr.consumer.*;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Read a completed recording; emit raw causal boundaries, never infer CPU time from waits. */
class BuildingFlowSummary {
    static double stamp(RecordedEvent e){var t=e.getStartTime();return t.getEpochSecond()*1000.0+t.getNano()/1e6;}
    static String text(String s){return '"'+(s==null?"":s.replace("\"","\"\""))+'"';}
    public static void main(String[] args)throws Exception {
        Path run=Path.of(args[0]);long points=0,ticks=0,loss=0;
        try(var in=new RecordingFile(run.resolve("profile.jfr"));
            var p=Files.newBufferedWriter(run.resolve("flow-points.csv"));
            var t=Files.newBufferedWriter(run.resolve("flow-ticks.csv"))){
            p.write("epoch_ms,kind,id,section,hash,related,thread,thread_id\n");
            t.write("epoch_ms,duration_ms,side,pendingBefore,pendingAfter,readyBefore,readyAfter,workerQueued,inspected,completed,slots,window,bytes,limit,compute,timeLimit,scanLimit,serverTick,repeatInTick,clientTick,airClears\n");
            while(in.hasMoreEvents()){
                var e=in.readEvent();String type=e.getEventType().getName();
                if(type.equals("jdk.DataLoss")){loss++;continue;}
                if(type.equals("reality.BuildingFlowPoint")){
                    var thread = e.getThread();
                    p.write(String.format(Locale.ROOT,"%.6f,%s,%d,%d,%s,%d,%s,%d%n",stamp(e),e.getString("kind"),e.getLong("id"),e.getLong("section"),e.getString("hash"),e.getLong("related"),text(thread.getJavaName()),thread.getJavaThreadId()));points++;
                } else if(type.equals("reality.BuildingFlowTick")){
                    t.write(String.format(Locale.ROOT,"%.6f,%.6f,%s",stamp(e),e.getDuration().toNanos()/1e6,e.getString("side")));
                    for(String field:List.of("pendingBefore","pendingAfter","readyBefore","readyAfter","workerQueued","inspected","completed","slots","window","bytes","limit","compute","timeLimit","scanLimit"))t.write(","+e.getValue(field));
                    t.write(e.hasField("serverTick") ? ","+e.getInt("serverTick")+","+e.getBoolean("repeatInTick") : ",,");
                    t.write(e.hasField("clientTick") ? ","+e.getLong("clientTick")+","+e.getInt("airClears")+"\n" : ",,\n");ticks++;
                }
            }
        }
        Files.writeString(run.resolve("flow-extraction.txt"),"points="+points+" ticks="+ticks+" dataLossEvents="+loss+"\n");
        if(points<1000||ticks<10||loss!=0)throw new IllegalStateException("Incomplete trace: points="+points+" ticks="+ticks+" dataLoss="+loss);
        System.out.println("FLOW_EXTRACT_PASS points="+points+" ticks="+ticks);
    }
}
