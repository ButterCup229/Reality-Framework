package com.reality.common.creator.editor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEditorBackupStoreTest {
    @TempDir Path root;
    private JsonObject document(String name) { return JsonParser.parseString("{\"privateContent\":{\"studio\":{\"version\":4,\"canvas\":{\"schemaVersion\":1,\"boards\":[]},\"name\":\""+name+"\"}}}").getAsJsonObject(); }

    @Test void snapshotsAreDistinctPersistentAndDoNotChangeDraftOrRuntime() throws Exception {
        var data = root.resolve("data");
        var drafts = new ExternalEditorDraftStore(data);
        var backups = new ExternalEditorBackupStore(root);
        assertTrue(backups.list().isEmpty());
        drafts.save(0,document("第一份"));
        Path runtime=data.resolve("external-rules.json");Files.writeString(runtime,"runtime sentinel");
        var first=backups.create(drafts.snapshot());
        drafts.save(1,document("第二份"));
        String current=Files.readString(data.resolve(EditorDocumentFormat.FILE_NAME));
        var second=backups.create(drafts.snapshot());assertNotEquals(first.id(),second.id());
        var reopened=new ExternalEditorBackupStore(root);assertEquals(2,reopened.list().size());
        assertTrue(reopened.list().getFirst().createdAt()>=reopened.list().getLast().createdAt());
        assertEquals(document("第一份"),reopened.read(first.id()).state());
        assertEquals(document("第二份"),reopened.read(second.id()).state());
        assertEquals(current,Files.readString(data.resolve(EditorDocumentFormat.FILE_NAME)));
        assertEquals("runtime sentinel",Files.readString(runtime));assertEquals(2,drafts.revision());
        // Restoring is a separate, optimistic draft write, never a backup-store mutation.
        drafts.save(drafts.revision(),reopened.read(first.id()).state());
        assertEquals(document("第一份"),new ExternalEditorDraftStore(data).snapshot().state());
        assertEquals("runtime sentinel",Files.readString(runtime));assertEquals(2,reopened.list().size());
    }
    @Test void rejectsEscapesInvalidAndOversizedDocumentsWithoutWriting() throws Exception {
        var backups=new ExternalEditorBackupStore(root);
        assertThrows(IllegalArgumentException.class,()->backups.create(new ExternalEditorDraftStore.Snapshot(1,0,null)));
        assertThrows(IllegalArgumentException.class,()->backups.create(new ExternalEditorDraftStore.Snapshot(1,1,new JsonObject())));
        assertThrows(IllegalArgumentException.class,()->backups.create(new ExternalEditorDraftStore.Snapshot(1,1,document("x".repeat(ExternalEditorDraftStore.MAX_BYTES)))));
        for(String id:new String[]{"../data/draft","C:\\outside","123","/absolute"})assertThrows(IllegalArgumentException.class,()->backups.read(id));
        assertTrue(backups.list().isEmpty());assertFalse(Files.exists(root.resolve("backups")));
    }
    @Test void corruptBackupIsPreservedAndDoesNotBlockOtherRecords() throws Exception {
        var backups=new ExternalEditorBackupStore(root);
        var first=backups.create(new ExternalEditorDraftStore.Snapshot(1,1,document("保留")));
        var broken=backups.create(new ExternalEditorDraftStore.Snapshot(1,2,document("损坏")));
        var path=root.resolve("backups/editor-drafts/"+broken.id()+".json");Files.writeString(path,"broken");
        assertThrows(java.io.IOException.class,()->backups.read(broken.id()));assertEquals("broken",Files.readString(path));
        assertEquals(2,backups.list().size());assertEquals(document("保留"),backups.read(first.id()).state());
    }
    @Test void backupSubdirectoryCannotBeRedirected() throws Exception {
        var outside=Files.createDirectory(root.resolve("unrelated"));
        try { Files.createSymbolicLink(root.resolve("backups"),outside); }
        catch(Exception unsupported){org.junit.jupiter.api.Assumptions.abort("symlink creation unavailable");}
        assertThrows(java.io.IOException.class,()->new ExternalEditorBackupStore(root));
        try(var files=Files.list(outside)){assertEquals(0,files.count());}
    }
}
