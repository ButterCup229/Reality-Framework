import jdk.jfr.consumer.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

/** Read-only CPU sample summary; counts are samples, not frame durations. */
class SummarizeJfr {
    static void top(String title, Map<String, Long> rows, int limit) {
        System.out.println("\n" + title);
        rows.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(limit).forEach(e -> System.out.println(e.getValue() + " " + e.getKey()));
    }
    public static void main(String[] args) throws Exception {
        var threads = new HashMap<String, Long>();
        var leaves = new HashMap<String, Long>();
        var stacks = new HashMap<String, Long>();
        var reality = new HashMap<String, Long>();
        var longEvents = new ArrayList<String>();
        long samples = 0;
        try (var file = new RecordingFile(Path.of(args[0]))) {
            while (file.hasMoreEvents()) {
                var event = file.readEvent();
                var type = event.getEventType().getName();
                if (type.equals("jdk.ExecutionSample") || type.equals("jdk.NativeMethodSample")) {
                    samples++;
                    var thread = event.getThread("sampledThread");
                    String name = thread == null ? "unknown" : thread.getJavaName();
                    threads.merge(name, 1L, Long::sum);
                    var trace = event.getStackTrace();
                    if (trace == null) continue;
                    var frames = new ArrayList<String>();
                    for (var frame : trace.getFrames()) {
                        var method = frame.getMethod();
                        frames.add(method.getType().getName() + "." + method.getName());
                    }
                    if (!frames.isEmpty()) leaves.merge(name + " " + frames.getFirst(), 1L, Long::sum);
                    if (name.equals("Render thread") || name.equals("Server thread"))
                        stacks.merge(name + " " + String.join(" <- ", frames.subList(0, Math.min(12, frames.size()))), 1L, Long::sum);
                    for (var frame : frames) if (frame.startsWith("com.reality.")) reality.merge(name + " " + frame, 1L, Long::sum);
                } else if ((type.equals("jdk.GCPhasePause") || type.equals("jdk.JavaMonitorEnter") || type.equals("jdk.FileWrite"))
                        && event.getDuration().compareTo(Duration.ofMillis(20)) >= 0) {
                    var trace = event.getStackTrace();
                    longEvents.add(event.getStartTime() + " " + type + " " + event.getDuration().toMillis() + "ms "
                            + (event.getThread() == null ? "" : event.getThread().getJavaName()) + " "
                            + (trace == null ? "" : trace.getFrames().stream().limit(5).map(f -> f.getMethod().getType().getName() + "." + f.getMethod().getName()).toList()));
                }
            }
        }
        System.out.println("Samples=" + samples);
        top("THREADS", threads, 20); top("LEAVES", leaves, 30);
        top("RENDER/SERVER STACKS", stacks, 25); top("REALITY FRAMES", reality, 40);
        System.out.println("\nLONG EVENTS"); longEvents.stream().limit(40).forEach(System.out::println);
    }
}
