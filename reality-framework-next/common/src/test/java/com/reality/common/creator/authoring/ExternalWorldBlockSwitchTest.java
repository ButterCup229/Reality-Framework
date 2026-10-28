package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.core.creator.content.BlockResolutionCache;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Reproduces the authored placement and +/- world-value controllers from the reported graph. */
class ExternalWorldBlockSwitchTest {
    static JsonObject document() {
        return JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[
              {"id":"switchqa:rebirth","name":"重生次数","domain":"world","initial":0}
            ],"canvas":{"boards":[{"id":"concrete","name":"白色混凝土","values":{},"nodes":[
              {"id":"held","type":"object","kind":"item","props":{"appearance":"minecraft:white_concrete"}},
              {"id":"place","type":"function","ability":"place","parentId":"held","enabled":true,"params":{}},
              {"id":"block","type":"object","kind":"block","props":{"appearance":"minecraft:white_concrete"}},
              {"id":"check","type":"check","mode":"all","priority":10,"conditions":[
                {"source":"world","ref":"switchqa:rebirth","op":">=","right":"number","value":1}
              ]},
              {"id":"dirt","type":"object","kind":"block","props":{"appearance":"minecraft:dirt"}},
              {"id":"empty","type":"check","mode":"all","priority":20,"conditions":[],"draftChildren":[{"id":"blank"}]},
              {"id":"model","type":"function","ability":"model","parentId":"block","enabled":true,"params":{"inventory":"","held":"$inherit","ground":"$inherit"}},
              {"id":"texture","type":"function","ability":"texture","parentId":"dirt","enabled":true,"params":{"inventory":"","held":"$inherit","ground":"$inherit"}}
            ],"edges":[
              {"from":"held","to":"place","port":"next","mount":true},
              {"from":"place","to":"block","port":"next"},
              {"from":"block","to":"check","port":"next"},
              {"from":"check","to":"dirt","port":"yes"},
              {"from":"block","to":"empty","port":"next"},
              {"from":"block","to":"model","port":"next","mount":true},
              {"from":"dirt","to":"texture","port":"next","mount":true}
            ]},{"id":"controller","name":"重生次数切换","values":{},"nodes":[
              {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:dirt"}},
              {"id":"right","type":"function","ability":"use","parentId":"root","enabled":true,"params":{}},
              {"id":"shift","type":"function","ability":"sneak_use","parentId":"root","enabled":true,"params":{}},
              {"id":"add","type":"effect","effect":"add","target":"world","ref":"switchqa:rebirth","value":1},
              {"id":"subtract","type":"effect","effect":"add","target":"world","ref":"switchqa:rebirth","value":-1}
            ],"edges":[
              {"from":"root","to":"right","port":"next","mount":true},
              {"from":"root","to":"shift","port":"next","mount":true},
              {"from":"right","to":"add","port":"next"},
              {"from":"shift","to":"subtract","port":"next"}
            ]}]}}}}
            """).getAsJsonObject();
    }

    private record Context(double value) implements StudioDataInput.Context {
        public boolean available(VariableDomain domain) { return domain == VariableDomain.WORLD; }
        public OptionalDouble variable(VariableDomain domain, VariableId id) {
            return domain == VariableDomain.WORLD && id.toString().equals("switchqa:rebirth")
                    ? OptionalDouble.of(value) : OptionalDouble.empty();
        }
        public OptionalDouble builtin(VariableDomain domain, String key) { return OptionalDouble.empty(); }
    }

    @Test void worldOnlyPlacementReferenceSurvivesPublicationAndChangesCachedExistingBlock() {
        var document = document(); var before = document.deepCopy();
        var item = ExternalContentCompiler.compile(document, "concrete").item();
        assertEquals(before, document, "compilation must not rewrite the author's graph");
        assertTrue(item.visualReferences().contains(StudioDataInput.variable(VariableDomain.WORLD, "switchqa:rebirth")));
        var wire = com.reality.common.creator.schema.CreatorJson.JSON.toJson(ItemDefinitionProjection.create(item));
        var publicItem = com.reality.common.creator.schema.CreatorJson.JSON.fromJson(wire, ItemBlueprint.class);
        var flow = publicItem.placements().values().iterator().next();
        var cache = new BlockResolutionCache(4, 4);
        for (double value : new double[]{0, 1, 2, 1, 0, 1, 0}) {
            String expected = value >= 1 ? "minecraft:dirt" : "minecraft:white_concrete";
            assertEquals(expected, flow.canvas().resolve("", "", new Context(value)).appearance());
            assertEquals(expected, cache.resolve(flow, new Context(value)).appearance());
        }
        assertEquals(3, cache.evaluations());
        assertEquals(4, cache.hits());
    }

    @Test void rightAndShiftRightHaveSeparateWorldOutputs() {
        var item = ExternalContentCompiler.compile(document(), "controller").item();
        var context = new Context(0);
        var plus = item.events().stream().filter(e -> e.accepts(EventType.ON_USE_COMPLETE)).flatMap(e -> e.evaluate(context).stream()).toList();
        var minus = item.events().stream().filter(e -> e.accepts(EventType.ON_SNEAK_USE)).flatMap(e -> e.evaluate(context).stream()).toList();
        assertEquals(1, plus.size()); assertEquals(1, minus.size());
        assertEquals(1, plus.getFirst().value()); assertEquals(-1, minus.getFirst().value());
        assertEquals(VariableDomain.WORLD, plus.getFirst().target());
        assertEquals("switchqa:rebirth", plus.getFirst().variable());
        assertEquals(plus.getFirst().variable(), minus.getFirst().variable());
    }
}
