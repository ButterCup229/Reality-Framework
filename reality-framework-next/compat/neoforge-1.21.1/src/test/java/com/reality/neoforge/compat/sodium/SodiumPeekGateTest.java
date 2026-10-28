package com.reality.neoforge.compat.sodium;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SodiumPeekGateTest {
    @Test void exactAuditedVersion() {
        assertTrue(SodiumPeekGate.supports(true,"1.21.1","0.8.13+mc1.21.1",false));
    }
    @Test void explicitDisableKeepsOldBackend() {
        assertFalse(SodiumPeekGate.supports(false,"1.21.1","0.8.13+mc1.21.1",false));
    }
    @Test void unknownAbsentAndOlderSodiumAreNotInjected() {
        for (String version : new String[]{null,"","0.6.13+mc1.21.1","0.8.14+mc1.21.1","0.8.13"})
            assertFalse(SodiumPeekGate.supports(true,"1.21.1",version,false));
    }
    @Test void differentMinecraftCannotInheritApproval() {
        assertFalse(SodiumPeekGate.supports(true,"1.21.2","0.8.13+mc1.21.1",false));
    }
    @Test void onlyAuditedShaderIntegrationIsAccepted() {
        assertFalse(SodiumPeekGate.supports(true,"1.21.1","0.8.13+mc1.21.1",true));
        assertTrue(SodiumPeekGate.supports(true,"1.21.1","0.8.13+mc1.21.1","1.8.14-beta.1+mc1.21.1",false));
        assertFalse(SodiumPeekGate.supports(true,"1.21.1","0.8.13+mc1.21.1","1.8.15+mc1.21.1",false));
        assertFalse(SodiumPeekGate.supports(true,"1.21.1","0.8.13+mc1.21.1","",true));
    }
    @Test void absentPropertiesEnableAuditedBackend() {
        assertTrue(SodiumPeekGate.enabledByDefault(null));
        assertTrue(SodiumPeekGate.windowRequested(null,null));
        assertTrue(SodiumPeekGate.supports(SodiumPeekGate.windowRequested(null,null),"1.21.1","0.8.13+mc1.21.1",false));
    }
    @Test void eitherExplicitOptOutDisablesWindow() {
        for(String other:new String[]{null,"true","false"}) {
            assertFalse(SodiumPeekGate.windowRequested("false",other));
            assertFalse(SodiumPeekGate.windowRequested(other,"false"));
        }
        assertTrue(SodiumPeekGate.windowRequested("true",null));
        assertTrue(SodiumPeekGate.windowRequested(null,"true"));
        assertTrue(SodiumPeekGate.windowRequested("true","true"));
    }
    @Test void invalidExplicitValuesDoNotEnableHooks() {
        assertTrue(SodiumPeekGate.enabledByDefault("TRUE"));
        for(String value:new String[]{"false","FALSE","","invalid","1"," true "}) {
            assertFalse(SodiumPeekGate.enabledByDefault(value));
            assertFalse(SodiumPeekGate.windowRequested(value,null));
            assertFalse(SodiumPeekGate.windowRequested(null,value));
        }
    }
}
