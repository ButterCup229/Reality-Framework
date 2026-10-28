package com.reality.common.script.javascript;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class JavaScriptContractTest {
    @Test void unavailablePhysicalRoleIsExplicitAndCannotReceiveWorkerOutput(){
        var script=JavaScriptProgram.of("self.add('charge',1)");var access=Map.of(JavaScriptRole.SELF,new JavaScriptAccess(Set.of("charge"),Set.of("charge"),Set.of(),Set.of()));
        var call=new JavaScriptInvocation(script,Map.of(),access,Set.of(JavaScriptRole.SELF));
        assertEquals("self",JavaScriptProtocol.request(call).getAsJsonArray("unavailable").get(0).getAsString());
        assertThrows(IllegalArgumentException.class,()->new JavaScriptInvocation(script,Map.of(),access,Set.of(JavaScriptRole.ACTOR)));
        assertThrows(IllegalArgumentException.class,()->new JavaScriptInvocation(script,Map.of(JavaScriptRole.SELF,new JavaScriptSnapshot(Map.of("charge",1d),Set.of("charge"))),access,Set.of(JavaScriptRole.SELF)));
        assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(output(action("grant","charge").replace("actor","self")),call));
    }
    private static JavaScriptInvocation invocation() {
        return new JavaScriptInvocation(JavaScriptProgram.of("actor.add('san', 1)"),
            Map.of(JavaScriptRole.ACTOR,new JavaScriptSnapshot(Map.of("san",20d),Set.of("san","private"))),
            Map.of(JavaScriptRole.ACTOR,new JavaScriptAccess(Set.of("san"),Set.of("san","private","unbound"),Set.of("minecraft:strength"),Set.of("test:bonus"))));
    }
    private static JsonObject output(String actions) {return JsonParser.parseString("{\"ok\":true,\"actions\":["+actions+"]}").getAsJsonObject();}
    private static String action(String effect,String ref) {return "{\"target\":\"actor\",\"effect\":\""+effect+"\",\"ref\":\""+ref+"\",\"value\":1}";}
    private static String status(String effect,String ref,String id) {return "{\"target\":\"actor\",\"effect\":\""+effect+"\",\"ref\":\""+ref+"\",\"value\":1,\"text\":\""+id+"\",\"duration\":20,\"enabled\":true}";}

    @Test void programHashesUtf8AndSupportsUnicode() {
        var program=JavaScriptProgram.of("// 中文 \uD83D\uDE00");
        assertEquals(JavaScriptProgram.hash(program.source().getBytes(StandardCharsets.UTF_8)),program.sha256());
        assertEquals(64,program.sha256().length());
    }
    @Test void programRejectsHashVersionAndMalformedUnicode() {
        assertThrows(IllegalArgumentException.class,()->new JavaScriptProgram(1,JavaScriptProgram.API_VERSION,"a","0".repeat(64)));
        assertThrows(IllegalArgumentException.class,()->new JavaScriptProgram(2,JavaScriptProgram.API_VERSION,"","0".repeat(64)));
        assertThrows(IllegalArgumentException.class,()->JavaScriptProgram.of("\uD800"));
        assertThrows(IllegalArgumentException.class,()->JavaScriptProgram.of("\uDC00"));
        assertThrows(IllegalArgumentException.class,()->JavaScriptProgram.of("x".repeat(16_385)));
    }
    @Test void snapshotAndPermissionsAreDefensiveCopies() {
        var values=new HashMap<>(Map.of("san",5d));var names=new HashSet<>(Set.of("san"));
        var snapshot=new JavaScriptSnapshot(values,names);var access=new JavaScriptAccess(names,names,Set.of(),Set.of());
        values.clear();names.clear();assertEquals(5d,snapshot.values().get("san"));assertTrue(access.write().contains("san"));
        assertThrows(UnsupportedOperationException.class,()->snapshot.values().put("x",0d));
    }
    @Test void nonfiniteAndUnboundSnapshotsAreRejected() {
        assertThrows(IllegalArgumentException.class,()->new JavaScriptSnapshot(Map.of("san",Double.NaN),Set.of("san")));
        assertThrows(IllegalArgumentException.class,()->new JavaScriptSnapshot(Map.of("san",Double.POSITIVE_INFINITY),Set.of("san")));
        assertThrows(IllegalArgumentException.class,()->new JavaScriptSnapshot(Map.of("san",2d),Set.of()));
    }
    @Test void readAndWriteDoNotImplyEachOther() {
        var invocation=invocation();var request=JavaScriptProtocol.request(invocation);
        assertFalse(request.getAsJsonObject("values").getAsJsonObject("actor").has("private"));
        assertTrue(request.getAsJsonObject("bindings").getAsJsonArray("actor").contains(new JsonPrimitive("private")));
        assertEquals(1,JavaScriptProtocol.actions(output(action("set","private")),invocation).size());
    }
    @Test void snapshotRequiresExplicitDisclosurePermission() {
        assertThrows(IllegalArgumentException.class,()->new JavaScriptInvocation(JavaScriptProgram.of(""),Map.of(JavaScriptRole.ACTOR,new JavaScriptSnapshot(Map.of("san",2d),Set.of("san"))),Map.of()));
        assertThrows(IllegalArgumentException.class,()->new JavaScriptInvocation(JavaScriptProgram.of(""),Map.of(JavaScriptRole.ACTOR,new JavaScriptSnapshot(Map.of(),Set.of("secret"))),Map.of()));
    }
    @Test void worldAndSelfCannotReceiveNativeStatuses() {
        for(var role:List.of(JavaScriptRole.WORLD,JavaScriptRole.SELF))assertThrows(IllegalArgumentException.class,()->new JavaScriptInvocation(JavaScriptProgram.of(""),Map.of(),Map.of(role,new JavaScriptAccess(Set.of(),Set.of(),Set.of("minecraft:strength"),Set.of()))));
    }
    @Test void actionRequiresFiniteValueAndValidDuration() {
        assertThrows(IllegalArgumentException.class,()->new JavaScriptAction(JavaScriptRole.ACTOR,JavaScriptAction.Operation.ADD,"san",Double.NaN,"",0));
        assertThrows(IllegalArgumentException.class,()->new JavaScriptAction(JavaScriptRole.ACTOR,JavaScriptAction.Operation.BUFF,"san",1,"test:x",0));
        assertThrows(IllegalArgumentException.class,()->new JavaScriptAction(JavaScriptRole.ACTOR,JavaScriptAction.Operation.STATUS,"",1.5,"minecraft:strength",20));
    }
    @Test void grantMayBindButAddAndSetCannotCreateVariables() {
        assertEquals(1,JavaScriptProtocol.actions(output(action("grant","unbound")),invocation()).size());
        for(String effect:List.of("add","set"))assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(output(action(effect,"unbound")),invocation()));
    }
    @Test void parentRechecksWritePermission() {
        assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(output(action("grant","unauthorized")),invocation()));
    }
    @Test void nativeAndBuffIdsHaveIndependentGrants() {
        assertEquals(1,JavaScriptProtocol.actions(output(status("status","","minecraft:strength")),invocation()).size());
        assertEquals(1,JavaScriptProtocol.actions(output(status("buff","san","test:bonus")),invocation()).size());
        assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(output(status("status","","test:bonus")),invocation()));
        assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(output(status("buff","san","minecraft:strength")),invocation()));
    }
    @Test void parentRejectsUnexpectedFieldsTypesRolesAndFractions() {
        var unknown=output(action("add","san"));unknown.addProperty("extra",true);
        assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(unknown,invocation()));
        for(String action:List.of(action("add","san").replace("\"actor\"","\"other\""),action("add","san").replace(":1}",":\"1\"}"),status("status","","minecraft:strength").replace(":20,",":20.5,")))
            assertThrows(RuntimeException.class,()->JavaScriptProtocol.actions(output(action),invocation()));
    }
    @Test void failedResponseMayNeverSmuggleActions() {
        var failed=JsonParser.parseString("{\"ok\":false,\"error\":\"boom\"}").getAsJsonObject();
        assertTrue(JavaScriptProtocol.actions(failed,invocation()).isEmpty());failed.add("actions",new JsonArray());
        assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(failed,invocation()));
    }
    @Test void actionCapAndWholeBatchValidation() {
        assertEquals(500,JavaScriptProtocol.actions(output(String.join(",",Collections.nCopies(500,action("add","san")))),invocation()).size());
        assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(output(String.join(",",Collections.nCopies(501,action("add","san")))),invocation()));
        assertThrows(IllegalArgumentException.class,()->JavaScriptProtocol.actions(output(action("add","san")+","+action("set","forbidden")),invocation()));
    }
    @Test void framesAreBoundedAndTruncationIsNotAValidResponse() throws Exception {
        assertArrayEquals("ok".getBytes(StandardCharsets.UTF_8),JavaScriptProtocol.readFrame(new ByteArrayInputStream("ok\n".getBytes(StandardCharsets.UTF_8))));
        assertThrows(EOFException.class,()->JavaScriptProtocol.readFrame(new ByteArrayInputStream("partial".getBytes(StandardCharsets.UTF_8))));
        assertThrows(IOException.class,()->JavaScriptProtocol.readFrame(new ByteArrayInputStream(new byte[JavaScriptProtocol.FRAME_BYTES+1])));
    }
    @Test void failureResultsCannotCarryProposals() {
        var proposal=new JavaScriptAction(JavaScriptRole.ACTOR,JavaScriptAction.Operation.ADD,"san",1,"",0);
        assertThrows(IllegalArgumentException.class,()->new JavaScriptResult(1,1,JavaScriptResult.Outcome.TIMEOUT,List.of(proposal),"",0,0));
    }
}
