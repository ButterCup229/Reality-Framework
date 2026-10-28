package com.reality.neoforge.client.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ClientMediaSettingsTest {
    @TempDir Path directory;

    @Test void defaultsToFullVolumeWithoutCreatingAFile() throws Exception {
        var file=directory.resolve("settings.json");var settings=new ClientMediaSettings();settings.load(file);
        assertEquals(1,settings.volume());settings.save();assertFalse(Files.exists(file));
    }
    @Test void draggingUpdatesMemoryThenSavingSurvivesRestartIncludingMute() throws Exception {
        var file=directory.resolve("config/reality-media.json");var settings=new ClientMediaSettings();settings.load(file);
        for(double value:List.of(.25,.8,0d,1d)){
            String before=Files.exists(file)?Files.readString(file):null;
            settings.setVolume(value);assertEquals(value,settings.volume());
            assertEquals(before,Files.exists(file)?Files.readString(file):null,"dragging must not write each frame");
            settings.save();var reloaded=new ClientMediaSettings();reloaded.load(file);assertEquals(value,reloaded.volume());
        }
        assertFalse(Files.readString(file).contains("player"));assertFalse(Files.readString(file).contains("world"));
    }
    @Test void invalidNumbersCannotChangeTheCurrentVolume() {
        var settings=new ClientMediaSettings();settings.setVolume(.4);
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,-.1,1.1}){
            assertThrows(IllegalArgumentException.class,()->settings.setVolume(invalid));assertEquals(.4,settings.volume());
        }
    }
    @Test void corruptOrFuturePreferencesAreNeverOverwritten() throws Exception {
        var file=directory.resolve("broken.json");
        for(String text:List.of("invalid","null","{\"format\":2,\"volume\":0.5}","{\"format\":1}","{\"format\":1,\"volume\":-1}","{\"format\":1,\"volume\":\"NaN\"}")){
            Files.writeString(file,text);var settings=new ClientMediaSettings();
            assertThrows(java.io.IOException.class,()->settings.load(file));assertFalse(settings.isWritable());
            assertThrows(IllegalStateException.class,()->settings.setVolume(.1));settings.save();assertEquals(text,Files.readString(file));
        }
    }
    @Test void failedSaveRetainsLiveVolumeAndCanBeRetried() throws Exception {
        var file=directory.resolve("blocked.json");var settings=new ClientMediaSettings();settings.load(file);Files.createDirectory(file);
        settings.setVolume(.3);assertThrows(java.io.IOException.class,settings::save);assertEquals(.3,settings.volume());
        Files.delete(file);settings.save();var reloaded=new ClientMediaSettings();reloaded.load(file);assertEquals(.3,reloaded.volume());
    }
    @Test void anotherClientSettingsFileIsUnaffected() throws Exception {
        var a=new ClientMediaSettings();var b=new ClientMediaSettings();a.load(directory.resolve("a.json"));b.load(directory.resolve("b.json"));
        a.setVolume(0);a.save();assertEquals(1,b.volume());assertFalse(Files.exists(directory.resolve("b.json")));
    }
}
