package com.gauntletbot;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

public final class GauntletCommand implements TabExecutor {

    private static final String ADMIN = "gauntletbot.admin";
    private static final List<String> ADMIN_SUBCOMMANDS =
            List.of("spawn", "massspawn", "remove", "removeall", "list", "attack", "follow", "stop", "team",
                    "savekit", "givekit", "deletekit", "kits");

    private final GauntletBot plugin;

    public GauntletCommand(GauntletBot plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("kitsave")) {
            sub = "savekit";
        }

        if (sub.equals("help")) {
            sendHelp(sender);
            return true;
        }

        if (sub.equals("language")) {
            handleLanguage(sender, args);
            return true;
        }

        if (ADMIN_SUBCOMMANDS.contains(sub)) {
            if (!sender.hasPermission(ADMIN)) {
                lang.send(sender, "no-permission");
                return true;
            }
            switch (sub) {
                case "spawn" -> handleSpawn(sender, args);
                case "massspawn" -> handleMassSpawn(sender, args);
                case "savekit" -> handleSaveKit(sender, args);
                case "givekit" -> handleGiveKit(sender, args);
                case "deletekit" -> handleDeleteKit(sender, args);
                case "kits" -> handleKits(sender);
                case "remove" -> handleRemove(sender, args);
                case "removeall" -> handleRemoveAll(sender);
                case "list" -> handleList(sender);
                case "attack" -> handleAttack(sender, args);
                case "follow" -> handleFollow(sender, args);
                case "stop" -> handleStop(sender, args);
                case "team" -> handleTeam(sender, args);
                default -> {
                }
            }
            return true;
        }

