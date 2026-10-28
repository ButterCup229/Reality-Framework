import com.sun.jna.*;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

/** Windows committed-memory containment, not filesystem/network confinement or an RSS cap. */
public final class WindowsJob implements AutoCloseable {
    static final int PROCESS_MEMORY=0x100,JOB_MEMORY=0x200,KILL_ON_CLOSE=0x2000,ACTIVE_PROCESS=0x8,DIE_ON_UNHANDLED_EXCEPTION=0x400;
    static final int EXPECTED_FLAGS=PROCESS_MEMORY|JOB_MEMORY|KILL_ON_CLOSE|ACTIVE_PROCESS|DIE_ON_UNHANDLED_EXCEPTION;
    static final long DEFAULT_BYTES=384L*1024*1024;
    private static final AtomicInteger OPEN_HANDLES=new AtomicInteger();
    interface Kernel32 extends StdCallLibrary {
        Pointer CreateJobObjectW(Pointer security,WString name);
        boolean SetInformationJobObject(Pointer job,int kind,Pointer info,int length);
        boolean QueryInformationJobObject(Pointer job,int kind,Pointer info,int length,IntByReference written);
        boolean AssignProcessToJobObject(Pointer job,Pointer process);
        boolean IsProcessInJob(Pointer process,Pointer job,IntByReference result);
        Pointer OpenProcess(int access,boolean inherit,int pid);
        boolean CloseHandle(Pointer handle);
    }
    private static final class Library {static final Kernel32 API=Native.load("kernel32",Kernel32.class);}
    public static final class SizeT extends IntegerType {public SizeT(){this(0);}public SizeT(long value){super(Native.SIZE_T_SIZE,value,true);}}
    @Structure.FieldOrder({"processTime","jobTime","flags","minWorkingSet","maxWorkingSet","activeProcessLimit","affinity","priorityClass","schedulingClass"})
    public static final class Basic extends Structure {
        public long processTime,jobTime;public int flags;public SizeT minWorkingSet=new SizeT(),maxWorkingSet=new SizeT();public int activeProcessLimit;public SizeT affinity=new SizeT();public int priorityClass,schedulingClass;
    }
    @Structure.FieldOrder({"readOperations","writeOperations","otherOperations","readBytes","writeBytes","otherBytes"})
    public static final class Io extends Structure {public long readOperations,writeOperations,otherOperations,readBytes,writeBytes,otherBytes;}
    @Structure.FieldOrder({"basic","io","processMemoryLimit","jobMemoryLimit","peakProcessMemory","peakJobMemory"})
    public static final class Extended extends Structure {
        public Basic basic=new Basic();public Io io=new Io();public SizeT processMemoryLimit=new SizeT(),jobMemoryLimit=new SizeT(),peakProcessMemory=new SizeT(),peakJobMemory=new SizeT();
    }
    public record Snapshot(long pid,int flags,long processLimitBytes,long jobLimitBytes,long peakProcessCommitBytes,long peakJobCommitBytes,boolean assigned,int structureSize){}
    private final long pid;private Pointer handle;private boolean assigned;
    private WindowsJob(long pid,Pointer handle){this.pid=pid;this.handle=handle;OPEN_HANDLES.incrementAndGet();}
    static int openHandles(){return OPEN_HANDLES.get();}
    static boolean supported(){return System.getProperty("os.name","").startsWith("Windows")&&Native.POINTER_SIZE==8;}
    public static WindowsJob attach(Process process,long processLimit,long jobLimit)throws IOException {
        if(!supported())throw new IOException("WINDOWS_JOB_UNAVAILABLE: Windows x64 required");
        if(processLimit<16L*1024*1024||jobLimit<16L*1024*1024)throw new IOException("Invalid job memory budget");
        WindowsJob job=null;Pointer processHandle=null;
        try {
            var api=Library.API;Pointer raw=api.CreateJobObjectW(null,null);if(raw==null)throw failure("CreateJobObjectW");job=new WindowsJob(process.pid(),raw);
            var limits=new Extended();if(limits.size()!=144||limits.basic.size()!=64||limits.io.size()!=48)throw new IOException("Unexpected Windows x64 Job Object ABI");
            limits.basic.flags=EXPECTED_FLAGS;limits.basic.activeProcessLimit=1;limits.processMemoryLimit=new SizeT(processLimit);limits.jobMemoryLimit=new SizeT(jobLimit);limits.write();
            if(!api.SetInformationJobObject(raw,9,limits.getPointer(),limits.size()))throw failure("SetInformationJobObject");
            processHandle=api.OpenProcess(0x100|0x1|0x400,false,Math.toIntExact(process.pid()));if(processHandle==null)throw failure("OpenProcess");
            if(!api.AssignProcessToJobObject(raw,processHandle))throw failure("AssignProcessToJobObject");
            var inJob=new IntByReference();if(!api.IsProcessInJob(processHandle,raw,inJob)||inJob.getValue()==0)throw failure("IsProcessInJob");job.assigned=true;
            var check=job.snapshot();if(check.flags()!=EXPECTED_FLAGS||check.processLimitBytes()!=processLimit||check.jobLimitBytes()!=jobLimit)throw new IOException("Job limits readback mismatch");
            return job;
        }catch(IOException|RuntimeException|LinkageError error){if(job!=null)try{job.close();}catch(IOException suppressed){error.addSuppressed(suppressed);}throw error instanceof IOException io?io:new IOException("WINDOWS_JOB_UNAVAILABLE: "+error,error);}
        finally{if(processHandle!=null&&!Library.API.CloseHandle(processHandle)){IOException failed=failure("Close process handle");if(job!=null)try{job.close();}catch(IOException cleanup){failed.addSuppressed(cleanup);}throw failed;}}
    }
    public synchronized Snapshot snapshot()throws IOException {
        if(handle==null)throw new IOException("Job handle closed");var info=new Extended();var written=new IntByReference();
        if(!Library.API.QueryInformationJobObject(handle,9,info.getPointer(),info.size(),written))throw failure("QueryInformationJobObject");info.read();
        if(written.getValue()!=info.size())throw new IOException("Job readback length mismatch");
        return new Snapshot(pid,info.basic.flags,info.processMemoryLimit.longValue(),info.jobMemoryLimit.longValue(),info.peakProcessMemory.longValue(),info.peakJobMemory.longValue(),assigned,info.size());
    }
    @Override public synchronized void close()throws IOException {if(handle!=null){if(!Library.API.CloseHandle(handle))throw failure("Close job handle");handle=null;OPEN_HANDLES.decrementAndGet();}}
    private static IOException failure(String operation){return new IOException(operation+" failed, GetLastError="+Native.getLastError());}
}
