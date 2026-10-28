package com.reality.core.creator.player;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlayerSkinChoicesTest {
    private final UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
    private final Random random=new Random(8);
    private final CanvasPlayerView.Skin policy=new CanvasPlayerView.Skin(true,true,"keep");
    @Test void repeatedReadsNeverRerollOrEnumerateOnlinePlayers(){
        var choices=new PlayerSkinChoices();
        assertEquals(b,choices.update(policy,a,()->List.of(a,b),random));
        for(int i=0;i<1000;i++)assertEquals(b,choices.update(policy,a,()->{throw new AssertionError("No roster reads within one state");},random));
    }
    @Test void reentryAvoidsLastButDoesNotRejectOnlyCandidate(){
        var choices=new PlayerSkinChoices();choices.update(policy,a,()->List.of(b),random);
        choices.update(null,a,List::of,random);
        assertEquals(c,choices.update(policy,a,()->List.of(a,b,c),random));
        choices.update(null,a,List::of,random);
        assertEquals(c,choices.update(policy,a,()->List.of(c),random));
    }
    @Test void sourceLogoutDoesNotRerollAndPolicyChangeHonorsFallback(){
        var choices=new PlayerSkinChoices();choices.update(policy,a,()->List.of(b),random);
        assertEquals(b,choices.update(policy,a,List::of,random));
        assertEquals(b,choices.update(new CanvasPlayerView.Skin(false,true,"keep"),a,List::of,random));
        assertNull(choices.update(new CanvasPlayerView.Skin(false,true,"original"),a,List::of,random));
    }
    @Test void inactiveStateRestoresOwnAppearanceAndDoesNotBorrowOtherPair(){
        var choices=new PlayerSkinChoices();choices.update(policy,a,()->List.of(b),random);
        assertNull(choices.update(null,a,List::of,random));
        assertNull(choices.update(policy,a,()->List.of(a),random));
        assertNull(new PlayerSkinChoices().update(policy,c,List::of,random));
        assertEquals(a,new PlayerSkinChoices().update(new CanvasPlayerView.Skin(false,false,"keep"),a,()->List.of(a),random));
    }
    @Test void invalidFallbackAndPersistentCameraGatesRejected(){
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerView.Skin(true,true,"random"));
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerView.Display("skin",null,"",true,0xffffff,"view",32,false,policy));
    }
    @Test void identicalPolicyOnDifferentCardsIsANewEntry(){
        var choices=new PlayerSkinChoices();assertEquals(b,choices.update("cardA",policy,a,()->List.of(b),random));
        assertEquals(c,choices.update("cardB",policy,a,()->List.of(b,c),random));
        assertEquals(c,choices.update("cardB",policy,a,List::of,random));
    }
}