        lang.send(sender, "unknown-command", Placeholder.unparsed("label", label));
        return true;
    }

    // ------------------------------------------------------------------ help

    private void sendHelp(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        lang.send(sender, "help.header");
        lang.send(sender, "help.language");
        if (sender.hasPermission(ADMIN)) {
            for (String sub : ADMIN_SUBCOMMANDS) {
                lang.send(sender, "help." + sub);
            }
            lang.send(sender, "help.formation");
            lang.send(sender, "help.march");
        }
    }

    // -------------------------------------------------------------- language

    private void handleLanguage(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return;
        }

        if (!player.hasPermission("gauntletbot.language")) {
            lang.send(player, "no-permission");
            return;
        }

        if (args.length < 2) {
            LanguageManager.Language current = lang.get(lang.languageOf(player));
            lang.send(player, "language.current",
                    Placeholder.unparsed("language", current.nativeName()));
            lang.send(player, "language.usage",
                    Placeholder.unparsed("languages", lang.availableNames()));
            return;
        }

        Optional<String> code = lang.resolve(args[1]);
        if (code.isEmpty()) {
            lang.send(player, "language.unknown",
                    Placeholder.unparsed("input", args[1]),
                    Placeholder.unparsed("languages", lang.availableNames()));
            return;
        }

        lang.setLanguage(player, code.get());
        lang.send(player, "language.changed",
                Placeholder.unparsed("language", lang.get(code.get()).nativeName()));
    }

    // ------------------------------------------------------------------ bots

    private void handleSpawn(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return;
        }

        String name = args.length > 1 ? args[1] : bots.randomName();
        if (!bots.isValidName(name)) {
            lang.send(sender, "bot.invalid-name");
            return;
        }
        if (bots.get(name) != null) {
            lang.send(sender, "bot.name-taken", Placeholder.unparsed("name", name));
            return;
        }

        String team = args.length > 2 ? args[2] : null;
        if (team != null && !bots.isValidTeam(team)) {
            lang.send(sender, "bot.invalid-team");
            return;
        }

        int max = plugin.getConfig().getInt("max-bots", 50);
        if (bots.count() >= max) {
            lang.send(sender, "bot.limit", Placeholder.unparsed("max", String.valueOf(max)));
            return;
        }

        BotManager.Bot bot = bots.spawn(name, team, player.getLocation());
        if (bot == null) {
            lang.send(sender, "bot.spawn-failed");
            return;
        }
        lang.send(sender, "bot.spawned", Placeholder.unparsed("name", bot.getName()));
    }

    private void handleMassSpawn(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return;
        }
        if (args.length < 2) {
            lang.send(sender, "usage.massspawn");
            return;
        }

        int max = plugin.getConfig().getInt("max-bots", 50);
        int count;
        try {
            count = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            count = -1;
        }
        if (count < 1 || count > max) {
            lang.send(sender, "bot.invalid-count", Placeholder.unparsed("max", String.valueOf(max)));
            return;
        }

        String team = args.length > 2 ? args[2] : null;
        if (team != null && !bots.isValidTeam(team)) {
            lang.send(sender, "bot.invalid-team");
            return;
        }

        int room = max - bots.count();
        if (room <= 0) {
            lang.send(sender, "bot.limit", Placeholder.unparsed("max", String.valueOf(max)));
            return;
        }

        List<BotManager.Bot> spawned = bots.massSpawn(Math.min(count, room), team, player.getLocation());
        if (spawned.isEmpty()) {
            lang.send(sender, "bot.spawn-failed");
            return;
        }
        lang.send(sender, "bot.massspawned", Placeholder.unparsed("count", String.valueOf(spawned.size())));
        if (spawned.size() < count) {
            lang.send(sender, "bot.limit", Placeholder.unparsed("max", String.valueOf(max)));
        }
    }

    // ------------------------------------------------------------------ kits

    private void handleSaveKit(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        KitManager kits = plugin.getKitManager();

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return;
        }
        if (args.length < 2) {
            lang.send(sender, "usage.savekit");
            return;
        }
        if (!kits.isValidName(args[1])) {
            lang.send(sender, "kit.invalid-name");
            return;
        }
        KitManager.Kit kit = kits.capture(args[1], player);
        lang.send(sender, "kit.saved", Placeholder.unparsed("name", kit.getName()));
    }

    private void handleGiveKit(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        KitManager kits = plugin.getKitManager();

        if (args.length < 3) {
            lang.send(sender, "usage.givekit");
            return;
        }
        KitManager.Kit kit = kits.get(args[1]);
        if (kit == null) {
            lang.send(sender, "kit.not-found", Placeholder.unparsed("name", args[1]));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            lang.send(sender, "bot.player-not-found", Placeholder.unparsed("input", args[2]));
            return;
        }
        kits.give(kit, target);
        lang.send(sender, "kit.given",
                Placeholder.unparsed("name", kit.getName()),
                Placeholder.unparsed("player", target.getName()));
    }

    private void handleDeleteKit(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        KitManager kits = plugin.getKitManager();

        if (args.length < 2) {
            lang.send(sender, "usage.deletekit");
            return;
        }
        if (!kits.remove(args[1])) {
            lang.send(sender, "kit.not-found", Placeholder.unparsed("name", args[1]));
            return;
        }
        lang.send(sender, "kit.deleted", Placeholder.unparsed("name", args[1]));
    }

    private void handleKits(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        KitManager kits = plugin.getKitManager();

        if (kits.all().isEmpty()) {
            lang.send(sender, "kit.none");
            return;
        }
        lang.send(sender, "kit.list-header", Placeholder.unparsed("count", String.valueOf(kits.all().size())));
        for (KitManager.Kit kit : kits.all()) {
            lang.send(sender, "kit.list-entry", Placeholder.unparsed("name", kit.getName()));
        }
    }

    private void handleRemove(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (args.length < 2) {
            lang.send(sender, "usage.remove");
            return;
        }
        BotManager.Bot bot = bots.get(args[1]);
        if (bot == null) {
            lang.send(sender, "bot.not-found", Placeholder.unparsed("name", args[1]));
            return;
        }
        String name = bot.getName();
        bots.destroy(bot);
        lang.send(sender, "bot.removed", Placeholder.unparsed("name", name));
    }

    private void handleRemoveAll(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        int removed = plugin.getBotManager().destroyAll();
        lang.send(sender, "bot.removed-all", Placeholder.unparsed("count", String.valueOf(removed)));
    }

    private void handleList(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (bots.count() == 0) {
            lang.send(sender, "bot.none");
            return;
        }
        lang.send(sender, "bot.list-header", Placeholder.unparsed("count", String.valueOf(bots.count())));
        for (BotManager.Bot bot : bots.all()) {
            String mode = lang.plain(sender, "mode." + bot.getMode().name().toLowerCase(Locale.ROOT));
            String team = bot.getTeam() == null ? "-" : bot.getTeam();
            lang.send(sender, "bot.list-entry",
                    Placeholder.unparsed("name", bot.getName()),
                    Placeholder.unparsed("mode", mode),
                    Placeholder.unparsed("team", team));
        }
    }

    private void handleAttack(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (args.length < 3) {
            lang.send(sender, "usage.attack");
            return;
        }
        List<BotManager.Bot> targets = resolve(args[1]);
        if (targets.isEmpty()) {
            sendNoBots(sender, args[1]);
            return;
        }
        Player victim = Bukkit.getPlayerExact(args[2]);
        if (victim == null) {
            lang.send(sender, "bot.player-not-found", Placeholder.unparsed("input", args[2]));
            return;
        }
        for (BotManager.Bot bot : targets) {
            bots.attack(bot, victim);
        }
        if (args[1].equalsIgnoreCase("all")) {
            lang.send(sender, "bot.attacking-all",
                    Placeholder.unparsed("count", String.valueOf(targets.size())),
                    Placeholder.unparsed("target", victim.getName()));
        } else {
            lang.send(sender, "bot.attacking",
                    Placeholder.unparsed("name", targets.get(0).getName()),
                    Placeholder.unparsed("target", victim.getName()));
        }
    }

    private void handleFollow(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return;
        }
        if (args.length < 2) {
            lang.send(sender, "usage.follow");
            return;
        }
        List<BotManager.Bot> targets = resolve(args[1]);
        if (targets.isEmpty()) {
            sendNoBots(sender, args[1]);
            return;
        }
        for (BotManager.Bot bot : targets) {
            bots.follow(bot, player);
        }
        if (args[1].equalsIgnoreCase("all")) {
            lang.send(sender, "bot.following-all",
                    Placeholder.unparsed("count", String.valueOf(targets.size())));
        } else {
            lang.send(sender, "bot.following",
                    Placeholder.unparsed("name", targets.get(0).getName()));
        }
    }

    private void handleStop(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (args.length < 2) {
            lang.send(sender, "usage.stop");
            return;
        }
        List<BotManager.Bot> targets = resolve(args[1]);
        if (targets.isEmpty()) {
            sendNoBots(sender, args[1]);
            return;
        }
        for (BotManager.Bot bot : targets) {
            bots.stop(bot);
        }
        if (args[1].equalsIgnoreCase("all")) {
            lang.send(sender, "bot.stopped-all",
                    Placeholder.unparsed("count", String.valueOf(targets.size())));
        } else {
            lang.send(sender, "bot.stopped",
                    Placeholder.unparsed("name", targets.get(0).getName()));
        }
    }

    private void handleTeam(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (args.length < 3) {
            lang.send(sender, "usage.team");
            return;
        }
        List<BotManager.Bot> targets = resolve(args[1]);
        if (targets.isEmpty()) {
            sendNoBots(sender, args[1]);
            return;
        }

        boolean clear = args[2].equalsIgnoreCase("none");
        if (!clear && !bots.isValidTeam(args[2])) {
            lang.send(sender, "bot.invalid-team");
            return;
        }

        for (BotManager.Bot bot : targets) {
            bots.setTeam(bot, clear ? null : args[2]);
        }
        if (clear) {
            lang.send(sender, "bot.team-cleared",
                    Placeholder.unparsed("count", String.valueOf(targets.size())));
        } else {
            lang.send(sender, "bot.team-set",
                    Placeholder.unparsed("count", String.valueOf(targets.size())),
                    Placeholder.unparsed("team", args[2]));
        }
    }

    private List<BotManager.Bot> resolve(String arg) {
        BotManager bots = plugin.getBotManager();
        if (arg.equalsIgnoreCase("all")) {
            return new ArrayList<>(bots.all());
        }
        BotManager.Bot bot = bots.get(arg);
        return bot == null ? List.of() : List.of(bot);
    }

    private void sendNoBots(CommandSender sender, String arg) {
        LanguageManager lang = plugin.getLanguageManager();
        if (arg.equalsIgnoreCase("all")) {
            lang.send(sender, "bot.none");
        } else {
            lang.send(sender, "bot.not-found", Placeholder.unparsed("name", arg));
        }
    }

    // ------------------------------------------------------------ tab complete

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission(ADMIN);

        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("help", "language"));
            if (admin) {
                options.addAll(ADMIN_SUBCOMMANDS);
            }
            return filter(options, args[0]);
        }

        String sub = args[0].toLowerCase(Locale.ROOT);

        if (args.length == 2 && sub.equals("language")) {
            List<String> options = new ArrayList<>();
            for (LanguageManager.Language language : plugin.getLanguageManager().all()) {
                options.add(language.englishName().toLowerCase(Locale.ROOT));
            }
            return filter(options, args[1]);
        }

        if (!admin) {
            return List.of();
        }

        if (args.length == 2 && (sub.equals("givekit") || sub.equals("deletekit"))) {
            List<String> names = new ArrayList<>();
            for (KitManager.Kit kit : plugin.getKitManager().all()) {
                names.add(kit.getName());
            }
            return filter(names, args[1]);
        }

        if (args.length == 3 && sub.equals("givekit")) {
            List<String> names = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            return filter(names, args[2]);
        }

        if (args.length == 3 && sub.equals("massspawn")) {
            return filter(new ArrayList<>(teamNames()), args[2]);
        }

        if (args.length == 2) {
            List<String> options = new ArrayList<>();
            for (BotManager.Bot bot : plugin.getBotManager().all()) {
                options.add(bot.getName());
            }
            switch (sub) {
                case "remove" -> {
                    return filter(options, args[1]);
                }
                case "attack", "follow", "stop", "team" -> {
                    options.add("all");
                    return filter(options, args[1]);
                }
                default -> {
                    return List.of();
                }
            }
        }

        if (args.length == 3 && sub.equals("attack")) {
            List<String> names = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            return filter(names, args[2]);
        }

        if (args.length == 3 && sub.equals("team")) {
            List<String> options = new ArrayList<>(teamNames());
            options.add("none");
            return filter(options, args[2]);
        }

        if (args.length == 3 && sub.equals("spawn")) {
            return filter(new ArrayList<>(teamNames()), args[2]);
        }

        return List.of();
    }

    private Set<String> teamNames() {
        Set<String> teams = new LinkedHashSet<>();
        for (BotManager.Bot bot : plugin.getBotManager().all()) {
            if (bot.getTeam() != null) {
                teams.add(bot.getTeam());
            }
        }
        for (FormationManager.Formation formation : plugin.getFormationManager().all()) {
            if (formation.getTeam() != null) {
                teams.add(formation.getTeam());
            }
        }
        return teams;
    }

    private static List<String> filter(List<String> options, String typed) {
        String lower = typed.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }
}
