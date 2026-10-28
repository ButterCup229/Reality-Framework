package com.reality.scriptworker;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkerSessionTest {
    private static JsonObject envelope(long generation,long id) throws Exception {
        var request=new JsonObject();
        request.addProperty("mode","syntax-check");request.addProperty("sourceVersion",1);
        request.addProperty("apiVersion",WorkerProtocol.API_VERSION);request.addProperty("source","");
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(new byte[0]));
        request.addProperty("sourceHash",hash);request.add("unavailable",new JsonArray());
        for(String field:List.of("values","bindings","read","write","nativeStatuses","buffs")){
            var roles=new JsonObject();for(String role:WorkerProtocol.ROLES)roles.add(role,field.equals("values")?new JsonObject():new JsonArray());request.add(field,roles);
        }
        var envelope=new JsonObject();envelope.addProperty("type","run");envelope.addProperty("protocol",WorkerProtocol.VERSION);
        envelope.addProperty("generation",generation);envelope.addProperty("id",id);envelope.addProperty("sourceHash",hash);envelope.add("payload",request);
        return envelope;
    }
    @Test void requiresPositiveGeneration(){assertThrows(IllegalArgumentException.class,()->new WorkerSession(0));}
    @Test void rejectsReplaysWrongGenerationAndUnknownFields() throws Exception {
        var session=new WorkerSession(3);session.accept(envelope(3,1));
        assertThrows(IOException.class,()->session.accept(envelope(3,1)));
        assertThrows(IOException.class,()->session.accept(envelope(4,2)));
        var extra=envelope(3,2);extra.addProperty("extra",true);assertThrows(IllegalArgumentException.class,()->session.accept(extra));
        assertEquals(2,session.accept(envelope(3,2)).id());
    }
    @Test void invalidHashDoesNotConsumeSequence() throws Exception {
        var session=new WorkerSession(1);var bad=envelope(1,2);bad.addProperty("sourceHash","f".repeat(64));
        assertThrows(IOException.class,()->session.accept(bad));assertEquals(1,session.accept(envelope(1,1)).id());
    }
    @Test void responseRetainsAcceptedIdentityAndCapsOutput() throws Exception {
        var session=new WorkerSession(9);var accepted=session.accept(envelope(9,11));var value=new JsonObject();value.addProperty("data","中".repeat(WorkerProtocol.MAX_FRAME));
        var result=session.result(accepted,value);assertEquals(11,result.get("id").getAsLong());assertEquals(9,result.get("generation").getAsLong());
        assertEquals(accepted.hash(),result.get("sourceHash").getAsString());assertEquals("OUTPUT_FRAME_LIMIT",result.getAsJsonObject("payload").get("error").getAsString());
    }
    @Test void framingRejectsTruncatedAndOversizedData() throws Exception {
        assertNull(WorkerProtocol.read(new ByteArrayInputStream(new byte[0])));
        assertArrayEquals("{}".getBytes(StandardCharsets.UTF_8),WorkerProtocol.read(new ByteArrayInputStream("{}\n".getBytes(StandardCharsets.UTF_8))));
        assertThrows(EOFException.class,()->WorkerProtocol.read(new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8))));
        assertThrows(IOException.class,()->WorkerProtocol.read(new ByteArrayInputStream(new byte[WorkerProtocol.MAX_FRAME+1])));
    }
}
