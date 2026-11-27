package com.reality.common.creator.building;

import java.io.IOException;
import java.util.Map;

/** Platform-derived save-time artifacts. Implementations receive immutable saved
 * entries on the existing IO lane, never a live world. Bytes live in the same PAK;
 * auxiliary failure must not make committed structural data unreadable. */
public interface BuildingPreparedExtras {
    BuildingPreparedExtras NONE=new BuildingPreparedExtras(){};
    default int version(){return 0;}
    default Map<String,byte[]> prepare(BuildingSceneStore.Entry entry)throws IOException{return Map.of();}
    default void loaded(BuildingSceneStore.Entry entry,Map<String,byte[]> contents)throws IOException{}
}
