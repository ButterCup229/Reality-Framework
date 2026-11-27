package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Measures the actual backing lookup with five reachable cards. Results are
 * consumed and checked in every round, including the all-functional control. */
@GameTestHolder("reality_backing_lookup_qa")
@PrefixGameTestTemplate(false)
public final class BuildingBackingLookupGameTests {
    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    private static BuildingScene.Pos point(BlockPos pos) {
        return new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());
    }

    private static BuildingScene.Cell cell(BlockState state) {
        return new BuildingScene.Cell(BlockStateParser.serialize(state));
    }

    @SuppressWarnings("unchecked")
    private static Map<BlockPos,BlockState> lookup(Method method, BuildingScene.Recording data,
            Set<BlockPos> touched) throws Exception {
        try {
            return (Map<BlockPos,BlockState>)method.invoke(null,data,touched);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof Exception cause) throw cause;
            throw error;
        }
    }

    private static BuildingScene.Recording recording(BuildingScene.Config config,
            Map<String,BuildingScene.Cell> original, Map<String,BuildingScene.Cell> cells) {
        var states = new LinkedHashMap<String,Map<String,BuildingScene.Cell>>();
        for (var phase : config.phases()) states.put(phase.id(),cells);
        return new BuildingScene.Recording(config,original,cells,states);
    }

    @GameTest(template="empty",timeoutTicks=300)
    public static void touched_backing_lookup_contract_and_cost(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var root = RealityMod.getInstance().getPathProvider().resolveWorldPaths(level.getServer()).dataDir();
        var directory = root.resolve("backing-lookup-"+UUID.randomUUID());
        // A fixed remote column keeps coordinate lengths/hash buckets identical
        // when the GameTest framework moves its own templates between runs.
        var origin = new BlockPos(1_048_576,128,-1_048_576);
        level.getChunk(origin);
        var box = new BuildingScene.Box(point(origin),point(origin.offset(15,15,15)));
        var phases = new ArrayList<BuildingScene.Phase>();
        var links = new ArrayList<BuildingScene.Link>();
        for (int i=0; i<4; i++) {
            var id = UUID.randomUUID().toString();
            phases.add(new BuildingScene.Phase(id,"Card "+i,i,"all",List.of(),box,false));
            links.add(new BuildingScene.Link(UUID.randomUUID().toString(),"root",id));
        }
        var config = new BuildingScene.Config(UUID.randomUUID().toString(),"Backing lookup",
                level.dimension().location().toString(),box,0,phases,new BuildingScene.Flow(List.of(),links),false);
        var touched = new LinkedHashSet<BlockPos>();
        var original = new LinkedHashMap<String,BuildingScene.Cell>();
        var air = cell(Blocks.AIR.defaultBlockState());
        var structure = cell(Blocks.GLASS.defaultBlockState());
        var chest = cell(Blocks.CHEST.defaultBlockState());
        for (int x=0; x<16; x++) for (int y=0; y<16; y++) for (int z=0; z<16; z++) {
            var pos = origin.offset(x,y,z);
            check(level.getBlockState(pos).isAir(),"fixture starts with original air");
            touched.add(pos);
            original.put(point(pos).key(),air);
        }
        var method = BuildingSceneService.class.getDeclaredMethod("wantedBackings",BuildingScene.Recording.class,Set.class);
        method.setAccessible(true);
        var bean = (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        boolean allocations = bean.isThreadAllocatedMemorySupported();
        if (allocations && !bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().threadId();
        try {
            BuildingSceneService.start(level.getServer(),directory);
            for (int stride : new int[]{0,64,1}) {
                var cells = new LinkedHashMap<String,BuildingScene.Cell>();
                var expected = new LinkedHashMap<BlockPos,BlockState>();
                int index=0;
                for (var pos : touched) {
                    boolean functional = stride>0 && index++%stride==0;
                    cells.put(point(pos).key(),functional?chest:structure);
                    if (functional) expected.put(pos,Blocks.CHEST.defaultBlockState());
                }
                var data = recording(config,original,cells);
                for (int warmup=0; warmup<12; warmup++) check(lookup(method,data,touched).equals(expected),"warmup result");
                for (int round=0; round<7; round++) {
                    long allocated = allocations?bean.getThreadAllocatedBytes(thread):0;
                    long started = System.nanoTime();
                    long checksum = 0;
                    for (int iteration=0; iteration<8; iteration++) {
                        var result = lookup(method,data,touched);
                        check(result.equals(expected),"all expected backing states and coordinates");
                        checksum += result.size();
                        for (var pos : result.keySet()) checksum += pos.subtract(origin).asLong();
                    }
                    long elapsed = System.nanoTime()-started;
                    long bytes = allocations?bean.getThreadAllocatedBytes(thread)-allocated:-1;
                    RealityMod.LOGGER.info("BUILDING_BACKING_LOOKUP stride={} cards=5 cells=4096 round={} calls=8 elapsed_ms={} allocated_bytes={} checksum={}",
                            stride,round,elapsed/1e6,bytes,checksum);
                }
            }
            var cells = new LinkedHashMap<>(original);
            cells.put(point(origin).key(),chest);
            var sameType = recording(config,original,cells);
            check(lookup(method,sameType,Set.of(origin)).size()==1,"same native type across cards shares one backing");
            var conflict = sameType.capture(phases.getFirst().id(),Map.of(point(origin).key(),air),
                    Map.of(point(origin).key(),cell(Blocks.FURNACE.defaultBlockState())));
            try {
                lookup(method,conflict,Set.of(origin));
                throw new GameTestAssertException("different reachable native types must conflict");
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("多种功能方块"),"original conflict exception retained");
            }
            var disconnected = new BuildingScene.Config(config.id(),config.name(),config.dimension(),box,0,
                    phases,new BuildingScene.Flow(List.of(),List.of()),false);
            check(lookup(method,conflict.configure(disconnected),Set.of(origin)).get(origin).is(Blocks.CHEST),
                    "unreachable conflicting card excluded");
            level.setBlockAndUpdate(origin,Blocks.CHEST.defaultBlockState());
            var nativeChest = (ChestBlockEntity)level.getBlockEntity(origin);
            nativeChest.setItem(0,new ItemStack(Items.DIAMOND,7));
            check(lookup(method,conflict,Set.of(origin)).isEmpty(),"existing native inventory stays coordinate owned");
            check(nativeChest.getItem(0).is(Items.DIAMOND)&&nativeChest.getItem(0).getCount()==7,
                    "lookup preserves original inventory");
            check(lookup(method,sameType,null).isEmpty(),"full scan preserves existing inventory too");
            nativeChest.clearContent();
            level.setBlockAndUpdate(origin,Blocks.AIR.defaultBlockState());
            check(lookup(method,sameType,Set.of(origin)).size()==1,"original-air candidate restored");
            check(lookup(method,sameType,Set.of(origin)).equals(lookup(method,sameType,null)),"touched and full scan agree");
            RealityMod.LOGGER.info("BUILDING_BACKING_LOOKUP_PASS reachable cards, same/different type, native inventory, touched/full equivalence");
            helper.succeed();
        } finally {
            BuildingSceneService.start(level.getServer(),root);
        }
    }
}
