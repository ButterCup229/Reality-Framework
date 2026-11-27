package com.reality.common.creator.building;

import com.reality.common.creator.building.BuildingScene.Box;
import com.reality.common.creator.building.BuildingScene.Cell;
import com.reality.common.creator.building.BuildingScene.Pos;
import com.reality.common.creator.building.BuildingScene.ProjectionSlice;
import com.reality.common.creator.building.BuildingScene.Recording;
import java.util.HashMap;

/** Copies recorded structural cells. Projected air outside the recording and live container data are not part of a card copy. */
final class BuildingCardCopy {
    private BuildingCardCopy() {}

    static Recording capture(Recording destination, String target, Box targetBox, Recording source, String from, Box sourceBox) {
        var originals = new HashMap<String, BuildingCellMap.Slice>();
        var edits = new HashMap<String, BuildingCellMap.Slice>();
        for (var entry : source.projectionSlices(from).entrySet()) {
            var key = entry.getKey();
            var section = Pos.parse(key);
            if (!intersects(sourceBox, section) || !intersects(targetBox, section)) continue;
            var layer = entry.getValue();
            var original = (BuildingCellMap.Slice) layer.original();
            if (covers(targetBox, section) && covers(sourceBox, section) && covers(layer.box(), section)) {
                var stored = layer.same() ? layer.first() : layer.selected();
                // Stored edits are a subset of the original recording. Equal cardinality means every recorded coordinate is explicit.
                if (stored instanceof BuildingCellMap.Slice cells && cells.size() == original.size()) {
                    originals.put(key, original);
                    edits.put(key, cells);
                    continue;
                }
                if (layer.same() && stored.isEmpty() && !layer.firstEmpty()) {
                    originals.put(key, original);
                    edits.put(key, original);
                    continue;
                }
            }
            if (original.size() < 128) {
                var values = new HashMap<String, Cell>();
                var actual = new HashMap<String, Cell>();
                layer.visit((pos, value) -> {
                    if (sourceBox.contains(pos) && targetBox.contains(pos)) {
                        String cell = pos.key();
                        values.put(cell, value);
                        actual.put(cell, original.get(cell));
                    }
                });
                if (!values.isEmpty()) {
                    edits.putAll(BuildingCellMap.copyOf(values).storageSlices());
                    if (values.size() == original.size()) originals.put(key, original);
                    else originals.putAll(BuildingCellMap.copyOf(actual).storageSlices());
                }
                continue;
            }
            // The bulk projection is in x/z/y order. Compact storage takes x/y/z and distinguishes missing cells from air.
            var values = layer.localCells(section);
            BuildingProjectionCells.clip(values, section, sourceBox);
            BuildingProjectionCells.clip(values, section, targetBox);
            var min = new Pos(section.x() << 4, section.y() << 4, section.z() << 4);
            var copied = compactLocal(min, values);
            if (copied.isEmpty()) continue;
            edits.put(key, copied);
            if (copied.size() == original.size()) originals.put(key, original);
            else {
                var actual = original.localCells(section);
                for (int i = 0; i < actual.length; i++) if (values[i] == null) actual[i] = null;
                originals.put(key, compactLocal(min, actual));
            }
        }
        return destination.capture(target, BuildingCellMap.fromSlices(originals), BuildingCellMap.fromSlices(edits));
    }

    private static BuildingCellMap.Slice compactLocal(Pos min, Cell[] local) {
        var storage = new Cell[4096];
        for (int i = 0; i < storage.length; i++) storage[(i & 0xf00) | ((i & 15) << 4) | ((i >> 4) & 15)] = local[i];
        return BuildingCellMap.Slice.compact(min, storage);
    }

    private static boolean intersects(Box box, Pos section) {
        int x = section.x() << 4, y = section.y() << 4, z = section.z() << 4;
        return x <= box.max().x() && x + 15 >= box.min().x() && y <= box.max().y() && y + 15 >= box.min().y()
                && z <= box.max().z() && z + 15 >= box.min().z();
    }

    private static boolean covers(Box box, Pos section) {
        int x = section.x() << 4, y = section.y() << 4, z = section.z() << 4;
        return box.min().x() <= x && x + 15 <= box.max().x() && box.min().y() <= y && y + 15 <= box.max().y()
                && box.min().z() <= z && z + 15 <= box.max().z();
    }
}
