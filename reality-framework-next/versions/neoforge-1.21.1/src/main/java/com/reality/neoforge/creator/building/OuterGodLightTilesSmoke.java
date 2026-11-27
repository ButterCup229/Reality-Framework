package com.reality.neoforge.creator.building;

import java.io.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Isolated light experiment. Workers own their voxel arrays; results never mutate a live light engine. */
final class OuterGodLightTilesSmoke {
    record Tile(long key, byte[] input, byte[] block, byte[] sky) {}
    record Result(long key, byte[] block, byte[] sky, long cpu, long ended) {}
    private static final int CELLS = 4096;
    static void save(Path path, List<Tile> tiles) throws IOException {
        try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path)))) {
            out.writeInt(tiles.size());
            for (var t : tiles) { out.writeLong(t.key); out.write(t.input); out.write(t.block); out.write(t.sky); }
        }
    }

    static Result solve(Tile tile) {
        var bean=ManagementFactory.getThreadMXBean();
        long before=bean.getCurrentThreadCpuTime();
        byte[] b=propagate(tile.input,CELLS),s=propagate(tile.input,CELLS*2);
        return new Result(tile.key,b,s,bean.getCurrentThreadCpuTime()-before,System.nanoTime());
    }
    private static byte[] propagate(byte[] input,int seed){
        byte[] values=Arrays.copyOfRange(input,seed,seed+CELLS);
        // Levels strictly decrease along interior diffusion edges. A direct sky source
        // has already seeded 15 at every eligible height. Shape-dependent states were excluded.
        for(int level=15;level>1;level--){
            for(int i=0;i<CELLS;i++){
                if(values[i]!=level)continue;
                int x=i>>>8,z=(i>>>4)&15,y=i&15;
                if(x>0)spread(input,values,i-256,level);if(x<15)spread(input,values,i+256,level);
                if(z>0)spread(input,values,i-16,level);if(z<15)spread(input,values,i+16,level);
                if(y>0)spread(input,values,i-1,level);if(y<15)spread(input,values,i+1,level);
            }
        }
        byte[] packed=new byte[CELLS/2];
        for(int i=0;i<CELLS;i+=2)packed[i/2]=(byte)(values[i]|values[i+1]<<4);
        return packed;
    }
    private static void spread(byte[] costs,byte[] values,int target,int level){
        int light=level-costs[target];
        if(light>values[target])values[target]=(byte)light;
    }
    private OuterGodLightTilesSmoke() {}
}
