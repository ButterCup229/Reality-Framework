package com.reality.core.creator.media;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AudioEffectChainTest {
    @Test void immutableDefaultsAndCanonicalParameters(){
        var values=new HashMap<String,Double>();values.put("cutoffHz",900d);
        var effect=new AudioEffectChain.Effect("lowpass",values);values.put("cutoffHz",10d);
        assertEquals(900,effect.parameters().get("cutoffHz"));
        assertThrows(UnsupportedOperationException.class,()->effect.parameters().put("cutoffHz",300d));
        assertEquals(effect,new AudioEffectChain.Effect("lowpass",Map.of()));
        assertThrows(UnsupportedOperationException.class,()->AudioEffectChain.EMPTY.effects().add(effect));
    }
    @Test void unknownTypesFieldsAndNonFiniteParametersFail(){
        assertThrows(IllegalArgumentException.class,()->new AudioEffectChain.Effect("javascript",Map.of()));
        assertThrows(IllegalArgumentException.class,()->new AudioEffectChain.Effect("lowpass",Map.of("cutoff",4d)));
        for(double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,0,20001})assertThrows(IllegalArgumentException.class,()->new AudioEffectChain.Effect("lowpass",Map.of("cutoffHz",value)));
        assertThrows(IllegalArgumentException.class,()->new AudioEffectChain(4,List.of()));
        assertThrows(IllegalArgumentException.class,()->new AudioEffectChain(1,List.of(new AudioEffectChain.Effect("reverb",Map.of()))));
    }
    @Test void boundedEffectAndDelayBudgets(){
        var echo=new AudioEffectChain.Effect("echo",Map.of("delayMs",600d));
        assertThrows(IllegalArgumentException.class,()->new AudioEffectChain(1,List.of(echo,echo)));
        var filter=new AudioEffectChain.Effect("lowpass",Map.of());
        assertThrows(IllegalArgumentException.class,()->new AudioEffectChain(1,Collections.nCopies(9,filter)));
        assertEquals(8,new AudioEffectChain(1,Collections.nCopies(8,filter)).effects().size());
    }
    @Test void gameBusAcceptsNativeFiltersAndRejectsUnsupportedProcessing(){
        var low=new AudioEffectChain.Effect("lowpass",Map.of());
        assertDoesNotThrow(()->new AudioEffectSettings(1,0,new AudioEffectChain(1,List.of(low))).validateGameBus());
        for(var chain:List.of(new AudioEffectChain(1,List.of(low,low)),new AudioEffectChain(1,List.of(new AudioEffectChain.Effect("echo",Map.of())))))
            assertThrows(IllegalArgumentException.class,()->new AudioEffectSettings(1,0,chain).validateGameBus());
        assertThrows(IllegalArgumentException.class,()->new AudioEffectSettings(1,2,AudioEffectChain.EMPTY).validateGameBus());
    }
}
