package com.reality.common.creator.authoring;

import com.google.gson.JsonParser;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalVariableDefinitionsTest {
    private VariableDefinition parse(String fields) {
        return ExternalVariableDefinitions.parse(JsonParser.parseString("{\"variables\":[{\"id\":\"test:x\",\"domain\":\"player\",\"initial\":5"+fields+"}]}").getAsJsonObject()).get("test:x");
    }
    @Test void optionalBoundsProtectGrantSetAddWithoutHardCodedLimits() {
        var both=parse(",\"min\":0,\"max\":10");
        assertTrue(both.minimumEnabled());assertTrue(both.maximumEnabled());
        assertEquals(0,both.set(-20));assertEquals(10,both.add(8,20));assertEquals(5,both.set(Double.NaN));
        var min=parse(",\"min\":0");assertFalse(min.maximumEnabled());assertEquals(1e100,min.set(1e100));
        var max=parse(",\"max\":10");assertFalse(max.minimumEnabled());assertEquals(-1e100,max.set(-1e100));
        var none=parse(",\"min\":null,\"max\":null");assertFalse(none.minimumEnabled());assertFalse(none.maximumEnabled());
        assertFalse(parse("").maximumEnabled());
    }
    @Test void invalidRangesAndDefaultsCannotBePublished() {
        for(String fields:new String[]{",\"min\":5,\"max\":5",",\"min\":20,\"max\":10",",\"min\":6",",\"max\":4",",\"min\":\"0\"",",\"max\":true",",\"min\":1e999"})
            assertThrows(IllegalArgumentException.class,()->parse(fields),fields);
    }
    @Test void physicalObjectCompilationPreservesBothBoundFlags() {
        var entity=ExternalEntityCompilerTest.document();
        var ev=entity.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(1).getAsJsonObject();
        ev.addProperty("min",0);ev.addProperty("max",4);
        var ed=ExternalContentCompiler.compile(entity,"entity-content").definitions().stream().filter(d->d.domain()==VariableDomain.ENTITY).findFirst().orElseThrow();
        assertTrue(ed.minimumEnabled());assertTrue(ed.maximumEnabled());assertEquals(4,ed.set(100));
        var block=ExternalPlacementCompilerTest.document();
        var bv=block.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(0).getAsJsonObject();
        bv.addProperty("min",0);bv.addProperty("max",20);
        var bd=ExternalContentCompiler.compile(block,"place-test").definitions().getFirst();
        assertEquals(VariableDomain.BLOCK,bd.domain());assertTrue(bd.minimumEnabled());assertTrue(bd.maximumEnabled());assertEquals(20,bd.add(10,30));
    }
}
