package com.reality.common.creator.authoring;

import com.reality.common.creator.editor.EditorDocumentFormat;
import com.reality.common.creator.editor.EditorLoopbackServer;
import com.reality.common.creator.editor.EditorTransfer;
import com.reality.common.creator.editor.ExternalEditorDraftStore;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEditorTest {
    @TempDir Path data;
    private JsonObject document(String name){return JsonParser.parseString("{\"privateContent\":{\"studio\":{\"version\":4,\"canvas\":{\"schemaVersion\":1,\"boards\":[]},\"name\":\""+name+"\"}}}").getAsJsonObject();}
    @Test void backupsRequireAuthenticatedSmallPutAndSeparateGateway() throws Exception {
        var methods=new ArrayList<String>();
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->{methods.add(method);return CompletableFuture.completedFuture("{}");});var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/backups");String auth="Bearer "+http.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Origin","https://untrusted.example").header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(413,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("x".repeat(2049))).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{\"operation\":\"list\"}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(List.of("PUT_BACKUPS"),methods);
        }
    }
    @Test void savesReloadsAndConflictsWithoutOverwriting() throws Exception {
        var store=new ExternalEditorDraftStore(data);assertNull(store.snapshot().state());
        store.save(0,document("第一份"));
        var bytes=Files.readString(data.resolve(EditorDocumentFormat.FILE_NAME));
        assertThrows(IllegalStateException.class,()->store.save(0,document("旧页面")));
        assertEquals(bytes,Files.readString(data.resolve(EditorDocumentFormat.FILE_NAME)));
        var reloaded=new ExternalEditorDraftStore(data);assertEquals(1,reloaded.snapshot().revision());
        assertEquals(document("第一份"),reloaded.snapshot().state());
        var exposed=reloaded.snapshot().state();exposed.remove("privateContent");
        assertEquals(document("第一份"),reloaded.snapshot().state());
    }
    @Test void corruptAndInvalidDataNeverReplaceExistingFile() throws Exception {
        var store=new ExternalEditorDraftStore(data);store.save(0,document("保留"));
        assertThrows(IllegalArgumentException.class,()->store.save(1,new JsonObject()));
        assertThrows(IllegalArgumentException.class,()->store.save(1,document("x".repeat(ExternalEditorDraftStore.MAX_BYTES))));
        assertEquals(1,store.snapshot().revision());
        Files.writeString(data.resolve(EditorDocumentFormat.FILE_NAME),"broken");
        assertThrows(java.io.IOException.class,()->new ExternalEditorDraftStore(data));
        assertEquals("broken",Files.readString(data.resolve(EditorDocumentFormat.FILE_NAME)));
    }
    @Test void freshNamespacePreservesOldDraftAndRejectsOldUploads() throws Exception {
        var old = data.resolve("external-editor-draft.json");
        Files.writeString(old, "original historical draft");
        var store = new ExternalEditorDraftStore(data);
        assertNull(store.snapshot().state());
        store.save(0, document("新格式"));
        for (var version : List.of(new JsonPrimitive(3), new JsonPrimitive(4.5), new JsonPrimitive("4"))) {
            var invalid = document("不可覆盖");
            invalid.getAsJsonObject("privateContent").getAsJsonObject("studio").add("version", version);
            assertThrows(IllegalArgumentException.class, () -> store.save(1, invalid));
        }
        var invalid = document("旧画板");
        invalid.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").remove("schemaVersion");
        assertThrows(IllegalArgumentException.class, () -> store.save(1, invalid));
        assertEquals(1, new ExternalEditorDraftStore(data).revision());
        assertEquals("original historical draft", Files.readString(old));
    }
    @Test void largeUnicodeTransferAndBoundaries() {
        byte[] bytes="草稿😀".repeat(10000).getBytes(StandardCharsets.UTF_8);
        var parts=EditorTransfer.split(bytes);UUID id=UUID.randomUUID();
        var transfer=new EditorTransfer(id,5,parts.size(),0);Optional<byte[]> result=Optional.empty();
        for(int i=0;i<parts.size();i++)result=transfer.accept(id,5,i,parts.size(),parts.get(i),100);
        assertArrayEquals(bytes,result.orElseThrow());
        assertThrows(IllegalArgumentException.class,()->EditorTransfer.split(new byte[EditorTransfer.MAX_BYTES+1]));
        assertThrows(IllegalArgumentException.class,()->new EditorTransfer(id,0,EditorTransfer.MAX_PARTS+1,0));
    }
    @Test void missingReplayedMixedAndExpiredChunksAreRejected() {
        UUID id=UUID.randomUUID();var a=new EditorTransfer(id,1,2,0);
        assertThrows(IllegalStateException.class,()->a.accept(id,1,1,2,new byte[]{1},0));
        a.accept(id,1,0,2,new byte[]{1},0);
        assertThrows(IllegalStateException.class,()->a.accept(id,1,0,2,new byte[]{1},0));
        assertThrows(IllegalStateException.class,()->a.accept(UUID.randomUUID(),1,1,2,new byte[]{1},0));
        assertThrows(IllegalStateException.class,()->a.accept(id,2,1,2,new byte[]{1},0));
        assertThrows(IllegalStateException.class,()->a.accept(id,1,1,2,new byte[]{1},30001));
    }
    @Test void loopbackRequiresSecretOriginAndBoundedBody() throws Exception {
        AtomicInteger calls=new AtomicInteger();
        try(var http=new EditorLoopbackServer("editor".getBytes(StandardCharsets.UTF_8),(method,body)->{calls.incrementAndGet();return CompletableFuture.completedFuture("{}");});var client=HttpClient.newHttpClient()){
            var base=URI.create(http.uri().toString().split("#")[0]);var api=base.resolve("api/state");
            String auth="Bearer "+http.uri().getFragment();
            assertEquals(200,client.send(HttpRequest.newBuilder(base).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,client.send(HttpRequest.newBuilder(api).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Origin","https://untrusted.example").GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(415,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(413,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofByteArray(new byte[EditorTransfer.MAX_BYTES+1])).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(1,calls.get());
        }
    }
    @Test void gatewayFailureIsNotReportedAsSuccessfulSave() throws Exception {
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->CompletableFuture.failedFuture(new IllegalStateException("没有创作权限")));var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/state");
            var response=client.send(HttpRequest.newBuilder(api).header("Authorization","Bearer "+http.uri().getFragment()).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(409,response.statusCode());assertTrue(response.body().contains("没有创作权限"));
        }
    }
    @Test void deliveryRequiresAuthenticatedPutAndUsesSeparateGatewayOperation() throws Exception {
        var methods=new ArrayList<String>();
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->{methods.add(method);return CompletableFuture.completedFuture("{}");});var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/give");String auth="Bearer "+http.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(List.of("PUT_GIVE"),methods);
            var variableApi=api.resolve("variables");
            assertEquals(403,client.send(HttpRequest.newBuilder(variableApi).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(variableApi).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(variableApi).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(List.of("PUT_GIVE","PUT_VARIABLES"),methods);
        }
    }
    @Test void publicationUsesItsOwnAuthenticatedPutEndpoint() throws Exception {
        var methods=new ArrayList<String>();
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->{methods.add(method);return CompletableFuture.completedFuture("{}");});var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/publish");String auth="Bearer "+http.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Origin","https://untrusted.example").header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(415,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(List.of("PUT_PUBLISH"),methods);
        }
    }
    @Test void instanceOperationsUseAuthenticatedPutAndCannotUseForeignOrigin()throws Exception{
        var methods=new ArrayList<String>();
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->{methods.add(method);return CompletableFuture.completedFuture("{}");});var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/instance");String auth="Bearer "+http.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Origin","https://untrusted.example").header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{\"operation\":\"read\"}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(List.of("PUT_INSTANCE"),methods);
        }
    }
}
