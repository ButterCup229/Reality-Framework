package com.reality.neoforge.network;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.BuildingAdmissionPayload;
import com.reality.neoforge.network.creator.BuildingAirBatchPayload;
import com.reality.neoforge.network.creator.BuildingCacheInventoryHintPayload;
import com.reality.neoforge.network.creator.BuildingCachePayload;
import com.reality.neoforge.network.creator.BuildingCacheRequest;
import com.reality.neoforge.network.creator.BuildingInventoryPayload;
import com.reality.neoforge.network.creator.BuildingLayerPriorityPayload;
import com.reality.neoforge.network.creator.BuildingOrderRequest;
import com.reality.neoforge.network.creator.BuildingPriorityPayload;
import com.reality.neoforge.network.creator.BuildingProgressPayload;
import com.reality.neoforge.network.creator.BuildingReferenceBatchPayload;
import com.reality.neoforge.network.creator.BuildingRenderBoundary;
import com.reality.neoforge.network.creator.BuildingSceneLightPayload;
import com.reality.neoforge.network.creator.BuildingSkyOrderPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class BuildingPayloadRegistration {
    private BuildingPayloadRegistration() {}

    static void optional(RegisterPayloadHandlersEvent event) {
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-admission-1")
                .executesOn(HandlerThread.NETWORK)
                .playToServer(BuildingAdmissionPayload.TYPE,
                        BuildingAdmissionPayload.CODEC,
                        BuildingAdmissionPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-cache-hint-1")
                .executesOn(HandlerThread.NETWORK)
                .playToServer(BuildingCacheInventoryHintPayload.TYPE,
                        BuildingCacheInventoryHintPayload.CODEC,
                        BuildingCacheInventoryHintPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-inventory-1")
                .playToClient(BuildingInventoryPayload.TYPE,
                        BuildingInventoryPayload.CODEC,
                        BuildingInventoryPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-local-light-1")
                .playToClient(com.reality.neoforge.network.creator.BuildingBlockPresetPayload.TYPE,
                        com.reality.neoforge.network.creator.BuildingBlockPresetPayload.CODEC,
                        com.reality.neoforge.network.creator.BuildingBlockPresetPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-sky-zero-1")
                .executesOn(HandlerThread.NETWORK)
                .playToClient(BuildingSkyOrderPayload.TYPE,
                        BuildingSkyOrderPayload.CODEC,
                        BuildingSkyOrderPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-layers-1")
                .executesOn(HandlerThread.NETWORK)
                .playToClient(BuildingLayerPriorityPayload.TYPE,
                        BuildingLayerPriorityPayload.CODEC,
                        BuildingLayerPriorityPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-order-1")
                .executesOn(HandlerThread.NETWORK)
                .playToServer(BuildingOrderRequest.TYPE,
                        BuildingOrderRequest.CODEC,
                        BuildingOrderRequest::handle)
                .playToClient(BuildingPriorityPayload.TYPE,
                        BuildingPriorityPayload.CODEC,
                        BuildingPriorityPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-progress-1")
                .executesOn(HandlerThread.NETWORK)
                .playToServer(BuildingProgressPayload.TYPE,
                        BuildingProgressPayload.CODEC,
                        BuildingProgressPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("air-batch-1")
                .playToClient(BuildingAirBatchPayload.TYPE,
                        BuildingAirBatchPayload.CODEC,
                        BuildingAirBatchPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("render-1")
                .playToClient(BuildingRenderBoundary.TYPE,
                        BuildingRenderBoundary.CODEC,
                        BuildingRenderBoundary::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("building-source-files-1")
                .executesOn(HandlerThread.NETWORK)
                .playToClient(BuildingReferenceBatchPayload.TYPE,
                        BuildingReferenceBatchPayload.CODEC,
                        BuildingReferenceBatchPayload::handle);
    }

    static void required(PayloadRegistrar registrar) {
        registrar.playToClient(BuildingCachePayload.TYPE,BuildingCachePayload.CODEC,BuildingCachePayload::handle);
        registrar.executesOn(HandlerThread.NETWORK).playToServer(BuildingCacheRequest.TYPE,BuildingCacheRequest.CODEC,BuildingCacheRequest::handle);
        registrar.playToClient(BuildingSceneLightPayload.TYPE,BuildingSceneLightPayload.STREAM_CODEC,BuildingSceneLightPayload::handle);
    }
}
