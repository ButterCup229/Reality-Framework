import com.google.gson.*;
import com.google.gson.stream.*;
import java.nio.file.*;

/** Read-only metadata extraction; skips all cell maps without materializing them. */
class InspectBuildingMetadata {
    public static void main(String[] args) throws Exception {
        for (String arg : args) try (var reader = new JsonReader(Files.newBufferedReader(Path.of(arg)))) {
            var out = new JsonObject();out.addProperty("file", Path.of(arg).getFileName().toString());
            reader.beginObject();while(reader.hasNext()) {
                String key = reader.nextName();
                if(key.equals("draft")||key.equals("published")) {
                    if(reader.peek()==JsonToken.NULL){reader.nextNull();out.add(key,JsonNull.INSTANCE);continue;}
                    reader.beginObject();while(reader.hasNext()) {
                        if(reader.nextName().equals("config"))out.add(key,JsonParser.parseReader(reader));else reader.skipValue();
                    }reader.endObject();
                } else if(key.equals("enabled")||key.equals("revision"))out.add(key,JsonParser.parseReader(reader));else reader.skipValue();
            }reader.endObject();System.out.println(out);
        }
    }
}
