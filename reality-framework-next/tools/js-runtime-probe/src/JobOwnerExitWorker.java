import java.io.*;
import java.nio.file.*;
import java.util.concurrent.*;

/** Trusted test owner: intentionally exits without explicitly closing its Job handle. */
public final class JobOwnerExitWorker {
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]);String cp=root.resolve("classes")+File.pathSeparator+root.resolve("deps")+File.separator+"*"+File.pathSeparator+root.resolve("host-deps")+File.separator+"*";
        var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-Xmx96m","-cp",cp,"NativeMemoryWorker","101").directory(root.resolve("scratch").toFile());var env=builder.environment();String systemRoot=env.get("SystemRoot");env.clear();if(systemRoot!=null)env.put("SystemRoot",systemRoot);
        Process child=builder.start();WindowsJob job=null;
        try {
            job=WindowsJob.attach(child,WindowsJob.DEFAULT_BYTES,WindowsJob.DEFAULT_BYTES);
            // The top-level test has its own bounded watchdog for this trusted owner.
            byte[] ready=PersistentProbeWorker.readFrame(child.getInputStream(),4096);if(ready==null||!child.isAlive())throw new IOException("Child not ready");
            System.out.println(child.pid());System.out.flush();
            java.lang.ref.Reference.reachabilityFence(job);Runtime.getRuntime().halt(0);
        }finally{if(job!=null)job.close();if(child.isAlive())child.destroyForcibly();child.waitFor(3,TimeUnit.SECONDS);}
    }
}
