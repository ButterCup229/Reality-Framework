package com.reality.common.script.javascript.internal;

import com.sun.jna.*;
import com.sun.jna.ptr.*;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** CREATE_SUSPENDED -> verified Job assignment -> ResumeThread. Never starts an unguarded Java helper. */
public final class WindowsProcessLauncher {
    private static final int JOB_FLAGS = 0x100 | 0x200 | 0x2000 | 0x8 | 0x400;
    private WindowsProcessLauncher() {}
    public record MemoryUsage(long processLimitBytes, long jobLimitBytes, long peakProcessCommitBytes,
                              long peakJobCommitBytes, boolean assignedBeforeResume) {}

    public static GuardedProcess launch(List<String> command, Path directory, long processBytes, long jobBytes) throws IOException {
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new IOException("MEMORY_GUARD_UNAVAILABLE: Windows backend required");
        try { return launchWindows(command, directory, processBytes, jobBytes); }
        catch (RuntimeException | LinkageError failure) { throw new IOException("WINDOWS_GUARD_UNAVAILABLE", failure); }
    }
    private static GuardedProcess launchWindows(List<String> command, Path directory, long processBytes, long jobBytes) throws IOException {
        if (Native.POINTER_SIZE != 8 || Native.WCHAR_SIZE != 2) throw new IOException("WINDOWS_X64_REQUIRED");
        if (command.isEmpty() || command.stream().anyMatch(s -> s == null || s.indexOf('\0') >= 0)) throw new IOException("INVALID_COMMAND");
        String commandLine = String.join(" ", command.stream().map(WindowsProcessLauncher::quote).toList());
        if (commandLine.length() >= 32766) throw new IOException("COMMAND_LIMIT");
        var api = WindowsNative.Library.API; var startup = new WindowsNative.StartupEx(); var info = new WindowsNative.ProcessInfo();
        if (startup.size() != 112 || startup.startup.size() != 104 || info.size() != 24) throw new IOException("WINDOWS_STARTUP_ABI_MISMATCH");
        var handles = new ArrayList<Handle>(); Job job = null; Handle process = null, thread = null;
        Memory attributes = null; boolean initializedAttributes = false, transferred = false, created = false, threadReleased = false;
        try {
            job = new Job(processBytes, jobBytes);
            var security = new WindowsNative.Security(); security.inherit = 1; security.write();
            Handle[] stdin = pipe(security, handles), stdout = pipe(security, handles), stderr = pipe(security, handles);
            // Parent endpoints are explicitly non-inheritable. Only the other three enter HANDLE_LIST.
            for (Handle parent : List.of(stdin[1], stdout[0], stderr[0])) if (!api.SetHandleInformation(parent.value(), 1, 0)) throw error("SetHandleInformation");
            try (var size = new Memory(8); var inherited = new Memory(3L * Native.POINTER_SIZE)) {
                size.clear(); api.InitializeProcThreadAttributeList(null, 1, 0, size);
                long attributeBytes = size.getLong(0); if (attributeBytes <= 0 || attributeBytes > 65536) throw error("InitializeProcThreadAttributeList size");
                attributes = new Memory(attributeBytes);
                if (!api.InitializeProcThreadAttributeList(attributes, 1, 0, size)) throw error("InitializeProcThreadAttributeList");
                initializedAttributes = true;
                inherited.setPointer(0, stdin[0].value()); inherited.setPointer(Native.POINTER_SIZE, stdout[1].value()); inherited.setPointer(2L * Native.POINTER_SIZE, stderr[1].value());
                if (!api.UpdateProcThreadAttribute(attributes, 0, new WindowsNative.SizeT(0x20002), inherited,
                        new WindowsNative.SizeT(inherited.size()), null, null)) throw error("UpdateProcThreadAttribute HANDLE_LIST");
                startup.startup.size = startup.size(); startup.startup.flags = 0x100; // STARTF_USESTDHANDLES
                startup.startup.stdin = stdin[0].value(); startup.startup.stdout = stdout[1].value(); startup.startup.stderr = stderr[1].value();
                startup.attributes = attributes; startup.write(); info.write();
                String systemRoot = System.getenv("SystemRoot");
                if (systemRoot == null || systemRoot.indexOf('\0') >= 0) throw new IOException("SYSTEMROOT_REQUIRED");
                char[] environment = ("SystemRoot=" + systemRoot + '\0' + '\0').toCharArray();
                try (var environmentBlock = new Memory((long) environment.length * Native.WCHAR_SIZE)) {
                    environmentBlock.write(0, environment, 0, environment.length);
                    int flags = 0x4 | 0x400 | 0x80000 | 0x08000000; // SUSPENDED | UNICODE_ENVIRONMENT | EXTENDED_STARTUP | NO_WINDOW
                    if (!api.CreateProcessW(new WString(command.getFirst()), (commandLine + '\0').toCharArray(), null, null,
                            true, flags, environmentBlock, new WString(directory.toString()), startup.getPointer(), info.getPointer())) throw error("CreateProcessW suspended");
                    created = true;
                }
            }
            info.read(); process = new Handle(info.process); thread = new Handle(info.thread);
            long pid = Integer.toUnsignedLong(info.pid);
            // The initial thread has never run. Closing parent copies leaves no spare pipe endpoints alive.
            stdin[0].close(); stdout[1].close(); stderr[1].close();
            job.assign(process, pid);
            if (api.ResumeThread(thread.value()) != 1) throw error("ResumeThread");
            thread.close(); thread = null; threadReleased = true;
            var result = new GuardedProcess(process, job, pid, new PipeInput(stdout[0]), new PipeInput(stderr[0]), new PipeOutput(stdin[1]));
            transferred = true; return result;
        } finally {
            if (initializedAttributes) api.DeleteProcThreadAttributeList(attributes);
            if (attributes != null) attributes.close();
            if (!transferred) {
                // Recover directly from native output even if Structure.read/wrapping failed after CreateProcess.
                if (created && process == null) process = new Handle(info.getPointer().getPointer(0));
                if (created && thread == null && !threadReleased) thread = new Handle(info.getPointer().getPointer(Native.POINTER_SIZE));
                if (process != null) { api.TerminateProcess(process.value(), 1); api.WaitForSingleObject(process.value(), 3000); }
                IOException cleanup = null;
                if (job != null) try { job.close(); } catch (IOException failure) { cleanup = failure; }
                for (Handle handle : handles) try { handle.close(); } catch (IOException failure) { cleanup = failure; }
                if (thread != null) try { thread.close(); } catch (IOException failure) { cleanup = failure; }
                if (process != null) try { process.close(); } catch (IOException failure) { cleanup = failure; }
                if (cleanup != null) throw cleanup;
            }
        }
    }
    private static Handle[] pipe(WindowsNative.Security security, List<Handle> handles) throws IOException {
        var read = new PointerByReference(); var write = new PointerByReference();
        if (!WindowsNative.Library.API.CreatePipe(read, write, security.getPointer(), 0)) throw error("CreatePipe");
        Handle r = new Handle(read.getValue()), w = new Handle(write.getValue()); handles.add(r); handles.add(w); return new Handle[]{r,w};
    }
    static String quote(String argument) {
        var output = new StringBuilder("\""); int slashes = 0;
        for (char c : argument.toCharArray()) {
            if (c == '\\') { slashes++; continue; }
            output.append("\\".repeat(c == '"' ? slashes * 2 + 1 : slashes)); output.append(c); slashes = 0;
        }
        return output.append("\\".repeat(slashes * 2)).append('"').toString();
    }
    private static IOException error(String action) { return new IOException(action + " failed, Win32=" + Native.getLastError()); }
    private static final class Handle implements AutoCloseable {
        private Pointer pointer;
        Handle(Pointer value) throws IOException { if (value == null || Pointer.nativeValue(value) == -1) throw new IOException("INVALID_NATIVE_HANDLE"); pointer = value; }
        synchronized Pointer value() { if (pointer == null) throw new IllegalStateException("HANDLE_CLOSED"); return pointer; }
        @Override public synchronized void close() throws IOException { if (pointer != null) { if (!WindowsNative.Library.API.CloseHandle(pointer)) throw error("CloseHandle"); pointer = null; } }
    }
    private static final class Job implements AutoCloseable {
        private final Handle handle; private final long processLimit, jobLimit; private boolean assigned;
        Job(long processLimit, long jobLimit) throws IOException {
            if (processLimit < 16L*1024*1024 || jobLimit < 16L*1024*1024) throw new IOException("INVALID_MEMORY_POLICY");
            this.processLimit = processLimit; this.jobLimit = jobLimit;
            handle = new Handle(WindowsNative.Library.API.CreateJobObjectW(null, null));
            boolean success = false;
            try {
                var limits = new WindowsNative.Extended();
                if (limits.size() != 144 || limits.basic.size() != 64 || limits.io.size() != 48) throw new IOException("WINDOWS_JOB_ABI_MISMATCH");
                limits.basic.flags = JOB_FLAGS; limits.basic.activeProcessLimit = 1;
                limits.processMemoryLimit = new WindowsNative.SizeT(processLimit); limits.jobMemoryLimit = new WindowsNative.SizeT(jobLimit); limits.write();
                if (!WindowsNative.Library.API.SetInformationJobObject(handle.value(), 9, limits.getPointer(), limits.size())) throw error("SetInformationJobObject");
                success = true;
            } finally { if (!success) handle.close(); }
        }
        void assign(Handle process, long pid) throws IOException {
            if (!WindowsNative.Library.API.AssignProcessToJobObject(handle.value(), process.value())) throw error("AssignProcessToJobObject before resume");
            var inJob = new IntByReference();
            if (!WindowsNative.Library.API.IsProcessInJob(process.value(), handle.value(), inJob) || inJob.getValue() == 0) throw new IOException("JOB_ASSIGNMENT_UNCONFIRMED pid=" + pid);
            assigned = true; snapshot();
        }
        synchronized MemoryUsage snapshot() throws IOException {
            var information = new WindowsNative.Extended(); var written = new IntByReference();
            if (!WindowsNative.Library.API.QueryInformationJobObject(handle.value(), 9, information.getPointer(), information.size(), written)) throw error("QueryInformationJobObject");
            information.read();
            if (written.getValue() != information.size() || information.basic.flags != JOB_FLAGS || information.basic.activeProcessLimit != 1
                    || information.processMemoryLimit.longValue() != processLimit || information.jobMemoryLimit.longValue() != jobLimit) throw new IOException("JOB_POLICY_READBACK_MISMATCH");
            return new MemoryUsage(processLimit, jobLimit, information.peakProcessMemory.longValue(), information.peakJobMemory.longValue(), assigned);
        }
        @Override public void close() throws IOException { handle.close(); }
    }
    private static final class PipeInput extends InputStream {
        private final Handle handle; private final byte[] buffer = new byte[8192]; private int index, limit; private volatile boolean closed;
        PipeInput(Handle handle) { this.handle = handle; }
        private int fill() throws IOException {
            if (closed) return -1; var count = new IntByReference();
            if (!WindowsNative.Library.API.ReadFile(handle.value(), buffer, buffer.length, count, null)) {
                int error = Native.getLastError(); if (error == 109 || error == 232) return -1; throw new IOException("PIPE_READ Win32=" + error);
            }
            index = 0; limit = count.getValue(); return limit == 0 ? -1 : limit;
        }
        @Override public int read() throws IOException { if (index == limit && fill() == -1) return -1; return buffer[index++] & 255; }
        @Override public int read(byte[] output, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, output.length); if (length == 0) return 0;
            if (index == limit && fill() == -1) return -1; int n = Math.min(length, limit-index); System.arraycopy(buffer,index,output,offset,n); index+=n; return n;
        }
        @Override public void close() throws IOException { closed = true; handle.close(); }
    }
    private static final class PipeOutput extends OutputStream {
        private final Handle handle; private boolean closed;
        PipeOutput(Handle handle) { this.handle = handle; }
        @Override public void write(int value) throws IOException { write(new byte[]{(byte)value}); }
        @Override public synchronized void write(byte[] input, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset,length,input.length); if (closed) throw new IOException("PIPE_CLOSED");
            while (length > 0) {
                byte[] chunk = Arrays.copyOfRange(input,offset,offset+Math.min(8192,length)); var count = new IntByReference();
                if (!WindowsNative.Library.API.WriteFile(handle.value(),chunk,chunk.length,count,null) || count.getValue() <= 0) throw error("WriteFile");
                offset+=count.getValue(); length-=count.getValue();
            }
        }
        @Override public synchronized void close() throws IOException { closed = true; handle.close(); }
    }
    public static final class GuardedProcess extends Process implements AutoCloseable {
        private final Handle process; private final Job job; private final long pid; private final PipeInput output,error; private final PipeOutput input;
        private volatile boolean closed; private boolean terminationRequested; private volatile int finalExit; private volatile MemoryUsage finalMemory;
        private GuardedProcess(Handle process, Job job, long pid, PipeInput output, PipeInput error, PipeOutput input) { this.process=process;this.job=job;this.pid=pid;this.output=output;this.error=error;this.input=input; }
        @Override public OutputStream getOutputStream() { return input; }
        @Override public InputStream getInputStream() { return output; }
        @Override public InputStream getErrorStream() { return error; }
        @Override public long pid() { return pid; }
        public synchronized MemoryUsage memoryUsage() throws IOException { return closed ? finalMemory : job.snapshot(); }
        @Override public synchronized boolean isAlive() {
            if(closed)return false;
            int state=WindowsNative.Library.API.WaitForSingleObject(process.value(),0);
            if(state==0)return false;if(state==258)return true;
            throw new UncheckedIOException(error("WaitForSingleObject"));
        }
        @Override public synchronized int exitValue() {
            if (closed) return finalExit; if (isAlive()) throw new IllegalThreadStateException("Helper is alive");
            var exit = new IntByReference(); if (!WindowsNative.Library.API.GetExitCodeProcess(process.value(),exit)) throw new UncheckedIOException(error("GetExitCodeProcess")); return exit.getValue();
        }
        @Override public int waitFor() throws InterruptedException { while (!waitFor(100,TimeUnit.MILLISECONDS)) if (Thread.interrupted()) throw new InterruptedException(); return exitValue(); }
        @Override public synchronized boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            if (closed) return true; if (Thread.interrupted()) throw new InterruptedException();
            long nanos=unit.toNanos(timeout); long deadline=System.nanoTime()+Math.max(0,nanos);
            do { long remaining=Math.max(0,deadline-System.nanoTime()); int millis=(int)Math.min(100,Math.max(0,(remaining+999999)/1000000));
                int result=WindowsNative.Library.API.WaitForSingleObject(process.value(),millis);
                if (result==0) return true; if (result!=258) throw new UncheckedIOException(error("WaitForSingleObject"));
                if (Thread.interrupted()) throw new InterruptedException();
            } while(System.nanoTime()<deadline); return false;
        }
        @Override public void destroy() { destroyForcibly(); }
        @Override public synchronized Process destroyForcibly() {
            if (closed || terminationRequested || !isAlive()) return this;
            if (WindowsNative.Library.API.TerminateProcess(process.value(),1)) terminationRequested=true;
            else {
                int error=Native.getLastError();
                // Windows may report ACCESS_DENIED while another kill request is completing.
                if (WindowsNative.Library.API.WaitForSingleObject(process.value(),1000)!=0)
                    throw new UncheckedIOException(new IOException("TerminateProcess failed, Win32="+error));
                terminationRequested=true;
            }
            return this;
        }
        @Override public synchronized void close() throws IOException {
            if (closed) return; IOException failure=null;
            try { destroyForcibly(); if(!waitFor(3,TimeUnit.SECONDS))failure=new IOException("HELPER_NOT_REAPED"); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt();failure=new IOException(interrupted); }
            catch (RuntimeException error) { failure=new IOException(error); }
            try { finalMemory=job.snapshot(); } catch(IOException error) { failure=error; }
            try { job.close(); } catch(IOException error) { failure=error; }
            try { if(!waitFor(3,TimeUnit.SECONDS))failure=new IOException("JOB_KILL_DID_NOT_REAP_HELPER");else finalExit=exitValue(); }
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();failure=new IOException(interrupted);}
            for(AutoCloseable resource:List.of(input,output,error,process))try{resource.close();}catch(Exception error){failure=new IOException(error);}
            closed=true; if(failure!=null)throw failure;
        }
    }
}
