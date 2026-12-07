package com.gauntletbot;

import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.java.JavaPlugin;

public final class GauntletBot extends JavaPlugin {

    private LanguageManager languageManager;
    private FormationManager formationManager;
    private KitManager kitManager;
    private BotManager botManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        languageManager = new LanguageManager(this);
        languageManager.load();

        formationManager = new FormationManager(this);
        formationManager.load();

        kitManager = new KitManager(this);
        kitManager.load();

        botManager = new BotManager(this);
        botManager.start();
        getServer().getPluginManager().registerEvents(new BotListener(botManager), this);

        if (!register("gauntlet", new GauntletCommand(this))
                || !register("formation", new FormationCommand(this))
                || !register("march", new MarchCommand(this))) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        getLogger().info("GauntletBot enabled.");
    }

    @Override
    public void onDisable() {
        if (botManager != null) {
            botManager.shutdown();
        }
        if (languageManager != null) {
            languageManager.save();
        }
        getLogger().info("GauntletBot disabled.");
    }

    private boolean register(String name, TabExecutor handler) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Command '" + name + "' is missing from plugin.yml. Disabling.");
            return false;
        }
        command.setExecutor(handler);
        command.setTabCompleter(handler);
        return true;
    }

    public LanguageManager getLanguageManager() {
        return languageManager;
    }

    public FormationManager getFormationManager() {
        return formationManager;
    }

    public KitManager getKitManager() {
        return kitManager;
    }

    public BotManager getBotManager() {
        return botManager;
    }
}
