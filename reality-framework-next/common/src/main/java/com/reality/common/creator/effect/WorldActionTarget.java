package com.reality.common.creator.effect;

import com.reality.core.creator.rule.CanvasWorldAction;
import java.util.Map;
import java.util.List;

/** Optional platform capability on the authoritative world holder. Planning is read-only. */
public interface WorldActionTarget {
    List<Change> planWorldActions(Map<String,CanvasWorldAction.Value> operations);
    interface Change extends ReversibleChange {
        String channel();
        Object before();
        Object after();
    }
}
