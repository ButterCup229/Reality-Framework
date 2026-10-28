package com.reality.common.placedobject;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.realityitem.RealityItemId;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure Java JSON persistence store for placed reality objects in `<world>/reality/data/placed_objects.json`.
 */
public class PlacedRealityObjectStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    @FunctionalInterface interface FileReplacement { void move(Path temporary,Path target,java.nio.file.CopyOption... options)throws IOException; }
    private final Path storageFile;
    private final FileReplacement replacement;
    private final Map<String, PlacedRealityObject> placedObjects = new ConcurrentHashMap<>();

    public PlacedRealityObjectStore(Path storageFile) {
        this(storageFile,Files::move);
    }
    PlacedRealityObjectStore(Path storageFile,FileReplacement replacement) {
        this.storageFile = Objects.requireNonNull(storageFile, "storageFile must not be null").toAbsolutePath().normalize();
        this.replacement = Objects.requireNonNull(replacement);
    }

    public Path getStorageFile() {
        return storageFile;
    }

    public synchronized void load() throws IOException {
        Map<String, PlacedRealityObject> loaded = new java.util.HashMap<>();
        if (!Files.exists(storageFile)) {
            placedObjects.clear();
            return;
        }

        try (BufferedReader reader = Files.newBufferedReader(storageFile, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(reader);
            if (!root.isJsonObject()) {
                throw new IOException("Invalid placed object root");
            }
            JsonObject obj = root.getAsJsonObject();
            if (!obj.has("placed_objects") || !obj.get("placed_objects").isJsonArray()) throw new IOException("Missing placed_objects array");
            if (obj.has("version") && obj.get("version").getAsInt() != 1) throw new IOException("Unsupported placed object version");
            if (obj.has("placed_objects") && obj.get("placed_objects").isJsonArray()) {
                JsonArray arr = obj.getAsJsonArray("placed_objects");
                for (JsonElement elem : arr) {
                    if (elem.isJsonObject()) {
                        PlacedRealityObject placed = deserializeObject(elem.getAsJsonObject());
                        if (placed != null) {
                            if (loaded.put(placed.key(), placed) != null) throw new IOException("Duplicate placed object position");
                        }
                    } else throw new IOException("Invalid placed object entry");
                }
            }
        } catch (RuntimeException error) { throw new IOException("Cannot read placed object data; original retained",error); }
        placedObjects.clear(); placedObjects.putAll(loaded);
    }

    public synchronized void save() throws IOException {
        if (storageFile.getParent() != null) {
            Files.createDirectories(storageFile.getParent());
        }

        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonArray arr = new JsonArray();
        for (PlacedRealityObject placed : placedObjects.values()) {
            arr.add(serializeObject(placed));
        }
        root.add("placed_objects", arr);

        Path tempFile = Files.createTempFile(storageFile.getParent(),storageFile.getFileName()+"-",".tmp");
        IOException failure=null;
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) { GSON.toJson(root, writer); }
            try { replacePrepared(tempFile,true); }
            catch (java.nio.file.AtomicMoveNotSupportedException unsupported) { replacePrepared(tempFile,false); }
        } catch(IOException error){failure=error;throw error;}
        finally{try{Files.deleteIfExists(tempFile);}catch(IOException cleanup){if(failure!=null)failure.addSuppressed(cleanup);else throw cleanup;}}
    }

    /** Retry only this prepared rename. Never replay object mutation or use a
     * non-atomic overwrite to bypass a Windows lock; persistent failure keeps the old file. */
    private void replacePrepared(Path temporary,boolean atomic)throws IOException{
        java.nio.file.CopyOption[] options=atomic?new java.nio.file.CopyOption[]{StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE}:new java.nio.file.CopyOption[]{StandardCopyOption.REPLACE_EXISTING};
        for(int attempt=0;;attempt++)try{replacement.move(temporary,storageFile,options);return;}
        catch(java.nio.file.AccessDeniedException denied){
            if(attempt>=3||!Files.isRegularFile(temporary,java.nio.file.LinkOption.NOFOLLOW_LINKS))throw denied;
            if(!Thread.currentThread().isInterrupted())java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2L<<attempt));
            if(Thread.currentThread().isInterrupted()){var interrupted=new java.io.InterruptedIOException("放置对象保存重试已中断");interrupted.initCause(denied);throw interrupted;}
        }
    }

    public void put(PlacedRealityObject object) {
        Objects.requireNonNull(object, "object must not be null");
        placedObjects.put(object.key(), object);
    }

    public PlacedRealityObject remove(String dimension, int x, int y, int z) {
        return placedObjects.remove(PlacedRealityObject.toKey(dimension, x, y, z));
    }

    public PlacedRealityObject get(String dimension, int x, int y, int z) {
        return placedObjects.get(PlacedRealityObject.toKey(dimension, x, y, z));
    }

    public Collection<PlacedRealityObject> all() {
        return Collections.unmodifiableCollection(placedObjects.values());
    }

    public int size() {
        return placedObjects.size();
    }

    private JsonObject serializeObject(PlacedRealityObject placed) {
        JsonObject json = new JsonObject();
        json.addProperty("dimension", placed.dimension());
        json.addProperty("x", placed.x());
        json.addProperty("y", placed.y());
        json.addProperty("z", placed.z());
        json.addProperty("item_id", placed.itemId().asString());
        json.addProperty("placed_by", placed.placedBy().toString());
        json.addProperty("placed_game_time", placed.placedGameTime());
        json.addProperty("instance_data", placed.instanceData());
        return json;
    }

    private PlacedRealityObject deserializeObject(JsonObject json) {
        try {
            String dimension = json.get("dimension").getAsString();
            int x = json.get("x").getAsInt();
            int y = json.get("y").getAsInt();
            int z = json.get("z").getAsInt();
            RealityItemId itemId = RealityItemId.parse(json.get("item_id").getAsString());
            UUID placedBy = UUID.fromString(json.get("placed_by").getAsString());
            long placedGameTime = json.has("placed_game_time") ? json.get("placed_game_time").getAsLong() : 0L;
            String instanceData = json.has("instance_data") ? json.get("instance_data").getAsString() : "";
            return new PlacedRealityObject(dimension, x, y, z, itemId, placedBy, placedGameTime, instanceData);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid placed object", e);
        }
    }

    public synchronized void putAndSave(PlacedRealityObject object) throws IOException {
        var before = placedObjects.put(object.key(),object);
        try { save(); } catch (IOException | RuntimeException error) {
            if (before == null) placedObjects.remove(object.key()); else placedObjects.put(object.key(),before);
            throw error;
        }
    }
    public synchronized PlacedRealityObject removeAndSave(String dimension,int x,int y,int z) throws IOException {
        var before = remove(dimension,x,y,z);
        if (before == null) return null;
        try { save(); } catch (IOException | RuntimeException error) { placedObjects.put(before.key(),before); throw error; }
        return before;
    }
}
