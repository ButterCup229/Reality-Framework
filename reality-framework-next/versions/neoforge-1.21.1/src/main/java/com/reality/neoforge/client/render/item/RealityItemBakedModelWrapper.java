package com.reality.neoforge.client.render.item;

import com.reality.core.realityitem.RealityItemVisual;
import com.reality.core.rule.model.TargetKey;
import com.reality.neoforge.item.reality.RealityItemData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * BakedModelWrapper for item models that dynamically swaps carrier representations
 * based on observer visual resolution.
 */
public class RealityItemBakedModelWrapper extends BakedModelWrapper<BakedModel> {

    private final ItemOverrides dynamicOverrides;

    public RealityItemBakedModelWrapper(BakedModel originalModel) {
        super(originalModel);
        this.dynamicOverrides = new DynamicItemOverrides(originalModel.getOverrides());
    }

    @Override
    public ItemOverrides getOverrides() {
        return dynamicOverrides;
    }

    private static class DynamicItemOverrides extends ItemOverrides {
        private final ItemOverrides originalOverrides;

        DynamicItemOverrides(ItemOverrides original) {
            this.originalOverrides = original;
        }

        @Nullable
        @Override
        public BakedModel resolve(BakedModel model, ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity entity, int seed) {
            var blueprint=ClientBlueprintView.resolve(stack);
            if(blueprint.isPresent()) {
                var key=ResourceLocation.tryParse(blueprint.get().appearance());
                if(key!=null&&BuiltInRegistries.ITEM.containsKey(key)) {
                    Item carrier=BuiltInRegistries.ITEM.get(key);
                    BakedModel appearance=Minecraft.getInstance().getItemRenderer().getItemModelShaper().getItemModel(carrier);
                    if(appearance!=null&&carrier!=stack.getItem())return appearance;
                }
                return model;
            }
            if (RealityItemData.hasRealityItemId(stack)) {
                Optional<RealityItemVisual> visualOpt =
                        ClientRealityItemVisualService.resolveVisual(stack);
                if (visualOpt.isPresent() && visualOpt.get().displayCarrier().isPresent()) {
                    TargetKey carrierKey = visualOpt.get().displayCarrier().get();
                    ResourceLocation carrierLoc = ResourceLocation.fromNamespaceAndPath(carrierKey.namespace(), carrierKey.path());
                    Item carrierItem = BuiltInRegistries.ITEM.get(carrierLoc);
                    if (carrierItem != null) {
                        BakedModel carrierModel = Minecraft.getInstance().getItemRenderer().getItemModelShaper().getItemModel(carrierItem);
                        if (carrierModel != null && carrierModel != model) {
                            return carrierModel;
                        }
                    }
                }
            }
            return originalOverrides.resolve(model, stack, level, entity, seed);
        }
    }
}
