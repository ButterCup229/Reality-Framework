package com.reality.common.script.javascript.internal;

import com.sun.jna.*;
import com.sun.jna.ptr.*;
import com.sun.jna.win32.StdCallLibrary;

/** Win32 x64 declarations. These classes never enter the guest worker classpath. */
final class WindowsNative {
    private WindowsNative() {}
    interface Api extends StdCallLibrary {
        Pointer CreateJobObjectW(Pointer security, WString name);
        boolean SetInformationJobObject(Pointer job, int kind, Pointer information, int length);
        boolean QueryInformationJobObject(Pointer job, int kind, Pointer information, int length, IntByReference written);
        boolean AssignProcessToJobObject(Pointer job, Pointer process);
        boolean IsProcessInJob(Pointer process, Pointer job, IntByReference result);
        boolean CreatePipe(PointerByReference read, PointerByReference write, Pointer security, int size);
        boolean SetHandleInformation(Pointer handle, int mask, int flags);
        boolean InitializeProcThreadAttributeList(Pointer list, int count, int flags, Pointer size);
        boolean UpdateProcThreadAttribute(Pointer list, int flags, SizeT attribute, Pointer value, SizeT size, Pointer previous, Pointer returned);
        void DeleteProcThreadAttributeList(Pointer list);
        boolean CreateProcessW(WString application, char[] command, Pointer processSecurity, Pointer threadSecurity,
                               boolean inherit, int flags, Pointer environment, WString cwd, Pointer startup, Pointer information);
        int ResumeThread(Pointer thread);
        int WaitForSingleObject(Pointer handle, int millis);
        boolean GetExitCodeProcess(Pointer process, IntByReference exitCode);
        boolean TerminateProcess(Pointer process, int exitCode);
        boolean ReadFile(Pointer handle, byte[] bytes, int count, IntByReference read, Pointer overlapped);
        boolean WriteFile(Pointer handle, byte[] bytes, int count, IntByReference written, Pointer overlapped);
        boolean CloseHandle(Pointer handle);
    }
    static final class Library { static final Api API = Native.load("kernel32", Api.class); }
    public static final class SizeT extends IntegerType { public SizeT() { this(0); } public SizeT(long value) { super(Native.SIZE_T_SIZE, value, true); } }
    @Structure.FieldOrder({"length", "descriptor", "inherit"})
    public static final class Security extends Structure { public int length; public Pointer descriptor; public int inherit; public Security() { length = size(); } }
    @Structure.FieldOrder({"size", "reserved", "desktop", "title", "x", "y", "xSize", "ySize", "xChars", "yChars", "fill", "flags", "show", "reservedCount", "reservedBytes", "stdin", "stdout", "stderr"})
    public static final class Startup extends Structure {
        public int size; public Pointer reserved, desktop, title; public int x,y,xSize,ySize,xChars,yChars,fill,flags;
        public short show,reservedCount; public Pointer reservedBytes,stdin,stdout,stderr;
    }
    @Structure.FieldOrder({"startup", "attributes"})
    public static final class StartupEx extends Structure { public Startup startup = new Startup(); public Pointer attributes; }
    @Structure.FieldOrder({"process", "thread", "pid", "threadId"})
    public static final class ProcessInfo extends Structure { public Pointer process, thread; public int pid, threadId; }
    @Structure.FieldOrder({"processTime", "jobTime", "flags", "minWorkingSet", "maxWorkingSet", "activeProcessLimit", "affinity", "priorityClass", "schedulingClass"})
    public static final class Basic extends Structure {
        public long processTime,jobTime; public int flags; public SizeT minWorkingSet=new SizeT(),maxWorkingSet=new SizeT();
        public int activeProcessLimit; public SizeT affinity=new SizeT(); public int priorityClass,schedulingClass;
    }
    @Structure.FieldOrder({"readOperations", "writeOperations", "otherOperations", "readBytes", "writeBytes", "otherBytes"})
    public static final class Io extends Structure { public long readOperations,writeOperations,otherOperations,readBytes,writeBytes,otherBytes; }
    @Structure.FieldOrder({"basic", "io", "processMemoryLimit", "jobMemoryLimit", "peakProcessMemory", "peakJobMemory"})
    public static final class Extended extends Structure {
        public Basic basic = new Basic(); public Io io = new Io();
        public SizeT processMemoryLimit=new SizeT(),jobMemoryLimit=new SizeT(),peakProcessMemory=new SizeT(),peakJobMemory=new SizeT();
    }
}
