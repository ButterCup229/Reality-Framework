import com.google.gson.*;
import com.sun.jna.*;
import com.sun.jna.win32.StdCallLibrary;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Trusted synthetic native-memory peer. Never executes JS; JNA is not in the JS helper classpath. */
public final class NativeMemoryWorker {
    interface MemoryApi extends StdCallLibrary {
        Pointer VirtualAlloc(Pointer address,WindowsJob.SizeT bytes,int allocation,int protection);
        boolean VirtualFree(Pointer address,WindowsJob.SizeT bytes,int type);
    }
    public static void main(String[] args)throws Exception {
        long generation=Long.parseLong(args[0]);var ready=new JsonObject();ready.addProperty("type","ready");ready.addProperty("generation",generation);ready.addProperty("heapMaxBytes",Runtime.getRuntime().maxMemory());PersistentProbeWorker.send(ready);
        byte[] raw=PersistentProbeWorker.readFrame(System.in,131072);if(raw==null)return;var request=JsonParser.parseString(new String(raw,StandardCharsets.UTF_8)).getAsJsonObject();String mode=request.getAsJsonObject("payload").get("source").getAsString();
        if(mode.equals("wait")){Thread.sleep(30000);return;}
        var api=Native.load("kernel32",MemoryApi.class);var allocated=new ArrayList<Pointer>();long total=0;int error=0;
        try {
            for(int i=0;i<128;i++){
                Pointer memory=api.VirtualAlloc(null,new WindowsJob.SizeT(4L*1024*1024),0x3000,0x4);
                if(memory==null){error=Native.getLastError();break;}
                // Touch each 4 KiB page of already committed private memory; never more than the assigned job allows.
                for(long offset=0;offset<4L*1024*1024;offset+=4096)memory.setByte(offset,(byte)1);
                allocated.add(memory);total+=4L*1024*1024;
            }
            if(error==0)throw new AssertionError("512 MiB commit unexpectedly succeeded under a 384 MiB job");
            if(mode.equals("retry-after-denial")){
                // Retain pressure but leave JVM bookkeeping headroom, then keep asking for an over-budget chunk.
                for(int i=0;i<16&&!allocated.isEmpty();i++)api.VirtualFree(allocated.removeLast(),new WindowsJob.SizeT(0),0x8000);
                var deniedSize=new WindowsJob.SizeT(128L*1024*1024);var zero=new WindowsJob.SizeT(0);
                while(true){Pointer memory=api.VirtualAlloc(null,deniedSize,0x3000,0x4);if(memory!=null)api.VirtualFree(memory,zero,0x8000);}
            }
            var actions=new JsonArray();actions.add(action("probe:value",total));actions.add(action("probe:new",error));var payload=new JsonObject();payload.addProperty("ok",true);payload.add("actions",actions);
            var response=new JsonObject();response.addProperty("type","result");response.addProperty("generation",generation);response.addProperty("id",request.get("id").getAsLong());response.add("payload",payload);PersistentProbeWorker.send(response);
        }finally{for(Pointer memory:allocated)api.VirtualFree(memory,new WindowsJob.SizeT(0),0x8000);}
        Thread.sleep(30000);
    }
    private static JsonObject action(String ref,long value){var action=new JsonObject();action.addProperty("target","target");action.addProperty("effect","grant");action.addProperty("ref",ref);action.addProperty("value",value);return action;}
}
