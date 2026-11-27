package com.reality.common.creator.content;

import com.google.gson.*;
import com.reality.common.creator.authoring.*;
import com.reality.common.creator.schema.*;
import com.reality.core.creator.media.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.content.TimedAttributeCompilationTest.currentRoundtripAndOldFormatRejected;

class AudioEffectsCompilationTest {
    @Test void extendedEffectsSurviveRealAuthoringAndPersistentCatalogRoundtrip(){
        for(String kind:List.of("voice","audio","bgm","video"))for(String type:AudioEffectTypes.specs().keySet()){
            var doc=document(kind);var node=ExternalBlockEventTest.node(doc,"effect");
            var chain=new AudioEffectChain(Math.max(2,AudioEffectTypes.requiredVersion(type)),List.of(new AudioEffectChain.Effect(type,Map.of())));
            String field=kind.equals("voice")?"voiceInputEffects":"mediaEffects";
            node.add(field,CreatorJson.JSON.toJsonTree(chain));
            var original=doc.deepCopy();var item=ExternalContentCompiler.compile(doc,"place-test").item();
            var catalog=new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item));
            var saved=CreatorJson.JSON.toJson(catalog);
            var restored=CreatorJson.JSON.fromJson(saved,ItemBlueprintStore.Catalog.class);
            assertEquals(catalog,restored,kind+"/"+type);
            var media=item.placements().values().iterator().next().events().getFirst().program().nodes().getLast().effect().mediaAction();
            assertEquals(chain,kind.equals("voice")?media.voice().inputEffects():media.audioEffects().chain());
            assertEquals(original,doc,"Compilation must not mutate author input");
        }
    }
    static JsonObject document(String kind){
        var doc=TimedAttributeCompilationTest.document();var n=ExternalBlockEventTest.node(doc,"effect");n.addProperty("effect",kind);n.addProperty("target","actor");
        n.addProperty("voiceMode","timed");n.addProperty("voiceDuration",2);
        n.addProperty("mediaResource","reality:media/"+"a".repeat(64)+".rfm");n.addProperty("mediaHash","a".repeat(64));
        n.add(kind.equals("voice")?"voiceInputEffects":"mediaEffects",JsonParser.parseString("{\"version\":1,\"effects\":[{\"type\":\"lowpass\",\"parameters\":{\"cutoffHz\":850}}]}"));
        return doc;
    }
    @Test void allSoundEntriesCompileRoundTripAndKeepAuthorDraftUntouched(){
        for(String kind:List.of("voice","audio","bgm","video","game_sound")){
            var doc=document(kind);var original=doc.deepCopy();var item=ExternalContentCompiler.compile(doc,"place-test").item();
            var block=item.placements().values().iterator().next();var program=block.events().getFirst().program();var media=program.nodes().getLast().effect().mediaAction();
            assertEquals(original,doc);assertTrue(AudioEffectsSchema.item(item));assertEquals(media,CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(media),CanvasMediaAction.class));
            if(kind.equals("voice"))assertEquals(850,media.voice().inputEffects().effects().getFirst().parameters().get("cutoffHz"));
            else if(kind.equals("game_sound")){assertFalse(media.hasResource());assertEquals(2,media.duration());assertEquals(10,media.gameSoundPriority(10).gameSound().priority());}
            else assertEquals(850,media.audioEffects().chain().effects().getFirst().parameters().get("cutoffHz"));
        }
    }
    @Test void oldSerializedMediaKeepsCanonicalIdentityAndNewCapabilitiesAreGated(){
        var doc=document("audio");var n=ExternalBlockEventTest.node(doc,"effect");n.remove("mediaEffects");
        var old=ExternalContentCompiler.compile(doc,"place-test").item();var oldJson=CreatorJson.JSON.toJson(old);assertFalse(oldJson.contains("audioEffects"));assertFalse(oldJson.contains("gameSound"));
        assertEquals(old,CreatorJson.JSON.fromJson(oldJson,com.reality.core.creator.content.ItemBlueprint.class));
        doc=document("game_sound");var item=ExternalContentCompiler.compile(doc,"place-test").item();var block=item.placements().values().iterator().next();
        currentRoundtripAndOldFormatRejected(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)),ItemBlueprintStore.Catalog.class,53);
        currentRoundtripAndOldFormatRejected(new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,ItemDefinitionSnapshotStore.fingerprint(item),item.id(),item),ItemDefinitionSnapshotStore.Entry.class,25);
        var locator=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,item.id(),block.id());
        currentRoundtripAndOldFormatRejected(new BlockInstanceOverrideStore.Entry(BlockInstanceOverrideStore.FORMAT,locator,1,block),BlockInstanceOverrideStore.Entry.class,18);
        currentRoundtripAndOldFormatRejected(ItemAuthoringSourceStore.create(item.id(),doc,"place-test",item,Map.of()),ItemAuthoringSourceStore.Source.class,22);
        currentRoundtripAndOldFormatRejected(BlockAuthoringSourceStore.create(item.id(),doc,"place-test",block,Map.of()),BlockAuthoringSourceStore.Source.class,18);
        var flow=new com.reality.core.creator.rule.ExternalRuleFlow(List.of(new com.reality.core.creator.rule.ExternalRuleFlow.Route(block.events().getFirst().program(),List.of("*"))),Map.of());
        var rule=new com.reality.core.creator.rule.ExternalRule(UUID.randomUUID(),"audio flow",true,"tick",20,"*","event",com.reality.core.creator.content.ItemBlueprint.create(),null,null,0,null,null,flow);
        currentRoundtripAndOldFormatRejected(new com.reality.common.creator.rule.ExternalRuleStore.Catalog(com.reality.common.creator.rule.ExternalRuleStore.FORMAT,1,List.of(rule)),com.reality.common.creator.rule.ExternalRuleStore.Catalog.class,42);
    }
    @Test void entityCatalogInstanceAndSourceEnforceTheirCapabilityVersion(){
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"e","name":"sound","scope":"event","nodes":[
          {"id":"root","type":"object","kind":"entity","props":{"appearance":"minecraft:pig"}},
          {"id":"trigger","type":"trigger","event":"interact","players":{"mode":"user"}},
          {"id":"effect","type":"effect","effect":"voice","target":"actor","voiceMode":"timed","voiceInputEffects":{"version":1,"effects":[]}}],
          "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"effect","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var entity=ExternalContentCompiler.compile(doc,"e").entity();assertTrue(AudioEffectsSchema.entity(entity));
        currentRoundtripAndOldFormatRejected(new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(entity)),EntityBlueprintStore.Catalog.class,27);
        currentRoundtripAndOldFormatRejected(new EntityInstanceOverrideStore.Entry(EntityInstanceOverrideStore.FORMAT,new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id()),1,entity),EntityInstanceOverrideStore.Entry.class,19);
        currentRoundtripAndOldFormatRejected(EntityAuthoringSourceStore.create(entity.id(),doc,"e",entity),EntityAuthoringSourceStore.Source.class,18);
    }
}
