package com.reality.scriptworker;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Intentionally tiny protocol implementation; this artifact has no common/core/Minecraft dependency. */
final class WorkerProtocol {
    static final int VERSION=2, MAX_FRAME=131072;
    static final String API_VERSION="reality-js-1";
    static final Set<String> ROLES=Set.of("actor","target","observer","world","self");
    static void exact(JsonObject object,String... keys){if(!object.keySet().equals(Set.of(keys)))throw new IllegalArgumentException("PROTOCOL_FIELDS");}
    static String string(JsonElement value,int limit){if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString()||value.getAsString().length()>limit)throw new IllegalArgumentException("PROTOCOL_STRING");return value.getAsString();}
    static long integer(JsonObject object,String key){var value=object.get(key);if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber())throw new IllegalArgumentException("PROTOCOL_INTEGER");return value.getAsBigDecimal().longValueExact();}
    static Set<String> ids(JsonElement raw,int limit,boolean namespaced){
        var array=raw.getAsJsonArray();if(array.size()>limit)throw new IllegalArgumentException("AUTHORIZATION_LIMIT");var ids=new HashSet<String>();
        for(var value:array){String id=string(value,128);if(id.isBlank()||(namespaced&&!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))||!ids.add(id))throw new IllegalArgumentException("INVALID_AUTHORIZATION_ID");}return ids;
    }
    static String validate(JsonObject request)throws Exception {
        exact(request,"mode","sourceVersion","apiVersion","source","sourceHash","values","bindings","read","write","nativeStatuses","buffs","unavailable");
        var unavailable=ids(request.get("unavailable"),2,false);if(!Set.of("self","target").containsAll(unavailable))throw new IllegalArgumentException("INVALID_UNAVAILABLE_ROLE");
        if(!Set.of("execute","syntax-check").contains(string(request.get("mode"),16)))throw new IllegalArgumentException("UNKNOWN_EXECUTION_MODE");
        if(integer(request,"sourceVersion")!=1||!API_VERSION.equals(string(request.get("apiVersion"),32)))throw new IllegalArgumentException("UNSUPPORTED_SCRIPT_VERSION");
        String source=string(request.get("source"),16384),hash=string(request.get("sourceHash"),64);
        if(!hash.matches("[0-9a-f]{64}")||!hash.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)))))throw new IllegalArgumentException("SOURCE_HASH_MISMATCH");
        for(String key:List.of("values","bindings","read","write","nativeStatuses","buffs"))if(!request.getAsJsonObject(key).keySet().equals(ROLES))throw new IllegalArgumentException("ROLE_FIELDS");
        int totalValues=0,totalBindings=0;
        for(String role:ROLES){
            var reads=ids(request.getAsJsonObject("read").get(role),512,false);var writes=ids(request.getAsJsonObject("write").get(role),512,false);
            var nativeIds=ids(request.getAsJsonObject("nativeStatuses").get(role),128,true);ids(request.getAsJsonObject("buffs").get(role),128,true);
            if((role.equals("world")||role.equals("self"))&&!nativeIds.isEmpty())throw new IllegalArgumentException("INVALID_NATIVE_ROLE");
            var bindings=ids(request.getAsJsonObject("bindings").get(role),512,false);var authorized=new HashSet<>(reads);authorized.addAll(writes);
            if(!authorized.containsAll(bindings))throw new IllegalArgumentException("UNAUTHORIZED_BINDING");
            var values=request.getAsJsonObject("values").getAsJsonObject(role);if(values.size()>512||!reads.containsAll(values.keySet())||!bindings.containsAll(values.keySet()))throw new IllegalArgumentException("UNAUTHORIZED_SNAPSHOT");
            if(unavailable.contains(role)&&(!values.isEmpty()||!bindings.isEmpty()))throw new IllegalArgumentException("UNAVAILABLE_ROLE_HAS_SNAPSHOT");
            for(var value:values.entrySet()){var v=value.getValue();if(!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isNumber()||!Double.isFinite(v.getAsDouble()))throw new IllegalArgumentException("INVALID_SNAPSHOT_VALUE");}
            totalValues+=values.size();totalBindings+=bindings.size();
        }
        if(totalValues>1024||totalBindings>1024)throw new IllegalArgumentException("SNAPSHOT_LIMIT");return hash;
    }
    static byte[] read(InputStream input)throws IOException {
        var out=new ByteArrayOutputStream();for(int b;(b=input.read())!=-1;){if(b=='\n')return out.toByteArray();if(out.size()>=MAX_FRAME)throw new IOException("FRAME_LIMIT");out.write(b);}
        if(out.size()!=0)throw new EOFException("TRUNCATED_FRAME");return null;
    }
    static JsonObject error(String message){var error=new JsonObject();error.addProperty("ok",false);error.addProperty("error",message.substring(0,Math.min(512,message.length())));return error;}
    static void send(JsonObject frame)throws IOException {byte[] bytes=(frame+"\n").getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_FRAME)throw new IOException("OUTPUT_FRAME_LIMIT");System.out.write(bytes);System.out.flush();}
}
