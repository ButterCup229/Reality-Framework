package com.reality.common.creator.building.cache;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Path;

/** Local-drive reads only. Ask Windows to reject redirection during the open itself.
 * Unknown providers and unsupported native calls use the checked Java reader. */
final class WindowsCacheFileRead {
    private WindowsCacheFileRead() {}
    private interface Nt extends StdCallLibrary {
        int NtOpenFile(PointerByReference file, int access, Pointer attributes,
                       Pointer ioStatus, int share, int options);
    }
    private interface Kernel extends StdCallLibrary {
        boolean GetFileSizeEx(Pointer file, LongByReference bytes);
        int GetFileType(Pointer file);
        boolean ReadFile(Pointer file, byte[] data, int size, IntByReference count, Pointer overlapped);
        boolean CloseHandle(Pointer file);
    }
    private static final class Library {
        static final Nt NT=Native.load("ntdll",Nt.class);
        static final Kernel KERNEL=Native.load("kernel32",Kernel.class);
    }
    @Structure.FieldOrder({"length","maximum","buffer"})
    public static final class UnicodeName extends Structure {
        public short length, maximum;
        public Pointer buffer;
    }
    @Structure.FieldOrder({"length","root","name","flags","security","quality"})
    public static final class ObjectAttributes extends Structure {
        public int length;
        public Pointer root, name;
        public int flags;
        public Pointer security, quality;
    }
    private static final int OBJ_DONT_REPARSE=0x1000, OBJ_CASE_INSENSITIVE=0x40;
    private static final int FILE_READ_DATA=1, SYNCHRONIZE=0x100000, FILE_READ_ATTRIBUTES=0x80;
    private static final int FILE_NON_DIRECTORY_FILE=0x40, FILE_SYNCHRONOUS_IO_NONALERT=0x20;
    private static final int SHARE_READ_WRITE_DELETE=7, FILE_TYPE_DISK=1;
    // The disk worker handles thousands of tiny files. Reuse the native call arguments,
    // never a directory trust result, a file handle, or building contents.
    private static final ThreadLocal<Arguments> ARGUMENTS=ThreadLocal.withInitial(Arguments::new);
    private static final class Arguments {
        final Memory status=new Memory(2L*Native.POINTER_SIZE);
        final UnicodeName name=new UnicodeName();
        final ObjectAttributes attrs=new ObjectAttributes();
        final PointerByReference file=new PointerByReference();
        final LongByReference size=new LongByReference();
        final IntByReference count=new IntByReference();
        Memory path=new Memory(1024);
        Arguments(){
            attrs.length=attrs.size();attrs.name=name.getPointer();
            attrs.flags=OBJ_DONT_REPARSE|OBJ_CASE_INSENSITIVE;attrs.write();
        }
        void setName(String value){
            long bytes=(value.length()+1L)*2;
            if(bytes>path.size()){path.close();path=new Memory(bytes);}
            path.setWideString(0,value);
            name.length=(short)(bytes-2);name.maximum=(short)bytes;name.buffer=path;name.write();
        }
    }

    /** Null requests the portable path, including its missing-file and permission semantics. */
    static byte[] tryRead(Path file, int maximum) throws IOException {
        if(file.getFileSystem()!=FileSystems.getDefault() || file.getRoot()==null ||
                file.getRoot().toString().length()!=3 || file.getRoot().toString().charAt(1)!=':')return null;
        String name="\\??\\"+file;
        if(name.length()>32766)return null;
        var args=ARGUMENTS.get();args.setName(name);args.file.setValue(null);
        int rc=Library.NT.NtOpenFile(args.file,FILE_READ_DATA|FILE_READ_ATTRIBUTES|SYNCHRONIZE,
                args.attrs.getPointer(),args.status,SHARE_READ_WRITE_DELETE,FILE_NON_DIRECTORY_FILE|FILE_SYNCHRONOUS_IO_NONALERT);
        if(rc<0)return null;
        Pointer handle=args.file.getValue();
        if(handle==null)return null;
        try{
            if(Library.KERNEL.GetFileType(handle)!=FILE_TYPE_DISK || !Library.KERNEL.GetFileSizeEx(handle,args.size))
                throw new IOException("Invalid cache file");
            long n=args.size.getValue();
            if(n<=0 || n>maximum)throw new IOException("Invalid cache file size");
            var data=new byte[(int)n];
            if(!Library.KERNEL.ReadFile(handle,data,data.length,args.count,null) || args.count.getValue()!=data.length)
                throw new IOException("Incomplete local cache read");
            return data;
        }finally{Library.KERNEL.CloseHandle(handle);}
    }
}
