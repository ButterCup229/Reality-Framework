package com.reality.core.creator.player;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasPlayerInventoryTest {
    @Test void customDeathSelectsExactBanksAndSlots(){
        var policy=new CanvasPlayerInventory.Death("selected","list",Set.of("qa:one","qa:two"),Set.of(0,36,40),false);
        assertTrue(policy.selects("qa:two","qa:one",40,true));
        assertFalse(policy.selects("qa:two","qa:one",39,false));
        assertFalse(policy.selects("qa:other","qa:one",0,false));
        var respect=new CanvasPlayerInventory.Death("selected","all",Set.of(),Set.of(0),true);
        assertFalse(respect.selects("qa:two","qa:one",0,true));assertTrue(respect.selects("qa:two","qa:one",0,false));
    }
    @Test void vanillaOnlyDropsActiveAndKeepOverridesAll(){
        var p=CanvasPlayerInventory.Death.VANILLA;
        assertTrue(p.selects("qa:a","qa:a",39,false));assertFalse(p.selects("qa:b","qa:a",39,false));assertFalse(p.selects("qa:a","qa:a",39,true));
        assertFalse(new CanvasPlayerInventory.Death("keep","all",Set.of(),Set.of(),false).selects("a","a",0,false));
    }
    @Test void exactScopeValidatedAndConflictsDoNotSelectArbitraryWinner(){
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerInventory.Death("selected","all",Set.of(),Set.of(41),true));
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerInventory.Death("selected","list",Set.of(),Set.of(0),true));
        assertThrows(IllegalArgumentException.class,()->CanvasPlayerInventory.profile("\na"));
        var a=new CanvasPlayerInventory.Decision(new CanvasPlayerInventory.Selection("a",CanvasPlayerInventory.Death.VANILLA),3,false);
        var b=new CanvasPlayerInventory.Decision(new CanvasPlayerInventory.Selection("b",CanvasPlayerInventory.Death.VANILLA),3,false);
        assertTrue(a.merge(b).conflict());assertFalse(a.merge(a).conflict());assertEquals(b.selection(),a.merge(new CanvasPlayerInventory.Decision(b.selection(),4,false)).selection());
    }
}
