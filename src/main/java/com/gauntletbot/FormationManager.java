package com.gauntletbot;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Stores saved formations and does the geometry.
 *
 * A formation is a list of slots. Every slot is an offset {right, forward} measured from an anchor
 * (usually the player) and rotated with the anchor's yaw, so a formation always faces the way the
 * anchor faces.
 */
public final class FormationManager {

    public static final List<String> SHAPES = List.of("line", "column", "wedge", "circle", "grid");
    public static final List<String> RESERVED = List.of("create", "delete", "setteam", "list", "stop", "help");

    private static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,16}");

    public static final class Formation {
        private final String name;
        private final List<double[]> slots;
        private String team;

        public Formation(String name, List<double[]> slots) {
            this.name = name;
            this.slots = slots;
        }

        public String getName() {
            return name;
        }

        public int size() {
            return slots.size();
        }

        public double[] slot(int index) {
            return slots.get(index);
        }

        public String getTeam() {
            return team;
        }

        public void setTeam(String team) {
            this.team = team;
        }
    }

    private final GauntletBot plugin;
    private final Map<String, Formation> formations = new LinkedHashMap<>();
    private File file;

    public FormationManager(GauntletBot plugin) {
        this.plugin = plugin;
    }

    // ----------------------------------------------------------------- storage

    public void load() {
        formations.clear();
        file = new File(plugin.getDataFolder(), "formations.yml");
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("formations");
        if (root == null) {
            return;
        }
        for (String name : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(name);
            if (section == null) {
                continue;
            }
            List<double[]> slots = new ArrayList<>();
            for (String raw : section.getStringList("slots")) {
                String[] parts = raw.split(",");
                if (parts.length != 2) {
                    continue;
                }
                try {
                    slots.add(new double[]{
                            Double.parseDouble(parts[0].trim()),
                            Double.parseDouble(parts[1].trim())});
                } catch (NumberFormatException ignored) {
                    // Skip a broken slot, keep the rest.
                }
            }
            if (slots.isEmpty()) {
                continue;
            }
            Formation formation = new Formation(name, slots);
            String team = section.getString("team");
            if (team != null && !team.isBlank()) {
                formation.setTeam(team);
            }
            formations.put(name.toLowerCase(Locale.ROOT), formation);
        }
    }

    public void save() {
        if (file == null) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Formation formation : formations.values()) {
            String base = "formations." + formation.name;
            List<String> raw = new ArrayList<>();
            for (double[] slot : formation.slots) {
                raw.add(String.format(Locale.ROOT, "%.2f,%.2f", slot[0], slot[1]));
            }
            yaml.set(base + ".slots", raw);
            if (formation.team != null) {
                yaml.set(base + ".team", formation.team);
            }
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save formations.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ lookup

    public boolean isValidName(String name) {
        return NAME_PATTERN.matcher(name).matches() && !RESERVED.contains(name.toLowerCase(Locale.ROOT));
    }

    public Formation get(String name) {
        return formations.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<Formation> all() {
        return formations.values();
    }

    public void add(Formation formation) {
        formations.put(formation.name.toLowerCase(Locale.ROOT), formation);
        save();
    }

    public boolean remove(String name) {
        boolean removed = formations.remove(name.toLowerCase(Locale.ROOT)) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    // ---------------------------------------------------------------- geometry

    /** World position of a slot for an anchor. {@code front} pushes the whole formation forward. */
    public static Location slotLocation(Location anchor, double[] slot, double front) {
        double yaw = Math.toRadians(anchor.getYaw());
        double forwardX = -Math.sin(yaw);
        double forwardZ = Math.cos(yaw);
        double rightX = -Math.cos(yaw);
        double rightZ = -Math.sin(yaw);

        double forward = slot[1] + front;
        double x = anchor.getX() + rightX * slot[0] + forwardX * forward;
        double z = anchor.getZ() + rightZ * slot[0] + forwardZ * forward;
        return ground(anchor.getWorld(), x, anchor.getY(), z, anchor.getYaw());
    }

    /** Looks for the floor near {@code y} at the given column and returns a standing position on it. */
    public static Location ground(World world, double x, double y, double z, float yaw) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        int startY = (int) Math.floor(y) + 4;
        int minY = Math.max(world.getMinHeight(), (int) Math.floor(y) - 12);

        for (int by = startY; by >= minY; by--) {
            Block block = world.getBlockAt(blockX, by, blockZ);
            if (block.isLiquid()) {
                return new Location(world, x, by + 1.0, z, yaw, 0f);
            }
            if (!block.isPassable()) {
                if (world.getBlockAt(blockX, by + 1, blockZ).isPassable()
                        && world.getBlockAt(blockX, by + 2, blockZ).isPassable()) {
                    return new Location(world, x, by + 1.0, z, yaw, 0f);
                }
            }
        }
        return new Location(world, x, y, z, yaw, 0f);
    }

    /** Builds the slots of a built-in shape. */
    public static List<double[]> preset(String shape, int count, double spacing) {
        List<double[]> out = new ArrayList<>();
        switch (shape) {
            case "column" -> {
                for (int i = 0; i < count; i++) {
                    out.add(new double[]{0.0, -i * spacing});
                }
            }
            case "wedge" -> {
                int row = 0;
                int placed = 0;
                while (placed < count) {
                    for (int c = 0; c <= row && placed < count; c++) {
                        out.add(new double[]{(c - row / 2.0) * spacing, -row * spacing});
                        placed++;
                    }
                    row++;
                }
            }
            case "circle" -> {
                double radius = Math.max(spacing, spacing * count / (2 * Math.PI));
                for (int i = 0; i < count; i++) {
                    double angle = 2 * Math.PI * i / count;
                    out.add(new double[]{Math.sin(angle) * radius, Math.cos(angle) * radius});
                }
            }
            case "grid" -> {
                int columns = (int) Math.ceil(Math.sqrt(count));
                for (int i = 0; i < count; i++) {
                    int r = i / columns;
                    int c = i % columns;
                    out.add(new double[]{(c - (columns - 1) / 2.0) * spacing, -r * spacing});
                }
            }
            default -> {
                for (int i = 0; i < count; i++) {
                    out.add(new double[]{(i - (count - 1) / 2.0) * spacing, 0.0});
                }
            }
        }
        return out;
    }

    /** Turns the current positions of bots into slots, measured from the anchor. */
    public static List<double[]> capture(Location anchor, List<BotManager.Bot> bots, double front) {
        double yaw = Math.toRadians(anchor.getYaw());
        double forwardX = -Math.sin(yaw);
        double forwardZ = Math.cos(yaw);
        double rightX = -Math.cos(yaw);
        double rightZ = -Math.sin(yaw);

        List<double[]> out = new ArrayList<>();
        for (BotManager.Bot bot : bots) {
            Location at = bot.getMob().getLocation();
            double dx = at.getX() - anchor.getX();
            double dz = at.getZ() - anchor.getZ();
            double right = dx * rightX + dz * rightZ;
            double forward = dx * forwardX + dz * forwardZ;
            out.add(new double[]{right, forward - front});
        }
        return out;
    }
}
