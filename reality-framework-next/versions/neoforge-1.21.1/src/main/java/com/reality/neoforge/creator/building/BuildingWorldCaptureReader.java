package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingCaptureBuffer;
import com.reality.common.creator.building.BuildingScene;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.target.BlockTargetIdentity;
import com.reality.core.rule.model.RuleSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.block.Block;
import net.minecraft.util.SimpleBitStorage;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Function;

/** One server-thread scan turn. Loaded chunks, tag decisions and rule ownership are reacquired after yielding. */
final class BuildingWorldCaptureReader {
    private final ServerPlayer player;
    private final ServerLevel level;
    private final BuildingNativeBackings backings;
    private final boolean legacy;
    private final RuleSet rules;
    private final Function<BlockState, BuildingScene.Cell> serialize;
    private final Set<SectionPos> instanceRules;
    private final Set<Integer> backingSections = new HashSet<>();
    private final IdentityHashMap<BlockState, BuildingScene.Cell> allowed = new IdentityHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private LevelChunk chunk;

    BuildingWorldCaptureReader(ServerPlayer player, boolean legacy, Function<BlockState, BuildingScene.Cell> serialize,
                               RuleSet rules, Set<SectionPos> instanceRules) {
        this.player = player;
        this.level = player.serverLevel();
        this.legacy = legacy;
        this.serialize = serialize;
        this.backings = BuildingNativeBackings.of(level);
        this.rules = rules;
        this.instanceRules = instanceRules;
    }

    static Set<SectionPos> instanceSections(ServerLevel level, RuleSet rules) {
        if (rules == null) return Set.of();
        var sections = new HashSet<SectionPos>();
        var dimension = level.dimension().location();
        for (var rule : rules.rules()) {
            if (!rule.enabled() || !rule.propertyOverrides().containsKey("visual_block") || rule.target().scope() != TargetScope.INSTANCE) continue;
            try {
                var pos = BlockTargetIdentity.fromInstanceKey(rule.target().key());
                if (pos.dimensionNamespace().equals(dimension.getNamespace()) && pos.dimensionPath().equals(dimension.getPath()))
                    sections.add(SectionPos.of(pos.x() >> 4, pos.y() >> 4, pos.z() >> 4));
            } catch (IllegalArgumentException otherInstance) {
                // Item and entity instance keys cannot match a block-coordinate descriptor.
            }
        }
        return Set.copyOf(sections);
    }

    private LevelChunk loaded(int x, int z) {
        if (chunk == null || chunk.getPos().x != x || chunk.getPos().z != z) {
            chunk = level.getChunkSource().getChunk(x, z, false);
            if (chunk == null) throw new IllegalStateException("建筑扫描遇到未加载区块（"+x+", "+z+"），未提交部分快照；请加载该范围后重试");
            backingSections.clear();
            for (var pos : backings.positions(chunk.getPos().toLong())) backingSections.add(pos.getY() >> 4);
        }
        return chunk;
    }

    /** Returns zero when an instance, backing or custom world reader needs the exact coordinate. */
    int takeSection(BuildingCaptureBuffer buffer, BuildingScene.Cell replacement) {
        var p = buffer.position();
        var section = SectionPos.of(p.x() >> 4, p.y() >> 4, p.z() >> 4);
        var column = loaded(section.x(), section.z());
        if (level.isDebug() || column.getClass() != LevelChunk.class || backingSections.contains(section.y()) || instanceRules.contains(section)) return 0;
        cursor.set(p.x(),p.y(),p.z());
        var blocks = column.getSection(column.getSectionIndex(p.y()));
        if(blocks.getClass()!=LevelChunkSection.class)return 0;
        var states=blocks.getStates();
        if(states.getClass()!=PalettedContainer.class)return 0;
        var data=states.data;
        var palette=data.palette();
        var storage=data.storage();
        if(storage.getBits()==0){
            var cell=paletteCell(palette.valueFor(0));
            return buffer.acceptUniform(cell,cell==null?null:replacement);
        }
        if(!(palette instanceof GlobalPalette<?>) && storage.getClass()==SimpleBitStorage.class && storage.getBits()<=12)
            return buffer.acceptPacked(storage.getBits(),storage.getRaw(),palette.getSize(),i->paletteCell(palette.valueFor(i)),replacement);

        // Wide/global palettes contain environment-specific registry IDs. Vanilla translates the used
        // IDs into a local palette; only its stable state names enter the card and its PAK.
        var local=states.pack(Block.BLOCK_STATE_REGISTRY,PalettedContainer.Strategy.SECTION_STATES);
        var names=local.paletteEntries();
        if(names.size()==1){
            var cell=paletteCell(names.getFirst());
            return buffer.acceptUniform(cell,cell==null?null:replacement);
        }
        int bits=Math.max(4,Integer.SIZE-Integer.numberOfLeadingZeros(names.size()-1));
        return buffer.acceptPacked(bits,local.storage().orElseThrow().toArray(),names.size(),i->paletteCell(names.get(i)),replacement);
    }

    private BuildingScene.Cell paletteCell(BlockState state) {
        var cell = allowed.get(state);
        if (cell == null && !allowed.containsKey(state)) {
            cell = checkedCell(state);
            allowed.put(state, cell);
        }
        return cell;
    }

    BuildingScene.Cell read(BuildingScene.Pos pos) {
        var column = loaded(pos.x() >> 4, pos.z() >> 4);
        cursor.set(pos.x(), pos.y(), pos.z());
        return checkedCell(backings.original(cursor, column.getBlockState(cursor)));
    }

    private BuildingScene.Cell checkedCell(BlockState state) {
        return BuildingSceneService.explicitlyReserved(player,cursor,state,rules) || legacy && BuildingSceneService.protectedBlock(state)
                ? null : serialize.apply(state);
    }
}
