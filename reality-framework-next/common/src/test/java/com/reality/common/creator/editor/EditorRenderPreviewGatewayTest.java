package com.reality.common.creator.editor;

import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.junit.jupiter.api.Assertions.*;

class EditorRenderPreviewGatewayTest {
    @Test void nativePreviewIsAuthenticatedLocalBoundedPut()throws Exception{
        var methods=new ArrayList<String>();
        try(var server=new EditorLoopbackServer(new byte[]{1},(method,body)->{methods.add(method);return CompletableFuture.completedFuture("{}");});var client=HttpClient.newHttpClient()){
            var uri=URI.create(server.uri().toString().split("#")[0]+"api/render-preview");String auth="Bearer "+server.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(uri).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
            assertEquals(403,client.send(HttpRequest.newBuilder(uri).header("Authorization",auth).header("Origin","https://untrusted.invalid").header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(uri).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
            assertEquals(413,client.send(HttpRequest.newBuilder(uri).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofByteArray(new byte[EditorTransfer.MAX_BYTES+1])).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(uri).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.discarding()).statusCode());assertEquals(List.of("PUT_RENDER_PREVIEW"),methods);
        }
    }
}
