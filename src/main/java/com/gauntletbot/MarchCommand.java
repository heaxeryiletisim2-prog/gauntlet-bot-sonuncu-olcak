package com.gauntletbot;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MarchCommand implements TabExecutor {

    private static final String ADMIN = "gauntletbot.admin";

    private final GauntletBot plugin;

    public MarchCommand(GauntletBot plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (!sender.hasPermission(ADMIN)) {
            lang.send(sender, "no-permission");
            return true;
        }

        if (args.length > 0 && args[0].equalsIgnoreCase("stop")) {
            if (!bots.isMarching()) {
                lang.send(sender, "march.not-active");
                return true;
            }
            bots.stopMarch();
            lang.send(sender, "march.stopped");
            return true;
        }

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return true;
        }

        FormationManager.Formation formation = null;
        if (args.length > 0) {
            formation = plugin.getFormationManager().get(args[0]);
            if (formation == null) {
                lang.send(sender, "formation.not-found", Placeholder.unparsed("name", args[0]));
                return true;
            }
        }

        List<BotManager.Bot> list = formation != null
                ? bots.botsFor(formation)
                : new ArrayList<>(bots.all());
        if (list.isEmpty()) {
            lang.send(sender, "march.no-bots");
            return true;
        }

        int count = bots.startMarch(formation, player.getLocation(), list);
        lang.send(sender, "march.started",
                Placeholder.unparsed("count", String.valueOf(count)),
                Placeholder.unparsed("formation", formation == null ? "line" : formation.getName()));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(ADMIN) || args.length != 1) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        options.add("stop");
        for (FormationManager.Formation formation : plugin.getFormationManager().all()) {
            options.add(formation.getName());
        }
        String lower = args[0].toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }
}
