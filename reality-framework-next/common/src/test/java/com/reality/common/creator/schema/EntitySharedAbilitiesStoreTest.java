package com.reality.common.creator.schema;
import com.reality.common.creator.assets.AssetPayloads;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.EntityInstanceOverrideStore;

import com.google.gson.*;
import com.reality.core.creator.content.EntityBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntitySharedAbilitiesStoreTest {
    @TempDir Path data;
    private static JsonObject document(String ability) {
        var doc=ExternalEntityCompilerTest.document();if(ability==null)return doc;
        var board=ExternalEntityCompilerTest.board(doc);var function=new JsonObject();
        function.addProperty("id","shared");function.addProperty("type","function");function.addProperty("parentId","root");function.addProperty("ability",ability);function.add("params",new JsonObject());
        board.getAsJsonArray("nodes").add(function);board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"shared\",\"port\":\"next\",\"mount\":true}"));return doc;
    }
    private static EntityBlueprint definition(JsonObject document){return ExternalContentCompiler.compile(document,"entity-content").entity();}
    private static EntityAuthoringSourceStore.Source source(JsonObject document,EntityBlueprint definition){return EntityAuthoringSourceStore.create(definition.id(),document,"entity-content",definition);}
    private static Path sourceFile(Path directory,EntityAuthoringSourceStore.Source source){return directory.resolve("entity-author-sources").resolve(source.template()+"-"+source.hash()+".json");}
    private static Path overrideFile(Path directory,EntityInstanceOverrideStore.Locator locator){return directory.resolve("entity-instance-overrides").resolve(locator.instance()+".json");}
    private static void write(Path file,String value)throws IOException {Files.createDirectories(file.getParent());Files.writeString(file,value,StandardCharsets.UTF_8);}
    private static JsonElement sorted(JsonElement value){
        if(value.isJsonObject()){var result=new JsonObject();new TreeSet<>(value.getAsJsonObject().keySet()).forEach(k->result.add(k,sorted(value.getAsJsonObject().get(k))));return result;}
        if(value.isJsonArray()){var result=new JsonArray();value.getAsJsonArray().forEach(v->result.add(sorted(v)));return result;}return value.deepCopy();
    }

    @Test void currentFormatsRoundTripActualCatalogOverrideAndAuthorSource()throws Exception{
        for(String ability:List.of("entity_ai","entity_attributes")){
            var directory=data.resolve(ability);var doc=document(ability);var entity=definition(doc);var row=source(doc,entity);
            var library=new EntityBlueprintStore(directory);library.save(entity,null);assertEquals(EntityBlueprintStore.FORMAT,new EntityBlueprintStore(directory).catalog().format());assertEquals(entity,new EntityBlueprintStore(directory).find(entity.id()).orElseThrow());
            var target=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());var saved=new EntityInstanceOverrideStore(directory).replace(target,0,entity);assertEquals(EntityInstanceOverrideStore.FORMAT,saved.format());assertEquals(saved,new EntityInstanceOverrideStore(directory).find(target).orElseThrow());
            new EntityAuthoringSourceStore(directory).save(row);assertEquals(16,row.format());assertEquals(row,new EntityAuthoringSourceStore(directory).find(row.template(),row.hash()).orElseThrow());
        }
    }

    @Test void allThreeStoresRejectSmuggledNewAbilitiesInOldFormatsWithoutChangingBytes()throws Exception{
        for(String ability:List.of("entity_ai","entity_attributes")){
            var directory=data.resolve(ability);var doc=document(ability);var entity=definition(doc);var row=source(doc,entity);var target=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());
            assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(23,List.of(entity)));
            assertThrows(IllegalArgumentException.class,()->new EntityInstanceOverrideStore.Entry(15,target,1,entity));
            assertThrows(IllegalArgumentException.class,()->new EntityAuthoringSourceStore.Source(15,row.template(),row.hash(),row.board(),row.document(),row.textures()));
            var catalog=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new EntityBlueprintStore.Catalog(24,List.of(entity))).getAsJsonObject();catalog.addProperty("format",23);var catalogFile=directory.resolve("creator-entities.json");write(catalogFile,catalog.toString());
            assertThrows(IOException.class,()->new EntityBlueprintStore(directory));assertEquals(catalog.toString(),Files.readString(catalogFile));
            var override=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new EntityInstanceOverrideStore.Entry(16,target,1,entity)).getAsJsonObject();override.addProperty("format",15);var overrideFile=overrideFile(directory,target);write(overrideFile,override.toString());
            assertThrows(IOException.class,()->new EntityInstanceOverrideStore(directory));assertEquals(override.toString(),Files.readString(overrideFile));
            var author=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(row).getAsJsonObject();author.addProperty("format",15);var authorFile=sourceFile(directory,row);write(authorFile,author.toString());
            assertThrows(IOException.class,()->new EntityAuthoringSourceStore(directory));assertEquals(author.toString(),Files.readString(authorFile));
            try(var files=Files.walk(directory)){assertEquals(3,files.filter(Files::isRegularFile).count(),"failed read adds no recovery, migration or backup files");}
        }
    }

    @Test void oldMissingFieldKeepsCanonicalHashAndEveryStoreReadOnly()throws Exception{
        var doc=document(null);var entity=definition(doc);var legacyJson=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(entity).getAsJsonObject();assertFalse(legacyJson.has("sharedAbilities"));
        String oldCanonicalHash=AssetPayloads.sha256(sorted(legacyJson).toString().getBytes(StandardCharsets.UTF_8));
        var decoded=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(legacyJson,EntityBlueprint.class);assertNull(decoded.sharedAbilities());assertEquals(oldCanonicalHash,EntityAuthoringSourceStore.fingerprint(decoded));assertEquals(legacyJson,com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(decoded));
        var current=source(doc,entity);var oldSource=new EntityAuthoringSourceStore.Source(15,current.template(),oldCanonicalHash,current.board(),current.document(),current.textures());
        var locator=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());var oldEntry=new EntityInstanceOverrideStore.Entry(15,locator,1,entity);
        var catalogFile=data.resolve("creator-entities.json");var sourceFile=sourceFile(data,oldSource);var overrideFile=overrideFile(data,locator);
        String catalogBytes="\n "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(new EntityBlueprintStore.Catalog(23,List.of(entity)))+"\r\n",sourceBytes="\n "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(oldSource)+"\r\n",overrideBytes="\n "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(oldEntry)+"\r\n";
        write(catalogFile,catalogBytes);write(sourceFile,sourceBytes);write(overrideFile,overrideBytes);
        assertEquals(entity,new EntityBlueprintStore(data).find(entity.id()).orElseThrow());assertEquals(oldSource,new EntityAuthoringSourceStore(data).find(entity.id(),oldCanonicalHash).orElseThrow());assertEquals(oldEntry,new EntityInstanceOverrideStore(data).find(locator).orElseThrow());
        assertEquals(catalogBytes,Files.readString(catalogFile));assertEquals(sourceBytes,Files.readString(sourceFile));assertEquals(overrideBytes,Files.readString(overrideFile));
        try(var files=Files.walk(data)){assertEquals(3,files.filter(Files::isRegularFile).count());}
    }

    @Test void firstExplicitUpgradePreservesExactLegacyBackupAndInheritanceTombstones()throws Exception{
        var old=definition(document(null));var oldSourceCurrent=source(document(null),old);var oldSource=new EntityAuthoringSourceStore.Source(15,old.id(),oldSourceCurrent.hash(),oldSourceCurrent.board(),oldSourceCurrent.document(),oldSourceCurrent.textures());
        var locator=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),old.id());var oldEntry=new EntityInstanceOverrideStore.Entry(15,locator,3,null);
        var catalogFile=data.resolve("creator-entities.json");var authorFile=sourceFile(data,oldSource);var overrideFile=overrideFile(data,locator);
        String catalogBytes=" "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(new EntityBlueprintStore.Catalog(23,List.of(old))),authorBytes=" "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(oldSource),overrideBytes=" "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(oldEntry);
        write(catalogFile,catalogBytes);write(authorFile,authorBytes);write(overrideFile,overrideBytes);
        var upgraded=definition(document("entity_ai"));new EntityBlueprintStore(data).save(upgraded,old);new EntityAuthoringSourceStore(data).save(oldSource);var stored=new EntityInstanceOverrideStore(data).replace(locator,3,upgraded);
        assertEquals(4,stored.revision());assertEquals(EntityInstanceOverrideStore.FORMAT,stored.format());assertEquals(upgraded,stored.definition());
        assertEquals(EntityBlueprintStore.FORMAT,new EntityBlueprintStore(data).catalog().format());var refreshed=new EntityAuthoringSourceStore(data).find(old.id(),oldSource.hash()).orElseThrow();assertEquals(16,refreshed.format());assertEquals(oldSource.hash(),refreshed.hash());
        for(var expected:Map.of(data,catalogBytes,authorFile.getParent(),authorBytes,overrideFile.getParent(),overrideBytes).entrySet())try(var files=Files.list(expected.getKey())){
            var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(expected.getValue(),Files.readString(backups.getFirst()));
        }
        assertThrows(IllegalStateException.class,()->new EntityInstanceOverrideStore(data).replace(locator,3,null));
    }

    @Test void entityStatusPresentationAndMediaControlsAlsoRequireTheNewEnvelopes()throws Exception{
        for(String feature:List.of("status","media_control")){
            var doc=ExternalEntityCompilerTest.eventDocument("interact","{\"mode\":\"user\"}","actor","status");
            var effect=ExternalEntityCompilerTest.board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals("effect")).findFirst().orElseThrow();
            if(feature.equals("status"))effect.add("presentation",JsonParser.parseString("{\"visible\":true,\"name\":\"接触加速\",\"description\":\"与生物互动后显示\",\"icon\":\"item:minecraft:feather\"}"));
            else{effect.addProperty("effect","media_control");effect.addProperty("mediaMode","pause");effect.addProperty("mediaChannel","bgm");}
            var entity=definition(doc);assertNull(entity.sharedAbilities());assertTrue(GameplayPresentationSchema.has(entity));var row=source(doc,entity);var locator=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());
            assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(23,List.of(entity)));assertThrows(IllegalArgumentException.class,()->new EntityInstanceOverrideStore.Entry(15,locator,1,entity));assertThrows(IllegalArgumentException.class,()->new EntityAuthoringSourceStore.Source(15,row.template(),row.hash(),row.board(),row.document(),row.textures()));
            var directory=data.resolve(feature);new EntityBlueprintStore(directory).save(entity,null);assertEquals(entity,new EntityBlueprintStore(directory).find(entity.id()).orElseThrow());new EntityInstanceOverrideStore(directory).replace(locator,0,entity);assertEquals(entity,new EntityInstanceOverrideStore(directory).find(locator).orElseThrow().definition());new EntityAuthoringSourceStore(directory).save(row);assertEquals(row,new EntityAuthoringSourceStore(directory).find(row.template(),row.hash()).orElseThrow());
            var catalog=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new EntityBlueprintStore.Catalog(24,List.of(entity))).getAsJsonObject();catalog.addProperty("format",23);var file=directory.resolve("creator-entities.json");write(file,catalog.toString());assertThrows(IOException.class,()->new EntityBlueprintStore(directory));assertEquals(catalog.toString(),Files.readString(file));
        }
    }
}
