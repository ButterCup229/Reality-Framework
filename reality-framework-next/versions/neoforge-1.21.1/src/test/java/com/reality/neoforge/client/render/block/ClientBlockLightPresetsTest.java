package com.reality.neoforge.client.render.block;

import com.reality.neoforge.client.buildingcache.ClientBuildingCache.StaticLightInput;
import net.minecraft.world.level.chunk.DataLayer;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ClientBlockLightPresetsTest {
    private static final StaticLightInput DARK=new StaticLightInput("stone",0,0);
    private static final StaticLightInput LAMP=new StaticLightInput("lamp",15,15);

    @Test void savedGradientsRequireACompleteNonEmittingHalo(){
        var mixed=new StaticLightInput("mixed",0,15);
        ClientBlockLightPresets.Inputs dark=(x,y,z)->x==0&&y==0&&z==0?mixed:DARK;
        assertTrue(ClientBlockLightPresets.prove(dark,0,0,0).allowsImportedLayer());
        assertFalse(ClientBlockLightPresets.prove((x,y,z)->z==-1?LAMP:dark.at(x,y,z),0,0,0).allowsImportedLayer());
        assertNull(ClientBlockLightPresets.prove((x,y,z)->x==1&&z==-1?null:dark.at(x,y,z),0,0,0));
    }

    @Test void ordinaryClientSelectsThePresetScheduleWithoutTheFixtureFence(){
        assertEquals("client-presets",BuildingLightCadenceTrial.selectMode(true,""));
        assertEquals("client-presets",BuildingLightCadenceTrial.selectMode(true,null));
        assertEquals("client-presets",BuildingLightCadenceTrial.selectMode(false,"mixed"));
        assertEquals("mixed",BuildingLightCadenceTrial.selectMode(true,"mixed"));
        assertTrue(BuildingLightCadenceTrial.CLIENT_PRESETS);
        BuildingLightCadenceTrial.begin();
        assertFalse(BuildingLightCadenceTrial.placing());
        assertFalse(BuildingLightCadenceTrial.STAGED_SWITCH);
    }
    @Test void darkAndUniformlyLitInteriorsCanBeInstalledOnFirstVisit(){
        assertEquals(0,ClientBlockLightPresets.prove((x,y,z)->DARK,0,0,0).uniform());
        assertEquals(15,ClientBlockLightPresets.prove((x,y,z)->x==0&&y==0&&z==0?LAMP:DARK,0,0,0).uniform());
        assertNull(ClientBlockLightPresets.prove((x,y,z)->x==-1&&y==1&&z==1?null:DARK,0,0,0));
    }
    @Test void aChangedNeighborRejectsThePreviouslyComputedGradient(){
        var old=ClientBlockLightPresets.prove((x,y,z)->x==1?LAMP:DARK,0,0,0);
        var edited=ClientBlockLightPresets.prove((x,y,z)->z==1?LAMP:DARK,0,0,0);
        assertEquals(-1,old.uniform());
        var cache=new ClientBlockLightPresets();
        assertNull(cache.read(old.key()));
        var gradient=new DataLayer();
        gradient.set(5,7,2,10);
        cache.accept(Map.of(old.key(),gradient));
        assertNull(cache.read(edited.key()));
        assertEquals(10,cache.read(old.key()).get(5,7,2));
        assertNull(new ClientBlockLightPresets().read(old.key()));
    }
}
