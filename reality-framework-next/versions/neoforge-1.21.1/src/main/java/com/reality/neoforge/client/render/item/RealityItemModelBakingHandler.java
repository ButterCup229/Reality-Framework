package com.reality.neoforge.client.render.item;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ModelEvent;

import java.util.ArrayList;
import java.util.Map;

/**
 * Mod bus event handler wrapping item models with RealityItemBakedModelWrapper.
 */
public class RealityItemModelBakingHandler {

    @SubscribeEvent
    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        for (Map.Entry<ModelResourceLocation, BakedModel> entry : new ArrayList<>(models.entrySet())) {
            ModelResourceLocation loc = entry.getKey();
            BakedModel model = entry.getValue();

            // Wrap item inventory models
            if (loc.variant().equals(ModelResourceLocation.INVENTORY_VARIANT)
                    && !(model instanceof RealityItemBakedModelWrapper)) {
                models.put(loc, new RealityItemBakedModelWrapper(model));
            }
        }
    }
}
