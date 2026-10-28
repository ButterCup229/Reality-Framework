package com.reality.core.creator.player;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlayerInputEdgesTest {
    @Test void repeatReleaseWithoutPressAndResetDoNotProduceActions(){
        var s=new PlayerInputEdges();assertFalse(s.edge(71,false));assertTrue(s.edge(71,true));
        for(int i=0;i<10;i++)assertFalse(s.edge(71,true));
        assertTrue(s.edge(71,false));assertFalse(s.edge(71,false));assertTrue(s.edge(71,true));
        s.clear();assertFalse(s.edge(71,false));assertTrue(s.edge(71,true));assertFalse(s.edge(-1,true));
    }
    @Test void floodIsBoundedAndRecoversWithoutStuckKeys(){
        var s=new PlayerInputEdges();s.edge(71,true);for(int i=0;i<40;i++)assertTrue(s.allow(100));
        for(int i=0;i<10000;i++)assertFalse(s.allow(101));assertFalse(s.edge(71,false));
        assertTrue(s.allow(120));assertTrue(s.edge(71,true));assertTrue(s.allow(1));
    }
}
