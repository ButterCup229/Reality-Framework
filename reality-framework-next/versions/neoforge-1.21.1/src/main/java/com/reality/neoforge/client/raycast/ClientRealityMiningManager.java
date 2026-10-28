package com.reality.neoforge.client.raycast;

import com.reality.common.raycast.RaycastHit;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Optional;

/**
 * Manages realistic vanilla-style incremental block mining for Reality Objects in survival mode.
 * Dynamically uses the represented block's destroy speed, hardness, harvest tool requirements,
 * sound types, particles, and breaking crack stages (0-9).
 */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class ClientRealityMiningManager {

    private static RealityObjectId currentTargetId = null;
    private static BlockPos currentBlockPos = null;
    private static float currentProgress = 0.0f;
    private static int lastCrackStage = -1;
    private static int swingCounter = 0;
    private static RealityObjectId completedTargetId = null;
    private static int destroyDelay = 0;

    private ClientRealityMiningManager() {}

    public static int getDestroyDelay() {
        return destroyDelay;
    }

    public static BlockState resolveBlockState(String renderRef) {
        if (renderRef == null || renderRef.isBlank()) {
            return Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        }
        ResourceLocation loc = ResourceLocation.tryParse(renderRef);
        if (loc != null) {
            Block block = BuiltInRegistries.BLOCK.get(loc);
            if (block != null && block != Blocks.AIR) {
                return block.defaultBlockState();
            }
        }
        return Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            resetMining(mc);
            completedTargetId = null;
            destroyDelay = 0;
            return;
        }

        // Creative mode instant-breaks via InteractionKeyMappingTriggered
        if (mc.player.isCreative()) {
            resetMining(mc);
            completedTargetId = null;
            destroyDelay = 0;
            return;
        }

        // Check if attack key (left mouse button) is held down
        if (!mc.options.keyAttack.isDown()) {
            resetMining(mc);
            completedTargetId = null;
            destroyDelay = 0;
            return;
        }

        // Handle vanilla 5-tick continuous mining delay between blocks
        if (destroyDelay > 0) {
            destroyDelay--;
            return;
        }

        Optional<RaycastHit<RealityObjectDefinition>> hoveredOpt =
                ClientRealityRaycastService.getInstance().updateTargetPicking(1.0f);
        if (hoveredOpt.isEmpty()) {
            resetMining(mc);
            return;
        }

        RaycastHit<RealityObjectDefinition> hit = hoveredOpt.get();
        RealityObjectDefinition def = hit.target();
        if (def.id().equals(completedTargetId)) {
            return;
        }
        completedTargetId = null;

        BlockPos wallPos = new BlockPos(
                (int) Math.floor(def.position().x()),
                (int) Math.floor(def.position().y()),
                (int) Math.floor(def.position().z())
        );

        // If target switched to another wall, reset progress
        if (currentTargetId == null || !currentTargetId.equals(def.id())) {
            resetMining(mc);
            currentTargetId = def.id();
            currentBlockPos = wallPos;
            currentProgress = 0.0f;
            lastCrackStage = -1;
            swingCounter = 0;
        }

        // Suppress vanilla MultiPlayerGameMode from secretly mining real blocks behind the wall
        if (mc.gameMode != null) {
            mc.gameMode.stopDestroyBlock();
        }

        // Dynamic block resolution: "用什么方块，就用什么数值和动画"
        BlockState blockState = resolveBlockState(def.renderDefinitionRef());

        // Swing hand, play hit sound, and spawn crack particles every 4 ticks
        if (swingCounter % 4 == 0) {
            mc.player.swing(InteractionHand.MAIN_HAND);
            SoundType soundType = blockState.getSoundType(mc.level, wallPos, mc.player);
            mc.level.playSound(mc.player, wallPos, soundType.getHitSound(), SoundSource.BLOCKS,
                    (soundType.getVolume() + 1.0F) / 8.0F, soundType.getPitch() * 0.5F);

            if (hit.hitFace() != null) {
                double px = hit.hitPoint().x();
                double py = hit.hitPoint().y();
                double pz = hit.hitPoint().z();
                for (int i = 0; i < 3; i++) {
                    mc.level.addParticle(
                            new BlockParticleOption(ParticleTypes.BLOCK, blockState),
                            px, py, pz,
                            (Math.random() - 0.5) * 0.1,
                            Math.random() * 0.1,
                            (Math.random() - 0.5) * 0.1
                    );
                }
            }
        }
        swingCounter++;

        // Exact vanilla calculation for destroy progress per tick
        float progressPerTick = blockState.getDestroyProgress(mc.player, mc.level, wallPos);
        if (progressPerTick <= 0.0f) {
            progressPerTick = 0.001f;
        }

        currentProgress += progressPerTick;

        // Update crack progress (0 to 9)
        int stage = Math.min(9, (int) (currentProgress * 10.0f));
        if (stage != lastCrackStage) {
            mc.levelRenderer.destroyBlockProgress(mc.player.getId(), wallPos, stage);
            lastCrackStage = stage;
        }

        // Completed mining
        if (currentProgress >= 1.0f) {
            completedTargetId = def.id();
            destroyDelay = 5; // Vanilla 5-tick cooldown before mining next block
            PacketDistributor.sendToServer(new ServerboundInteractRealityObjectPayload(
                    def.id(),
                    "ATTACK",
                    hit.hitPoint(),
                    hit.hitFace()
            ));
            resetMining(mc);
        }
    }

    public static int getCurrentCrackStage(RealityObjectId id) {
        if (id != null && id.equals(currentTargetId)) {
            return lastCrackStage;
        }
        return -1;
    }

    public static void resetMining(Minecraft mc) {
        if (currentTargetId != null && mc != null && mc.levelRenderer != null && mc.player != null && currentBlockPos != null) {
            mc.levelRenderer.destroyBlockProgress(mc.player.getId(), currentBlockPos, -1);
        }
        currentTargetId = null;
        currentBlockPos = null;
        currentProgress = 0.0f;
        lastCrackStage = -1;
        swingCounter = 0;
    }
}
