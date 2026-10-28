package com.reality.common.creator.editor;

import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.junit.jupiter.api.Assertions.*;

class EditorDiagnosticsGatewayTest {
    @Test void localSkinRenderIsAuthenticatedBoundedAndNotAPublishOperation()throws Exception{
        var calls=new ArrayList<String>();
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->{calls.add(method);return CompletableFuture.completedFuture("{}");});var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/skin-preview");String auth="Bearer "+http.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(413,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("x".repeat(2049))).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertTrue(calls.isEmpty());
            assertEquals(200,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(List.of("PUT_SKIN_PREVIEW"),calls);
        }
    }
    @Test void ysmCatalogIsAuthenticatedReadOnlyAndHasNoBody()throws Exception{
        var calls=new ArrayList<String>();
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->{calls.add(method);assertEquals("",body);return CompletableFuture.completedFuture("{\"models\":[]}");});var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/ysm-models");String auth="Bearer "+http.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(api).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).method("GET",HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(200,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(List.of("GET_YSM_MODELS"),calls);
        }
    }
    @Test void recoveryIsSeparateAuthenticatedBoundedPutAndNeverARead()throws Exception{
        var calls=new ArrayList<String>();
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->{calls.add(method);assertEquals("{\"confirm\":true}",body);return CompletableFuture.completedFuture("{}");});var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/recovery");String auth="Bearer "+http.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Origin","https://untrusted.example").header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(415,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(413,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("x".repeat(2049))).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertTrue(calls.isEmpty());
            var result=client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{\"confirm\":true}")).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,result.statusCode());assertEquals(List.of("PUT_RECOVERY"),calls);
        }
    }
    @Test void authenticatedEmptyGetIsTheOnlyDiagnosticsOperation()throws Exception{
        var calls=new ArrayList<String>();
        try(var http=new EditorLoopbackServer(new byte[]{1},(method,body)->{calls.add(method);assertTrue(body.isEmpty());return CompletableFuture.completedFuture("{\"available\":true}");});var client=HttpClient.newHttpClient()){
            var api=URI.create(http.uri().toString().split("#")[0]+"api/diagnostics");String auth="Bearer "+http.uri().getFragment();
            assertEquals(403,client.send(HttpRequest.newBuilder(api).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Origin","https://untrusted.example").GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(405,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(400,client.send(HttpRequest.newBuilder(api).header("Authorization",auth).method("GET",HttpRequest.BodyPublishers.ofString("{\"retry\":true}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            var response=client.send(HttpRequest.newBuilder(api).header("Authorization",auth).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());assertEquals("no-store",response.headers().firstValue("Cache-Control").orElseThrow());assertEquals(List.of("GET_DIAGNOSTICS"),calls);
        }
    }
}
