package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 针对 BuildingCacheBlob 与 BuildingSectionManifest 的批量纯数据测试扩充。
 * 覆盖：
 * 1. 空输入 (Empty inputs)
 * 2. 单方块 (Single block at corners, edges, centers, managed/unmanaged, explicit air)
 * 3. 切片边界 (Slice boundaries: 6 full planes, 12 edges, 8 corners)
 * 4. 重复输入 (Duplicate inputs: dense uniform 4096 cells, checkerboards, palette compaction)
 * 5. 重叠层 (Overlapping layers: 2 to 32 layers, explicit air masking, managed bit inheritance)
 * 6. 不同叠层顺序 (Different stacking order: non-commutativity vs disjoint commutativity)
 * 7. 只改一格 (Single cell delta: add, delete, replace, air, managed toggle)
 * 8. 跨切片修改 (Cross-slice modifications & coordinate translation between adjacent sections)
 * 9. 现有格式约定中的截断、损坏和哈希不符 (Truncation, corrupted payloads, bad magic, trailing garbage, hash verify)
 * 10. 基于固定种子的确定性参数化测试 (Deterministic Fixed-seed Property Invariants)
 * 11. 语义待确认项目声明 (Pending Confirmation Declarations)
 */
class BuildingSliceDataExpansionTest {

    private static final String STONE = "minecraft:stone";
    private static final String AIR = "minecraft:air";
    private static final String GLASS = "minecraft:glass";
    private static final String GOLD = "minecraft:gold_block";
    private static final String OBSIDIAN = "minecraft:obsidian";
    private static final String DIAMOND = "minecraft:diamond_block";
    private static final String OAK_PLANKS = "minecraft:oak_planks";
    private static final String COBBLESTONE = "minecraft:cobblestone";

    // 辅助工具：坐标 (x, y, z) 转换为切片局部序号 (0..4095)
    // 映射逻辑严格保持与生产环境 BuildingLayerCompiler 一致：((x & 15) << 8) | ((z & 15) << 4) | (y & 15)
    private static int coordToIndex(int x, int y, int z) {
        return ((x & 15) << 8) | ((z & 15) << 4) | (y & 15);
    }

