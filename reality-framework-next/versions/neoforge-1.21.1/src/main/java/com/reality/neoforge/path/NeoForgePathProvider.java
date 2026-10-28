package com.reality.neoforge.path;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.path.ClientPaths;
import com.reality.core.path.RealityPathService;
import com.reality.core.path.WorldPaths;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * NeoForge 1.21.1 adapter bridging Minecraft platform paths with RealityPathService.
 */
public class NeoForgePathProvider {
    private final RealityPathService pathService;

    public NeoForgePathProvider() {
        this(new DefaultRealityPathService());
    }

    public NeoForgePathProvider(RealityPathService pathService) {
        this.pathService = Objects.requireNonNull(pathService, "pathService must not be null");
    }

    public WorldPaths resolveWorldPaths(MinecraftServer server) {
        Objects.requireNonNull(server, "server must not be null");
        Path worldDir = server.getWorldPath(LevelResource.ROOT);
        return pathService.resolveWorldPaths(worldDir);
    }

    public ClientPaths resolveClientPaths() {
        Path gameDir = FMLPaths.GAMEDIR.get();
        return pathService.resolveClientPaths(gameDir);
    }

    /**
     * Resolves and provisions the client boundary in one operation. The Path overload
     * keeps the platform bridge independently testable without a running client.
     */
    public ClientPaths provisionClientDirectories() throws IOException {
        return provisionClientDirectories(FMLPaths.GAMEDIR.get());
    }

    public ClientPaths provisionClientDirectories(Path gameDir) throws IOException {
        ClientPaths paths = pathService.resolveClientPaths(Objects.requireNonNull(gameDir, "gameDir must not be null"));
        pathService.ensureClientDirectoriesExist(paths);
        return paths;
    }

    public void ensureWorldDirectoriesExist(WorldPaths paths) throws IOException {
        pathService.ensureWorldDirectoriesExist(paths);
    }

    public void ensureClientDirectoriesExist(ClientPaths paths) throws IOException {
        pathService.ensureClientDirectoriesExist(paths);
    }

    public RealityPathService getPathService() {
        return pathService;
    }
}
