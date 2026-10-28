import com.google.gson.*;
import org.graalvm.polyglot.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** One Engine, fresh Context per request. Protocol output happens only after context cleanup. */
public final class PersistentProbeWorker {
    static final Source BOOTSTRAP=Source.newBuilder("js",ProbeWorker.BOOTSTRAP,"probe-bootstrap.js").cached(true).buildLiteral();
    static byte[] readFrame(InputStream input,int limit)throws IOException {
        var out=new ByteArrayOutputStream();
        for(int value;(value=input.read())!=-1;){if(value=='\n')return out.toByteArray();if(out.size()>=limit)throw new IOException("FRAME_LIMIT");out.write(value);}
        if(out.size()!=0)throw new EOFException("Truncated frame");return null;
    }
    static void send(JsonObject frame){System.out.println(frame);System.out.flush();}
    static long protocolInteger(JsonObject frame,String key)throws IOException {
        JsonElement value=frame.get(key);
        if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber())throw new IOException("Protocol integer required");
        try{return value.getAsBigDecimal().longValueExact();}catch(ArithmeticException invalid){throw new IOException("Protocol integer out of range",invalid);}
    }
    public static void main(String[] args)throws Exception {
        long generation=Long.parseLong(args[0]);
        try(Engine engine=Engine.newBuilder("js").sandbox(SandboxPolicy.CONSTRAINED).allowExperimentalOptions(false)
            .option("engine.WarnInterpreterOnly","false").useSystemProperties(false)
            .in(InputStream.nullInputStream()).out(OutputStream.nullOutputStream()).err(OutputStream.nullOutputStream()).build()) {
            try(Context warm=ProbeWorker.context(engine)){warm.eval(BOOTSTRAP);}
            var ready=new JsonObject();ready.addProperty("type","ready");ready.addProperty("generation",generation);ready.addProperty("heapMaxBytes",Runtime.getRuntime().maxMemory());send(ready);
            for(byte[] bytes;(bytes=readFrame(System.in,131072))!=null;){
                JsonObject frame=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
                if(!frame.keySet().equals(java.util.Set.of("type","generation","id","payload"))||!frame.get("type").getAsString().equals("run")||protocolInteger(frame,"generation")!=generation)throw new IOException("Invalid request protocol");
                long id=protocolInteger(frame,"id");if(id<1)throw new IOException("Invalid request ID");
                JsonObject request=frame.getAsJsonObject("payload"),result;
                try {
                    ProbeController.validateRequest(request);
                    try(Context context=ProbeWorker.context(engine)){
                        Value factory=context.eval(BOOTSTRAP);
                        result=JsonParser.parseString(ProbeWorker.execute(factory,request.toString())).getAsJsonObject();
                    }
                }catch(Throwable error){
                    if(error instanceof OutOfMemoryError||(error instanceof PolyglotException polyglot&&polyglot.isResourceExhausted()))Runtime.getRuntime().halt(73);
                    result=new JsonObject();result.addProperty("ok",false);String message=error.getClass().getSimpleName()+": "+error.getMessage();result.addProperty("error",message.substring(0,Math.min(512,message.length())));
                }
                JsonObject response=new JsonObject();response.addProperty("type","result");response.addProperty("generation",generation);response.addProperty("id",id);response.add("payload",result);send(response);
            }
        }
    }
}
