package com.reality.core.variable;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScopedVariableDefinitionTest {
    VariableDefinition d(VariableType type,boolean min,boolean max) {return new VariableDefinition(VariableId.parse("test:x"),"X",type,-10,10,0,"",VariableDomain.WORLD,min,max);}
    @Test void unlimitedAllowsNegativeAndVeryLargeFiniteValues(){assertEquals(-1e200,d(VariableType.FLOAT,false,false).set(-1e200));assertEquals(1e200,d(VariableType.FLOAT,false,false).set(1e200));}
    @Test void onlyCreatorEnabledBoundsClamp(){assertEquals(10,d(VariableType.FLOAT,false,true).set(1e200));assertEquals(-1e200,d(VariableType.FLOAT,false,true).set(-1e200));}
    @Test void unboundedOverflowFailsInsteadOfSaturating(){assertThrows(IllegalArgumentException.class,()->d(VariableType.FLOAT,false,false).add(Double.MAX_VALUE,Double.MAX_VALUE));assertThrows(IllegalArgumentException.class,()->d(VariableType.INT,false,false).set(0x1.0p63));}
    @Test void enabledIntegerSideClampsInfinity(){assertEquals(10,d(VariableType.INT,false,true).set(Double.POSITIVE_INFINITY));assertEquals(-10,d(VariableType.INT,true,false).set(Double.NEGATIVE_INFINITY));}
    @Test void nanKeepsLegacyFallback(){assertEquals(0,d(VariableType.FLOAT,false,false).set(Double.NaN));}
}
