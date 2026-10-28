package com.reality.common.creator.content;

import com.reality.common.creator.effect.ReversibleChange;

import com.reality.core.creator.content.CanvasObjectStage;
import java.util.*;

/** A form change writes the existing object, never creates a replacement instance. */
public interface ObjectStageTarget {
    UUID objectStage(UUID flow);
    void objectStage(UUID flow,UUID node);
    default ReversibleChange planObjectStage(CanvasObjectStage stage){
        UUID before=objectStage(stage.flow());
        return new ReversibleChange(){
            private boolean applied;
            public void apply(){if(!Objects.equals(before,objectStage(stage.flow())))throw new IllegalStateException("对象阶段已改变，请重试本次动作");objectStage(stage.flow(),stage.node());applied=true;}
            public void restore(){if(applied){objectStage(stage.flow(),before);applied=false;}}
        };
    }
}