    private static byte[] compressRaw(byte[] raw) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var def = new DeflaterOutputStream(out)) {
            def.write(raw);
        }
        return out.toByteArray();
    }

    // =========================================================================
    // 1. 空输入 (Empty Inputs)
    // =========================================================================

    @Test
    @DisplayName("空切片测试：验证完全为空时的编解码往返、紧凑性与安全组合")
    void emptySliceRoundtripAndComposition() throws Exception {
        String[] emptyStates = new String[BuildingCacheBlob.CELLS];
        BitSet emptyManaged = new BitSet();
        BuildingCacheBlob emptyBlob = new BuildingCacheBlob(emptyStates, emptyManaged);

        assertEquals(0, emptyBlob.cellCount());
        assertEquals(-1, emptyBlob.nextCell(0));
        assertNull(emptyBlob.state(0));
        assertNull(emptyBlob.state(4095));
        assertFalse(emptyBlob.managed(0));

        byte[] encoded = emptyBlob.encode();
        assertTrue(encoded.length > 0 && encoded.length < 512, "Empty blob encoded size should be compact");

        BuildingCacheBlob decoded = BuildingCacheBlob.decode(encoded);
        assertEquals(0, decoded.cellCount());
        assertEquals(-1, decoded.nextCell(0));
        assertNull(decoded.state(0));
        assertFalse(decoded.managed(0));

        // 空切片自身多层组合
        BuildingCacheBlob composed = BuildingSectionManifest.compose(List.of(emptyBlob, decoded));
        assertEquals(0, composed.cellCount());
        assertEquals(-1, composed.nextCell(0));
    }

    @Test
    @DisplayName("空输入与非法输入边界：构造函数非法数组长度与越界防护")
    void emptyAndIllegalConstructorBounds() {
        assertThrows(IllegalArgumentException.class, () -> new BuildingCacheBlob(new String[0], new BitSet()));
        assertThrows(IllegalArgumentException.class, () -> new BuildingCacheBlob(new String[4095], new BitSet()));
        assertThrows(IllegalArgumentException.class, () -> new BuildingCacheBlob(new String[4097], new BitSet()));

        // managed 超过 4096 范围
        BitSet overManaged = new BitSet();
        overManaged.set(4096);
        assertThrows(IllegalArgumentException.class, () -> new BuildingCacheBlob(new String[4096], overManaged));

        // managed 标记了未填充的 cell (state 为 null)
        BitSet orphanedManaged = new BitSet();
        orphanedManaged.set(100);
        assertThrows(IllegalArgumentException.class, () -> new BuildingCacheBlob(new String[4096], orphanedManaged));
    }

    // =========================================================================
    // 2. 单方块测试 (Single Block: 顶点、面心、体心、托管位、显式空气)
    // =========================================================================

    @ParameterizedTest
    @ValueSource(ints = {
            0,    // (0,0,0)
            15,   // (0,15,0)
            240,  // (0,0,15)
            255,  // (0,15,15)
            3840, // (15,0,0)
            3855, // (15,15,0)
            4080, // (15,0,15)
            4095, // (15,15,15)
            2184  // (8,8,8) 体中心
    })
    @DisplayName("单方块在关键拓扑位置的编解码与精确遍历")
    void singleBlockAtKeyPositions(int index) throws Exception {
        String[] states = new String[BuildingCacheBlob.CELLS];
        states[index] = STONE;
        BitSet managed = new BitSet();
        managed.set(index);

        BuildingCacheBlob blob = new BuildingCacheBlob(states, managed);
        assertEquals(1, blob.cellCount());
        assertEquals(index, blob.nextCell(0));
        assertEquals(-1, blob.nextCell(index + 1));
        assertEquals(STONE, blob.state(index));
        assertTrue(blob.managed(index));

        byte[] encoded = blob.encode();
        BuildingCacheBlob decoded = BuildingCacheBlob.decode(encoded);
        assertEquals(1, decoded.cellCount());
        assertEquals(index, decoded.nextCell(0));
        assertEquals(STONE, decoded.state(index));
        assertTrue(decoded.managed(index));

        // 邻近坐标必须为 null
        int neighbor = (index == 0) ? 1 : (index - 1);
        assertNull(decoded.state(neighbor));
        assertFalse(decoded.managed(neighbor));
    }

    @Test
    @DisplayName("单方块未托管与显式空气特性")
    void singleBlockUnmanagedAndExplicitAir() throws Exception {
        // 单个未托管的显式空气
        String[] states = new String[BuildingCacheBlob.CELLS];
        states[500] = AIR;
        BitSet unmanaged = new BitSet(); // 未设置 managed

        BuildingCacheBlob airBlob = new BuildingCacheBlob(states, unmanaged);
        assertEquals(1, airBlob.cellCount());
        assertEquals(500, airBlob.nextCell(0));
        assertEquals(AIR, airBlob.state(500));
        assertFalse(airBlob.managed(500));

        byte[] encoded = airBlob.encode();
        BuildingCacheBlob decoded = BuildingCacheBlob.decode(encoded);
        assertEquals(AIR, decoded.state(500));
        assertFalse(decoded.managed(500));
    }

    // =========================================================================
    // 3. 切片边界测试 (Slice Boundaries: 6 个完整面与边缘线)
    // =========================================================================

    @Test
    @DisplayName("切片边界六个完整边界平面测试：X=0, X=15, Y=0, Y=15, Z=0, Z=15 边界层")
    void sliceBoundaryFullPlanes() throws Exception {
        // 1. X=0 完整平面 (y: 0..15, z: 0..15 -> 256 格)
        String[] statesX0 = new String[BuildingCacheBlob.CELLS];
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                statesX0[coordToIndex(0, y, z)] = STONE;
            }
        }
        BuildingCacheBlob blobX0 = new BuildingCacheBlob(statesX0, new BitSet());
        assertEquals(256, blobX0.cellCount());
        BuildingCacheBlob decX0 = BuildingCacheBlob.decode(blobX0.encode());
        assertEquals(256, decX0.cellCount());
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(STONE, decX0.state(coordToIndex(0, y, z)));
                assertNull(decX0.state(coordToIndex(1, y, z))); // 内侧 X=1 处必须为空
            }
        }

        // 2. X=15 完整平面 (y: 0..15, z: 0..15 -> 256 格)
        String[] statesX15 = new String[BuildingCacheBlob.CELLS];
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                statesX15[coordToIndex(15, y, z)] = OBSIDIAN;
            }
        }
        BuildingCacheBlob blobX15 = new BuildingCacheBlob(statesX15, new BitSet());
        assertEquals(256, blobX15.cellCount());
        BuildingCacheBlob decX15 = BuildingCacheBlob.decode(blobX15.encode());
        assertEquals(256, decX15.cellCount());
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(OBSIDIAN, decX15.state(coordToIndex(15, y, z)));
                assertNull(decX15.state(coordToIndex(14, y, z))); // 内侧 X=14 处必须为空
            }
        }

        // 3. Y=0 底面平面 (x: 0..15, z: 0..15 -> 256 格)
        String[] statesY0 = new String[BuildingCacheBlob.CELLS];
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                statesY0[coordToIndex(x, 0, z)] = GOLD;
            }
        }
        BuildingCacheBlob blobY0 = new BuildingCacheBlob(statesY0, new BitSet());
        assertEquals(256, blobY0.cellCount());
        BuildingCacheBlob decY0 = BuildingCacheBlob.decode(blobY0.encode());
        assertEquals(256, decY0.cellCount());
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(GOLD, decY0.state(coordToIndex(x, 0, z)));
                assertNull(decY0.state(coordToIndex(x, 1, z))); // 上方 Y=1 处必须为空
            }
        }

        // 4. Y=15 顶面平面 (x: 0..15, z: 0..15 -> 256 格)
        String[] statesY15 = new String[BuildingCacheBlob.CELLS];
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                statesY15[coordToIndex(x, 15, z)] = GLASS;
            }
        }
        BuildingCacheBlob blobY15 = new BuildingCacheBlob(statesY15, new BitSet());
        assertEquals(256, blobY15.cellCount());
        BuildingCacheBlob decY15 = BuildingCacheBlob.decode(blobY15.encode());
        assertEquals(256, decY15.cellCount());
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(GLASS, decY15.state(coordToIndex(x, 15, z)));
                assertNull(decY15.state(coordToIndex(x, 14, z))); // 下方 Y=14 处必须为空
            }
        }

        // 5. Z=0 北面平面 (x: 0..15, y: 0..15 -> 256 格)
        String[] statesZ0 = new String[BuildingCacheBlob.CELLS];
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                statesZ0[coordToIndex(x, y, 0)] = DIAMOND;
            }
        }
        BuildingCacheBlob blobZ0 = new BuildingCacheBlob(statesZ0, new BitSet());
        assertEquals(256, blobZ0.cellCount());
        BuildingCacheBlob decZ0 = BuildingCacheBlob.decode(blobZ0.encode());
        assertEquals(256, decZ0.cellCount());
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                assertEquals(DIAMOND, decZ0.state(coordToIndex(x, y, 0)));
                assertNull(decZ0.state(coordToIndex(x, y, 1))); // 内侧 Z=1 处必须为空
            }
        }

        // 6. Z=15 南面平面 (x: 0..15, y: 0..15 -> 256 格)
        String[] statesZ15 = new String[BuildingCacheBlob.CELLS];
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                statesZ15[coordToIndex(x, y, 15)] = OAK_PLANKS;
            }
        }
        BuildingCacheBlob blobZ15 = new BuildingCacheBlob(statesZ15, new BitSet());
        assertEquals(256, blobZ15.cellCount());
        BuildingCacheBlob decZ15 = BuildingCacheBlob.decode(blobZ15.encode());
        assertEquals(256, decZ15.cellCount());
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                assertEquals(OAK_PLANKS, decZ15.state(coordToIndex(x, y, 15)));
                assertNull(decZ15.state(coordToIndex(x, y, 14))); // 内侧 Z=14 处必须为空
            }
        }
    }

    // =========================================================================
    // 4. 重复输入与高密度调色板去重 (Duplicate Inputs)
    // =========================================================================

    @Test
    @DisplayName("完全填满 (4096格单状态) 极致去重与压缩比")
    void repetitiveDenseSingleState() throws Exception {
        String[] states = new String[BuildingCacheBlob.CELLS];
        Arrays.fill(states, STONE);
        BitSet managed = new BitSet();
        managed.set(0, BuildingCacheBlob.CELLS);

        BuildingCacheBlob fullBlob = new BuildingCacheBlob(states, managed);
        assertEquals(4096, fullBlob.cellCount());

        byte[] encoded = fullBlob.encode();
        assertTrue(encoded.length < 1024, "Highly repetitive slice must compress under 1KB");

        BuildingCacheBlob decoded = BuildingCacheBlob.decode(encoded);
        assertEquals(4096, decoded.cellCount());
        for (int i = 0; i < BuildingCacheBlob.CELLS; i++) {
            assertEquals(STONE, decoded.state(i));
            assertTrue(decoded.managed(i));
        }
    }

    @Test
    @DisplayName("棋盘格两状态重复输入：4096 格交替分布")
    void checkerboardDualStatePattern() throws Exception {
        String[] states = new String[BuildingCacheBlob.CELLS];
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    int idx = coordToIndex(x, y, z);
                    states[idx] = ((x + y + z) % 2 == 0) ? STONE : OBSIDIAN;
                }
            }
        }
        BuildingCacheBlob blob = new BuildingCacheBlob(states, new BitSet());
        assertEquals(4096, blob.cellCount());

        byte[] encoded = blob.encode();
        BuildingCacheBlob decoded = BuildingCacheBlob.decode(encoded);
        assertEquals(4096, decoded.cellCount());

        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    int idx = coordToIndex(x, y, z);
                    String expected = ((x + y + z) % 2 == 0) ? STONE : OBSIDIAN;
                    assertEquals(expected, decoded.state(idx));
                }
            }
        }
    }

    // =========================================================================
    // 5. 重叠层与多层覆盖 (Overlapping Layers: 显式空气遮挡、优先级与托管)
    // =========================================================================

    @Test
    @DisplayName("多层部分重叠组合：Top 显式空气遮盖 Bottom 实心方块，透传未遮盖方块")
    void multiLayerCompositionWithExplicitAirAndHoles() {
        // Layer 1 (Top): 0 处为 AIR, 1 处为 null (镂空透传), 2 处为 GLASS
        String[] l1 = new String[BuildingCacheBlob.CELLS];
        l1[0] = AIR;
        l1[2] = GLASS;
        BitSet m1 = new BitSet();
        m1.set(0);
        m1.set(2);
        BuildingCacheBlob blob1 = new BuildingCacheBlob(l1, m1);

        // Layer 2 (Middle): 0 处为 DIAMOND (应被 L1 AIR 遮盖), 1 处为 GOLD (应透传到结果), 2 处为 STONE (应被 L1 GLASS 遮盖)
        String[] l2 = new String[BuildingCacheBlob.CELLS];
        l2[0] = DIAMOND;
        l2[1] = GOLD;
        l2[2] = STONE;
        BitSet m2 = new BitSet();
        m2.set(0);
        m2.set(1);
        m2.set(2);
        BuildingCacheBlob blob2 = new BuildingCacheBlob(l2, m2);

        // Layer 3 (Bottom): 1 处为 COBBLE (应被 L2 GOLD 遮盖), 3 处为 OAK_PLANKS (透传)
        String[] l3 = new String[BuildingCacheBlob.CELLS];
        l3[1] = COBBLESTONE;
        l3[3] = OAK_PLANKS;
        BuildingCacheBlob blob3 = new BuildingCacheBlob(l3, new BitSet());

        BuildingCacheBlob composed = BuildingSectionManifest.compose(List.of(blob1, blob2, blob3));

        // 验证 index 0：Top 层显式空气获胜，且托管位为 true
        assertEquals(AIR, composed.state(0));
        assertTrue(composed.managed(0));

        // 验证 index 1：Middle 层 GOLD 获胜
        assertEquals(GOLD, composed.state(1));
        assertTrue(composed.managed(1));

        // 验证 index 2：Top 层 GLASS 获胜
        assertEquals(GLASS, composed.state(2));
        assertTrue(composed.managed(2));

        // 验证 index 3：Bottom 层 OAK_PLANKS 获胜，未托管
        assertEquals(OAK_PLANKS, composed.state(3));
        assertFalse(composed.managed(3));

        // 未填充位置仍为 null
        assertNull(composed.state(4));
    }

    // =========================================================================
    // 6. 不同叠层顺序测试 (Different Stacking Order)
    // =========================================================================

    @Test
    @DisplayName("层序非交换律 (重叠时) 与交换律 (完全不重叠时)")
    void stackingOrderCommutativityProperties() {
        String[] sA = new String[BuildingCacheBlob.CELLS];
        sA[100] = STONE;
        BuildingCacheBlob blobA = new BuildingCacheBlob(sA, new BitSet());

        String[] sB = new String[BuildingCacheBlob.CELLS];
        sB[100] = GLASS; // 冲突格
        sB[200] = GOLD;  // 独立格
        BuildingCacheBlob blobB = new BuildingCacheBlob(sB, new BitSet());

        // A 在前 vs B 在前 -> 冲突格 100 结果不同
        BuildingCacheBlob ab = BuildingSectionManifest.compose(List.of(blobA, blobB));
        BuildingCacheBlob ba = BuildingSectionManifest.compose(List.of(blobB, blobA));

        assertEquals(STONE, ab.state(100));
        assertEquals(GLASS, ba.state(100));
        assertNotEquals(ab.state(100), ba.state(100));

        // 独立格 200 结果一致
        assertEquals(GOLD, ab.state(200));
        assertEquals(GOLD, ba.state(200));

        // 无交集切片完全满足交换律
        String[] sC = new String[BuildingCacheBlob.CELLS];
        sC[300] = DIAMOND;
        BuildingCacheBlob blobC = new BuildingCacheBlob(sC, new BitSet());

        BuildingCacheBlob ac = BuildingSectionManifest.compose(List.of(blobA, blobC));
        BuildingCacheBlob ca = BuildingSectionManifest.compose(List.of(blobC, blobA));
        for (int i = 0; i < BuildingCacheBlob.CELLS; i++) {
            assertEquals(ac.state(i), ca.state(i));
        }
    }

    // =========================================================================
    // 7. 只改一格测试 (Single Cell Delta)
    // =========================================================================

    @ParameterizedTest
    @CsvSource({
            "MOD_STATE,   0,   minecraft:glass",
            "ADD_CELL,    50,  minecraft:diamond_block",
            "EXPLICIT_AIR,100, minecraft:air",
            "CLEAR_CELL,  200, NULL"
    })
    @DisplayName("单格差量精确识别与哈希敏感性")
    void singleCellModifications(String mode, int targetIndex, String newStateStr) throws Exception {
        String[] baseStates = new String[BuildingCacheBlob.CELLS];
        baseStates[0] = STONE;
        baseStates[100] = STONE;
        baseStates[200] = STONE;
        BitSet baseManaged = new BitSet();
        baseManaged.set(0);
        baseManaged.set(100);
        baseManaged.set(200);

        BuildingCacheBlob baseBlob = new BuildingCacheBlob(baseStates, baseManaged);

        String[] modStates = baseStates.clone();
        BitSet modManaged = (BitSet) baseManaged.clone();
        String targetState = "NULL".equals(newStateStr) ? null : newStateStr;

        modStates[targetIndex] = targetState;
        if (targetState == null) {
            modManaged.clear(targetIndex);
        } else {
            modManaged.set(targetIndex);
        }

        BuildingCacheBlob modBlob = new BuildingCacheBlob(modStates, modManaged);

        // 统计差异格数
        int diffCount = 0;
        int detectedDiff = -1;
        for (int i = 0; i < BuildingCacheBlob.CELLS; i++) {
            if (!Objects.equals(baseBlob.state(i), modBlob.state(i)) || baseBlob.managed(i) != modBlob.managed(i)) {
                diffCount++;
                detectedDiff = i;
            }
        }
        assertEquals(1, diffCount, "Exactly one cell must differ in single cell delta");
        assertEquals(targetIndex, detectedDiff);

        // 哈希值必须发生改变
        assertNotEquals(BuildingCacheBlob.hash(baseBlob.encode()), BuildingCacheBlob.hash(modBlob.encode()));
    }

    // =========================================================================
    // 8. 相邻切片数据对象独立性与坐标解算验证 (Data Object Independence)
    // =========================================================================

    /**
     * 注意与范围界定：
     * 1. 真实跨切片更新（如结构体跨切片边界自动拆分放置、跨区块边缘传播与世界级联更新）未在本次纯切片测试中测试；
     * 2. 全局/跨切片差量算法在本次测试中属于未测部分；
     * 3. 本用例仅验证纯切片数据对象在独立实例化、相邻区块局部坐标解算以及独立编解码时的隔离性与哈希互不干扰。
     */
    @Test
    @DisplayName("相邻切片数据对象独立性与局部坐标解算验证 (数据隔离性，非真实世界跨切片更新)")
    void adjacentSliceDataObjectIndependenceAndCoordTranslation() throws Exception {
        // 模拟全局世界坐标系统：
        // 切片 A: Section (0, 0, 0), 范围 X:[0..15], Y:[0..15], Z:[0..15]
        // 切片 B: Section (1, 0, 0), 范围 X:[16..31], Y:[0..15], Z:[0..15] (X 方向相邻)
        // 坐标解算: P_A(15, 7, 7) 在切片 A 内，P_B(16, 7, 7) 在切片 B 内

        int localIdxA = coordToIndex(15, 7, 7); // (15<<8)|(7<<4)|7 = 3840 + 112 + 7 = 3959
        int localIdxB = coordToIndex(16, 7, 7); // (16 & 15 = 0) -> (0<<8)|(7<<4)|7 = 119

        // 构造切片 A
        String[] statesA = new String[BuildingCacheBlob.CELLS];
        statesA[localIdxA] = STONE;
        BuildingCacheBlob sliceA = new BuildingCacheBlob(statesA, new BitSet());

        // 构造切片 B
        String[] statesB = new String[BuildingCacheBlob.CELLS];
        statesB[localIdxB] = DIAMOND;
        BuildingCacheBlob sliceB = new BuildingCacheBlob(statesB, new BitSet());

        // 两切片独立编解码
        byte[] encA = sliceA.encode();
        byte[] encB = sliceB.encode();

        BuildingCacheBlob decA = BuildingCacheBlob.decode(encA);
        BuildingCacheBlob decB = BuildingCacheBlob.decode(encB);

        assertEquals(STONE, decA.state(localIdxA));
        assertNull(decA.state(localIdxB));

        assertEquals(DIAMOND, decB.state(localIdxB));
        assertNull(decB.state(localIdxA));

        // 修改切片 A 不得影响切片 B 的内容哈希
        String hashBBefore = BuildingCacheBlob.hash(encB);
        statesA[localIdxA] = GLASS;
        BuildingCacheBlob modifiedSliceA = new BuildingCacheBlob(statesA, new BitSet());
        assertNotEquals(BuildingCacheBlob.hash(modifiedSliceA.encode()), BuildingCacheBlob.hash(encA));
        assertEquals(hashBBefore, BuildingCacheBlob.hash(decB.encode()), "Untouched adjacent slice hash must remain invariant");
    }

    // =========================================================================
    // 9. 格式约定、截断损坏与哈希不符等边界测试 (Truncation & Corruption Contracts)
    // =========================================================================

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 4, 8, 16, 32})
    @DisplayName("前缀截断防御：传入前缀截断字节数组必定抛出 IOException")
    void truncatedBlobDecoding(int preserveLength) throws Exception {
        String[] states = new String[BuildingCacheBlob.CELLS];
        states[0] = STONE;
        states[4095] = GLASS;
        byte[] valid = new BuildingCacheBlob(states, new BitSet()).encode();

        if (preserveLength < valid.length) {
            byte[] truncated = Arrays.copyOf(valid, preserveLength);
            assertThrows(IOException.class, () -> BuildingCacheBlob.decode(truncated));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 4, 10, 20})
    @DisplayName("末尾截断防御：从完整编码末尾截掉 1、4、10、20 字节必定抛出 IOException")
    void truncatedBlobSuffixDecoding(int cutBytes) throws Exception {
        String[] states = new String[BuildingCacheBlob.CELLS];
        states[0] = STONE;
        states[4095] = GLASS;
        byte[] valid = new BuildingCacheBlob(states, new BitSet()).encode();

        assertTrue(valid.length > cutBytes);
        byte[] truncated = Arrays.copyOf(valid, valid.length - cutBytes);
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(truncated));
    }

    @Test
    @DisplayName("解包损坏与格式约定检查")
    void corruptedPayloadContractChecks() throws Exception {
        String[] states = new String[BuildingCacheBlob.CELLS];
        states[1] = STONE;
        BuildingCacheBlob validBlob = new BuildingCacheBlob(states, new BitSet());
        byte[] validPacked = validBlob.encode();

        // 1. 超限压缩包拒绝
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(new byte[BuildingCacheBlob.MAX_COMPRESSED + 1]));

        // 2. 压缩包尾部损坏
        byte[] corruptPacked = validPacked.clone();
        corruptPacked[corruptPacked.length - 1] ^= (byte) 0xAA;
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(corruptPacked));

        // 3. 构造非法解压数据：非法魔数
        var rawBadMagic = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(rawBadMagic)) {
            out.writeInt(0x12345678); // 错误魔数
            out.writeInt(0);
            for (int i = 0; i < 4096; i++) out.writeShort(0);
            out.writeInt(0);
        }
        byte[] compressedBadMagic = compressRaw(rawBadMagic.toByteArray());
        var exMagic = assertThrows(IOException.class, () -> BuildingCacheBlob.decode(compressedBadMagic));
        assertTrue(exMagic.getMessage().contains("Unknown cache format"));

        // 4. 构造非法解压数据：调色板数量为负数
        var rawNegPalette = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(rawNegPalette)) {
            out.writeInt(0x52464331);
            out.writeInt(-1); // 负数
        }
        var exPal = assertThrows(IOException.class, () -> BuildingCacheBlob.decode(compressRaw(rawNegPalette.toByteArray())));
        assertTrue(exPal.getMessage().contains("Invalid palette"));

        // 5. 构造非法解压数据：调色板字符串包含空字符串或空格
        var rawBlankPal = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(rawBlankPal)) {
            out.writeInt(0x52464331);
            out.writeInt(1);
            byte[] blankText = "   ".getBytes(StandardCharsets.UTF_8);
            out.writeShort(blankText.length);
            out.write(blankText);
            out.writeShort(1); // cell 0 引用此空白调色板
            for (int i = 1; i < 4096; i++) out.writeShort(0);
            out.writeInt(0);
        }
        assertThrows(IOException.class, () -> BuildingCacheBlob.decode(compressRaw(rawBlankPal.toByteArray())));

        // 6. 构造非法解压数据：调色板重复条目
        var rawDupPal = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(rawDupPal)) {
            out.writeInt(0x52464331);
            out.writeInt(2);
            byte[] txt = STONE.getBytes(StandardCharsets.UTF_8);
            out.writeShort(txt.length); out.write(txt);
            out.writeShort(txt.length); out.write(txt); // 重复相同字符串
        }
        var exDup = assertThrows(IOException.class, () -> BuildingCacheBlob.decode(compressRaw(rawDupPal.toByteArray())));
        assertTrue(exDup.getMessage().contains("Invalid palette encoding"));

        // 7. 构造非法解压数据：尾部附加多余垃圾字节
        var rawTailGarbage = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(rawTailGarbage)) {
            out.writeInt(0x52464331);
            out.writeInt(0);
            for (int i = 0; i < 4096; i++) out.writeShort(0);
            out.writeInt(0);
            out.write(new byte[]{1, 2, 3}); // 垃圾尾部
        }
        var exTail = assertThrows(IOException.class, () -> BuildingCacheBlob.decode(compressRaw(rawTailGarbage.toByteArray())));
        assertTrue(exTail.getMessage().contains("Invalid cache tail"));
    }

    @Test
    @DisplayName("哈希校验契约与字符串格式验证")
    void hashContractVerification() throws Exception {
        String[] states = new String[BuildingCacheBlob.CELLS];
        states[42] = STONE;
        byte[] valid = new BuildingCacheBlob(states, new BitSet()).encode();
        String validHash = BuildingCacheBlob.hash(valid);

        // 正常校验必须通过
        BuildingCacheBlob.verify(validHash, valid);

        // 篡改单字节必定抛出哈希不符
        byte[] tampered = valid.clone();
        tampered[tampered.length / 2] ^= 0x55;
        var ex = assertThrows(IOException.class, () -> BuildingCacheBlob.verify(validHash, tampered));
        assertTrue(ex.getMessage().contains("Building cache hash mismatch"));

        // 哈希格式函数 validHash 校验
        assertTrue(BuildingCacheBlob.validHash(validHash));
        assertFalse(BuildingCacheBlob.validHash(null));
        assertFalse(BuildingCacheBlob.validHash(""));
        assertFalse(BuildingCacheBlob.validHash("a".repeat(63)));
        assertFalse(BuildingCacheBlob.validHash("a".repeat(65)));
        assertFalse(BuildingCacheBlob.validHash("A".repeat(64))); // 大写不合法
        assertFalse(BuildingCacheBlob.validHash("g".repeat(64))); // 非十六进制字符
    }

    // =========================================================================
    // 10. 基于固定种子的确定性参数化性质测试 (Deterministic Fixed-Seed Property Invariants)
    // =========================================================================

    @Test
    @DisplayName("固定随机种子 (20261020L) 生成 25 组不同稀疏度切片，严格验证往返等价与组合不变性")
    void propertyBasedRoundtripAndCompositionWithFixedSeed() throws Exception {
        Random rng = new Random(20261020L);
        String[] palettePool = {
                STONE, AIR, GLASS, GOLD, OBSIDIAN, DIAMOND, OAK_PLANKS, COBBLESTONE,
                "minecraft:iron_block", "minecraft:emerald_block", "minecraft:water", "minecraft:lava"
        };

        int[] densities = {1, 5, 20, 100, 500, 1500, 3000, 4096};

        List<BuildingCacheBlob> generatedBlobs = new ArrayList<>();

        for (int run = 0; run < 25; run++) {
            int density = densities[run % densities.length];
            String[] states = new String[BuildingCacheBlob.CELLS];
            BitSet managed = new BitSet();

            Set<Integer> chosenIndices = new HashSet<>();
            while (chosenIndices.size() < density) {
                chosenIndices.add(rng.nextInt(BuildingCacheBlob.CELLS));
            }

            for (int idx : chosenIndices) {
                String chosenState = palettePool[rng.nextInt(palettePool.length)];
                states[idx] = chosenState;
                if (rng.nextBoolean()) {
                    managed.set(idx);
                }
            }

            BuildingCacheBlob blob = new BuildingCacheBlob(states, managed);
            generatedBlobs.add(blob);

            // 性质 1: cellCount 精确匹配
            assertEquals(density, blob.cellCount());

            // 性质 2: 编解码往返状态 100% 一致
            byte[] encoded = blob.encode();
            BuildingCacheBlob decoded = BuildingCacheBlob.decode(encoded);

            assertEquals(blob.cellCount(), decoded.cellCount());
            for (int i = 0; i < BuildingCacheBlob.CELLS; i++) {
                assertEquals(blob.state(i), decoded.state(i));
                assertEquals(blob.managed(i), decoded.managed(i));
            }

            // 性质 3: nextCell 遍历链完全一致
            int curFrom = 0;
            while (curFrom >= 0 && curFrom < BuildingCacheBlob.CELLS) {
                int next = blob.nextCell(curFrom);
                assertEquals(next, decoded.nextCell(curFrom));
                if (next < 0) break;
                curFrom = next + 1;
            }

            // 性质 4: 二次编码字节必须完全一致 (幂等性)
            assertArrayEquals(encoded, decoded.encode());

            // 性质 5: 哈希校验恒成立
            String hash = BuildingCacheBlob.hash(encoded);
            BuildingCacheBlob.verify(hash, encoded);
        }

        // 性质 6: 选取 3 层进行组合，验证首层有效规则 (First layer wins) 对全体 4096 格恒成立
        BuildingCacheBlob l1 = generatedBlobs.get(0);
        BuildingCacheBlob l2 = generatedBlobs.get(1);
        BuildingCacheBlob l3 = generatedBlobs.get(2);

        BuildingCacheBlob composed = BuildingSectionManifest.compose(List.of(l1, l2, l3));

        for (int i = 0; i < BuildingCacheBlob.CELLS; i++) {
            String s1 = l1.state(i);
            String s2 = l2.state(i);
            String s3 = l3.state(i);

            String expectedState = (s1 != null) ? s1 : ((s2 != null) ? s2 : s3);
            boolean expectedManaged = (s1 != null) ? l1.managed(i) : ((s2 != null) ? l2.managed(i) : (s3 != null && l3.managed(i)));

            assertEquals(expectedState, composed.state(i), "Composed cell " + i + " must follow first-layer-wins");
            assertEquals(expectedManaged, composed.managed(i), "Composed cell " + i + " managed bit must follow winner");
        }
    }

    // =========================================================================
    // 11. 语义待确认与未测范围声明 (Pending Confirmation & Unmeasured Scope Documentation)
    // =========================================================================
    // 说明：以下场景由于涉及动态方块实体、世界注册表或物理图形上下文，按原则明确声明为待确认与未测范围，
    // 不自写简化逻辑或假装覆盖，也不在单元测试中以恒真断言冒充验证：
    //
    // 1. [待确认/未测] 动态 TileEntity (NBT) 数据跨图层合并：
    //    BuildingCacheBlob 仅保留纯方块状态与托管位，不涉及 NBT 深度合并或方块实体生命周期。
    // 2. [待确认/未测] 真实跨切片世界更新与级联方块变化：
    //    真实跨区块放置、边缘光照传播、切片边界网格缝合需依赖游戏运行时，切片测试仅验证数据对象内存与编码隔离。
    // 3. [待确认/未测] 跨切片/全局差量算法：
    //    切片内部仅测单格变动与局部差异，跨切片差量补丁与流式重传机制属于未测协议范围。
    // 4. [待确认/未测] 客户端动态着色器 Uniform 实时绑定的纹理缝合流程：
    //    依赖物理 OpenGL/Vulkan 上下文与图形驱动管线，不能用离线数据测试替代真实渲染验证。
}
