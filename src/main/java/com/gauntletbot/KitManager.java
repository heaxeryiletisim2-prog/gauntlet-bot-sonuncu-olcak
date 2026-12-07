package com.gauntletbot;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Kits are exact copies of a player's inventory: every slot, armor and offhand, with enchantments,
 * durability, potion effects, names and everything else an item carries.
 *
 * Slot numbers follow Bukkit's player inventory: 0-8 hotbar, 9-35 storage, 36-39 boots, leggings,
 * chestplate, helmet, and 40 for the offhand.
 */
public final class KitManager {

    public static final int SLOTS = 41;

    private static final int BOOTS = 36;
    private static final int LEGGINGS = 37;
    private static final int CHESTPLATE = 38;
    private static final int HELMET = 39;
    private static final int OFFHAND = 40;

    private static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,16}");

    public static final class Kit {
        private final String name;
        private final ItemStack[] items = new ItemStack[SLOTS];
        private int heldSlot;

        private Kit(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    private final GauntletBot plugin;
    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private File file;

    public KitManager(GauntletBot plugin) {
        this.plugin = plugin;
    }

    // ----------------------------------------------------------------- storage

    public void load() {
        kits.clear();
        file = new File(plugin.getDataFolder(), "kits.yml");
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("kits");
        if (root == null) {
            return;
        }
        for (String name : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(name);
            if (section == null) {
                continue;
            }
            Kit kit = new Kit(name);
            kit.heldSlot = section.getInt("held", 0);
            ConfigurationSection items = section.getConfigurationSection("items");
            if (items != null) {
                for (String key : items.getKeys(false)) {
                    try {
                        int slot = Integer.parseInt(key);
                        if (slot >= 0 && slot < SLOTS) {
                            kit.items[slot] = items.getItemStack(key);
                        }
                    } catch (NumberFormatException ignored) {
                        // Skip a broken slot, keep the rest.
                    }
                }
            }
            kits.put(name.toLowerCase(Locale.ROOT), kit);
        }
    }

    public void save() {
        if (file == null) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Kit kit : kits.values()) {
            String base = "kits." + kit.name;
            yaml.set(base + ".held", kit.heldSlot);
            for (int slot = 0; slot < SLOTS; slot++) {
                if (kit.items[slot] != null) {
                    yaml.set(base + ".items." + slot, kit.items[slot]);
                }
            }
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save kits.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ lookup

    public boolean isValidName(String name) {
        return NAME_PATTERN.matcher(name).matches();
    }

    public Kit get(String name) {
        return kits.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<Kit> all() {
        return kits.values();
    }

    public boolean remove(String name) {
        boolean removed = kits.remove(name.toLowerCase(Locale.ROOT)) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    // ----------------------------------------------------------------- actions

    /** Copies everything the player carries into a kit, slot for slot. An existing kit is replaced. */
    public Kit capture(String name, Player player) {
        PlayerInventory inventory = player.getInventory();
        Kit kit = new Kit(name);
        for (int slot = 0; slot < SLOTS; slot++) {
            ItemStack item = inventory.getItem(slot);
            kit.items[slot] = item == null || item.getType().isAir() ? null : item.clone();
        }
        kit.heldSlot = inventory.getHeldItemSlot();

        kits.put(name.toLowerCase(Locale.ROOT), kit);
        save();
        return kit;
    }

    /** Puts the kit into the player's inventory, exactly as it was saved. */
    public void give(Kit kit, Player player) {
        PlayerInventory inventory = player.getInventory();
        if (plugin.getConfig().getBoolean("kit.clear-inventory", true)) {
            for (int slot = 0; slot < SLOTS; slot++) {
                inventory.setItem(slot, null);
            }
        }
        for (int slot = 0; slot < SLOTS; slot++) {
            ItemStack item = kit.items[slot];
            if (item != null) {
                inventory.setItem(slot, item.clone());
            }
        }
        inventory.setHeldItemSlot(Math.max(0, Math.min(8, kit.heldSlot)));
        player.updateInventory();
    }

    /**
     * Bots have no inventory, only hands and armor slots, so they get the armor, the offhand and the
     * item from the hotbar slot that was selected when the kit was saved.
     */
    public void equip(Kit kit, Mob mob) {
        EntityEquipment equipment = mob.getEquipment();
        if (equipment == null) {
            return;
        }

        ItemStack main = null;
        if (kit.heldSlot >= 0 && kit.heldSlot <= 8) {
            main = kit.items[kit.heldSlot];
        }
        if (main == null) {
            for (int slot = 0; slot <= 8 && main == null; slot++) {
                main = kit.items[slot];
            }
        }

        equipment.setBoots(copy(kit.items[BOOTS]));
        equipment.setLeggings(copy(kit.items[LEGGINGS]));
        equipment.setChestplate(copy(kit.items[CHESTPLATE]));
        equipment.setHelmet(copy(kit.items[HELMET]));
        equipment.setItemInOffHand(copy(kit.items[OFFHAND]));
        equipment.setItemInMainHand(copy(main));

        equipment.setBootsDropChance(0f);
        equipment.setLeggingsDropChance(0f);
        equipment.setChestplateDropChance(0f);
        equipment.setHelmetDropChance(0f);
        equipment.setItemInOffHandDropChance(0f);
        equipment.setItemInMainHandDropChance(0f);
    }

    private static ItemStack copy(ItemStack item) {
        return item == null ? null : item.clone();
    }
}
