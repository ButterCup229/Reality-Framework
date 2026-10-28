package com.reality.common.creator.trigger;

import com.reality.common.creator.effect.ReversibleChange;

import com.reality.core.creator.trigger.CanvasTriggerQuota;

public interface TriggerQuotaTarget {
    Account triggerQuota(CanvasTriggerQuota quota);
    interface Account {
        String identity();
        int remaining();
        QuotaChange plan(boolean consume,int restore,boolean full);
    }
    interface QuotaChange extends ReversibleChange {String identity();int before();int after();}
}
