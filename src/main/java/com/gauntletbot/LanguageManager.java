package com.gauntletbot;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

public final class LanguageManager {

    public static final String FALLBACK = "en";

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    public record Language(String code, String englishName, String nativeName) {
    }

    private final GauntletBot plugin;
    private final Map<String, Language> languages = new LinkedHashMap<>();
    private final Map<String, String> aliases = new HashMap<>();
    private final Map<String, YamlConfiguration> loaded = new HashMap<>();
    private final Map<UUID, String> playerLanguages = new HashMap<>();
    private File playersFile;
    private String defaultLanguage = FALLBACK;

    public LanguageManager(GauntletBot plugin) {
        this.plugin = plugin;
        register("tr", "Turkish", "Türkçe", "turkce");
        register("en", "English", "English", "ingilizce");
        register("de", "German", "Deutsch", "almanca");
        register("es", "Spanish", "Español", "ispanyolca");
        register("fr", "French", "Français", "fransizca");
        register("ru", "Russian", "Русский", "rusca");
        register("pt", "Portuguese", "Português", "portekizce");
        register("zh", "Chinese", "中文", "cince");
    }

    private void register(String code, String englishName, String nativeName, String... extraAliases) {
        languages.put(code, new Language(code, englishName, nativeName));
        addAlias(code, code);
        addAlias(englishName, code);
        addAlias(nativeName, code);
        for (String alias : extraAliases) {
            addAlias(alias, code);
        }
    }

    private void addAlias(String name, String code) {
        aliases.put(name.toLowerCase(Locale.ROOT), code);
    }

    public void load() {
        defaultLanguage = plugin.getConfig().getString("default-language", FALLBACK).toLowerCase(Locale.ROOT);
        if (!languages.containsKey(defaultLanguage)) {
            plugin.getLogger().warning("Unknown default-language '" + defaultLanguage + "', using '" + FALLBACK + "'.");
            defaultLanguage = FALLBACK;
        }

        loaded.clear();
        for (String code : languages.keySet()) {
            String path = "lang/" + code + ".yml";
            File file = new File(plugin.getDataFolder(), path);
            if (!file.exists()) {
                plugin.saveResource(path, false);
            }
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);

            // A file left over from an older version may miss newer messages. Fill the gaps from the
            // up-to-date copy inside the jar, so a message never shows up as a raw key.
            InputStream bundled = plugin.getResource(path);
            if (bundled != null) {
                try (Reader reader = new InputStreamReader(bundled, StandardCharsets.UTF_8)) {
                    yaml.setDefaults(YamlConfiguration.loadConfiguration(reader));
                } catch (IOException e) {
                    plugin.getLogger().warning("Could not read bundled " + path + ": " + e.getMessage());
                }
            }
            loaded.put(code, yaml);
        }

        loadPlayers();
    }

    private void loadPlayers() {
        playerLanguages.clear();
        playersFile = new File(plugin.getDataFolder(), "players.yml");
        if (!playersFile.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(playersFile);
        for (String key : yaml.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                String code = yaml.getString(key);
                if (code != null && languages.containsKey(code)) {
                    playerLanguages.put(uuid, code);
                }
            } catch (IllegalArgumentException ignored) {
                // Not a UUID key, skip it.
            }
        }
    }

    public void save() {
        if (playersFile == null) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        playerLanguages.forEach((uuid, code) -> yaml.set(uuid.toString(), code));
        try {
            yaml.save(playersFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save players.yml: " + e.getMessage());
        }
    }

    public Optional<String> resolve(String input) {
        return Optional.ofNullable(aliases.get(input.trim().toLowerCase(Locale.ROOT)));
    }

    public Language get(String code) {
        return languages.get(code);
    }

    public Collection<Language> all() {
        return languages.values();
    }

    public String availableNames() {
        return languages.values().stream()
                .map(Language::englishName)
                .collect(Collectors.joining(", "));
    }

    public String languageOf(CommandSender sender) {
        if (sender instanceof Player player) {
            return playerLanguages.getOrDefault(player.getUniqueId(), defaultLanguage);
        }
        return defaultLanguage;
    }

    public void setLanguage(Player player, String code) {
        playerLanguages.put(player.getUniqueId(), code);
        save();
    }

    private String raw(String code, String key) {
        YamlConfiguration lang = loaded.get(code);
        String value = lang == null ? null : lang.getString(key);
        if (value == null) {
            YamlConfiguration fallback = loaded.get(FALLBACK);
            value = fallback == null ? null : fallback.getString(key);
        }
        return value == null ? key : value;
    }

    /** Returns the raw translated text for a key, without prefix or formatting. */
    public String plain(CommandSender sender, String key) {
        return raw(languageOf(sender), key);
    }

    /** Sends a message without the plugin prefix, in the language of the receiver. */
    public void sendPlain(CommandSender sender, String key, TagResolver... resolvers) {
        sender.sendMessage(MINI.deserialize(raw(languageOf(sender), key), resolvers));
    }

    /** Tells everyone online (and the console) in their own language, without prefix. */
    public void broadcast(String key, TagResolver... resolvers) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            sendPlain(player, key, resolvers);
        }
        sendPlain(Bukkit.getConsoleSender(), key, resolvers);
    }

    public void send(CommandSender sender, String key, TagResolver... resolvers) {
        String code = languageOf(sender);
        sender.sendMessage(MINI.deserialize(raw(code, "prefix") + raw(code, key), resolvers));
    }
}
