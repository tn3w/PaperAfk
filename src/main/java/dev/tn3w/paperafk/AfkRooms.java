package dev.tn3w.paperafk;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

final class AfkRooms {
    private static final int FLOOR_HEIGHT = 100;
    private static final int MINIMUM_SIZE = 8;
    private static final BlockFace[] SKYLIGHT = {
        BlockFace.SELF, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private final Map<UUID, Location> rooms = new HashMap<>();
    private final World world;
    private final int size;
    private final int distance;

    AfkRooms(String worldName, int size, int distance) throws IOException {
        this.size = Math.max(size, MINIMUM_SIZE);
        this.distance = Math.max(distance, this.size + 16);
        this.world = recreateWorld(worldName);
    }

    World world() {
        return world;
    }

    Location roomFor(UUID playerId) {
        return rooms.computeIfAbsent(playerId, id -> build(rooms.size() * distance));
    }

    Block jukeboxFor(UUID playerId) {
        return roomFor(playerId).clone().add(2 - size / 2, -1, 2 - size / 2).getBlock();
    }

    private static World recreateWorld(String worldName) throws IOException {
        World existing = Bukkit.getWorld(worldName);
        if (existing != null) Bukkit.unloadWorld(existing, false);
        deleteRecursively(Bukkit.getWorldContainer().toPath().resolve(worldName));

        World world = new WorldCreator(worldName).generator(new ChunkGenerator() {
            @Override
            public void generateNoise(
                    WorldInfo info, Random random, int x, int z, ChunkData data) {}
        }).createWorld();

        world.setSpawnLocation(0, FLOOR_HEIGHT + 1, 0);
        world.setPVP(false);
        world.setTime(6000);
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        return world;
    }

    private static void deleteRecursively(Path folder) throws IOException {
        if (!Files.exists(folder)) return;
        try (Stream<Path> paths = Files.walk(folder)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    private Location build(int originX) {
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                buildColumn(originX, x, z);
            }
        }

        int center = size / 2;
        for (int x = size / 4; x < size * 3 / 4; x++) {
            for (int z = size / 4; z < size * 3 / 4; z++) {
                set(originX + x, 1, z, Material.LIGHT_BLUE_CARPET);
            }
        }
        for (BlockFace face : SKYLIGHT) {
            int x = originX + center + face.getModX();
            set(x, 4, center + face.getModZ(), Material.GLASS);
        }
        lantern(originX + center, 3, center, Material.LANTERN, true);

        stairs(originX + size - 2, 2, BlockFace.EAST);
        stairs(originX + size - 2, 3, BlockFace.EAST);
        set(originX + size - 3, 1, 2, Material.SPRUCE_PLANKS);
        lantern(originX + size - 3, 2, 2, Material.LANTERN, false);

        for (int x = size - 3; x <= size - 2; x++) {
            set(originX + x, 1, size - 2, Material.BOOKSHELF);
            set(originX + x, 2, size - 2, Material.BOOKSHELF);
        }
        set(originX + size - 4, 1, size - 2, Material.DARK_OAK_PLANKS);
        lantern(originX + size - 4, 2, size - 2, Material.SOUL_LANTERN, false);
        stairs(originX + size - 4, size - 3, BlockFace.NORTH);

        set(originX + 3, 1, size - 2, Material.MOSS_BLOCK);
        set(originX + 3, 2, size - 2, Material.FERN);
        set(originX + center, 1, center, Material.SPRUCE_FENCE);
        set(originX + center, 2, center, Material.DARK_OAK_PRESSURE_PLATE);
        set(originX + 2, 1, 2, Material.JUKEBOX);
        set(originX + 2, 1, 3, Material.ENDER_CHEST);

        double spawnX = originX + center + 0.5;
        return new Location(world, spawnX, FLOOR_HEIGHT + 1, center + 1.5);
    }

    private void buildColumn(int originX, int x, int z) {
        boolean isWall = x == 0 || z == 0 || x == size - 1 || z == size - 1;
        boolean isCenterLine = x == size / 2 || z == size / 2;
        boolean isCorner = (x < 4 || x >= size - 4) && (z < 4 || z >= size - 4);
        boolean isQuarter = isQuarter(x) || isQuarter(z);
        boolean isEven = (x + z) % 2 == 0;
        boolean isStone = isCorner && !isWall && !isCenterLine;

        int column = originX + x;
        Material floor = isEven ? Material.POLISHED_ANDESITE : Material.POLISHED_DIORITE;
        Material ceiling = isStone ? Material.SMOOTH_STONE : Material.SMOOTH_QUARTZ;
        set(column, 0, z, floor);
        set(column, 4, z, ceiling);
        if (!isWall) return;

        Material wall = Material.LIGHT_BLUE_TERRACOTTA;
        Material window = isQuarter ? Material.SEA_LANTERN : wall;
        set(column, 1, z, Material.CYAN_TERRACOTTA);
        set(column, 2, z, window);
        set(column, 3, z, Material.BLUE_TERRACOTTA);
    }

    private boolean isQuarter(int position) {
        return position == size / 4 || position == size * 3 / 4;
    }

    private void set(int x, int height, int z, Material material) {
        world.getBlockAt(x, FLOOR_HEIGHT + height, z).setType(material);
    }

    private void stairs(int x, int z, BlockFace facing) {
        Block block = world.getBlockAt(x, FLOOR_HEIGHT + 1, z);
        block.setType(Material.SPRUCE_STAIRS);
        Directional data = (Directional) block.getBlockData();
        data.setFacing(facing);
        block.setBlockData(data);
    }

    private void lantern(int x, int height, int z, Material material, boolean hanging) {
        Block block = world.getBlockAt(x, FLOOR_HEIGHT + height, z);
        block.setType(material);
        Lantern data = (Lantern) block.getBlockData();
        data.setHanging(hanging);
        block.setBlockData(data);
    }
}
