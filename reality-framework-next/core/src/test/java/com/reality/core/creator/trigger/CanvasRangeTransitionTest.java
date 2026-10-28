package com.reality.core.creator.trigger;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
class CanvasRangeTransitionTest {
    @Test void initialSampleAndStayingStillAreNotEvents(){var o=UUID.randomUUID();var c=UUID.randomUUID();var a=CanvasRangeTransition.sample(o,c,true,1,null);assertFalse(a.enter());assertFalse(CanvasRangeTransition.sample(o,c,true,2,a.next()).enter());}
    @Test void movingAcrossBoundaryOnlyEmitsCorrectEdgeOnce(){var o=UUID.randomUUID();var c=UUID.randomUUID();var a=CanvasRangeTransition.sample(o,c,false,1,null);var b=CanvasRangeTransition.sample(o,c,true,2,a.next());assertTrue(b.enter());assertFalse(b.leave());assertFalse(CanvasRangeTransition.sample(o,c,true,2,b.next()).enter());var d=CanvasRangeTransition.sample(o,c,false,3,b.next());assertTrue(d.leave());}
    @Test void missingPositionReloadTransferAndFormChangeNeverInventEdges(){var o=UUID.randomUUID();var c=UUID.randomUUID();var a=CanvasRangeTransition.sample(o,c,false,1,null).next();assertFalse(CanvasRangeTransition.sample(o,c,true,4,a).enter());assertFalse(CanvasRangeTransition.sample(o,UUID.randomUUID(),true,2,a).enter());assertFalse(CanvasRangeTransition.sample(UUID.randomUUID(),c,true,2,a).enter());var unknown=CanvasRangeTransition.sample(o,c,null,2,a).next();assertFalse(CanvasRangeTransition.sample(o,c,true,3,unknown).enter());var inactive=CanvasRangeTransition.sample(null,c,true,2,a).next();assertFalse(CanvasRangeTransition.sample(o,c,false,3,inactive).leave());}
}
