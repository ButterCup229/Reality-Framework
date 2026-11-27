package com.reality.common.creator.effect;

import com.reality.core.creator.trigger.CanvasEventProgram.Rotation;

public interface PlayerRotationTarget {
    ReversibleChange planRotation(Rotation rotation);
}
