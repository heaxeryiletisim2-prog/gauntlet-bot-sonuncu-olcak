package com.gauntletbot;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class FormationCommand implements TabExecutor {

    private static final String ADMIN = "gauntletbot.admin";
    private static final List<String> SUBCOMMANDS = List.of("create", "delete", "setteam", "list", "help");

    private final GauntletBot plugin;

    public FormationCommand(GauntletBot plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();

        if (!sender.hasPermission(ADMIN)) {
            lang.send(sender, "no-permission");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create" -> create(sender, args);
            case "delete" -> delete(sender, args);
            case "setteam" -> setTeam(sender, args);
            case "list" -> list(sender);
            default -> apply(sender, args[0]);
        }
        return true;
    }

    private void sendHelp(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        lang.send(sender, "formation.help-header");
        lang.send(sender, "formation.help-create");
        lang.send(sender, "formation.help-delete");
        lang.send(sender, "formation.help-setteam");
        lang.send(sender, "formation.help-list");
        lang.send(sender, "formation.help-apply");
    }

    // ----------------------------------------------------------------- create

    private void create(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        FormationManager formations = plugin.getFormationManager();
        BotManager bots = plugin.getBotManager();

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return;
        }
        if (args.length < 2) {
            lang.send(sender, "formation.usage-create");
            return;
        }

        String name = args[1];
        if (!formations.isValidName(name)) {
            lang.send(sender, "formation.invalid-name");
            return;
        }
        if (formations.get(name) != null) {
            lang.send(sender, "formation.exists", Placeholder.unparsed("name", name));
            return;
        }

        double spacing = plugin.getConfig().getDouble("formation.spacing", 2.0);
        double front = plugin.getConfig().getDouble("formation.front-offset", 3.0);
        int max = Math.max(1, plugin.getConfig().getInt("max-bots", 50));

        List<double[]> slots;
        if (args.length >= 3) {
            String shape = args[2].toLowerCase(Locale.ROOT);
            if (!FormationManager.SHAPES.contains(shape)) {
                lang.send(sender, "formation.shape-unknown",
                        Placeholder.unparsed("shapes", String.join(", ", FormationManager.SHAPES)));
                return;
            }

            int count = bots.count() > 0 ? Math.min(bots.count(), max) : 8;
            if (args.length >= 4) {
                try {
                    count = Integer.parseInt(args[3]);
                } catch (NumberFormatException e) {
                    count = -1;
                }
                if (count < 1 || count > max) {
                    lang.send(sender, "formation.invalid-count",
                            Placeholder.unparsed("max", String.valueOf(max)));
                    return;
                }
            }
            slots = FormationManager.preset(shape, count, spacing);
        } else {
            List<BotManager.Bot> all = new ArrayList<>(bots.all());
            if (all.isEmpty()) {
                lang.send(sender, "formation.no-bots-capture");
                return;
            }
            slots = FormationManager.capture(player.getLocation(), all, front);
        }

        formations.add(new FormationManager.Formation(name, slots));
        lang.send(sender, "formation.created",
                Placeholder.unparsed("name", name),
                Placeholder.unparsed("count", String.valueOf(slots.size())));
    }

    // ----------------------------------------------------------------- delete

    private void delete(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();

        if (args.length < 2) {
            lang.send(sender, "formation.usage-delete");
            return;
        }
        FormationManager.Formation formation = plugin.getFormationManager().get(args[1]);
        if (formation == null) {
            lang.send(sender, "formation.not-found", Placeholder.unparsed("name", args[1]));
            return;
        }
        String name = formation.getName();
        plugin.getFormationManager().remove(name);
        lang.send(sender, "formation.deleted", Placeholder.unparsed("name", name));
    }

    // ---------------------------------------------------------------- setteam

    private void setTeam(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        FormationManager formations = plugin.getFormationManager();
        BotManager bots = plugin.getBotManager();

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return;
        }
        if (args.length < 3) {
            lang.send(sender, "formation.usage-setteam");
            return;
        }

        String team = args[1];
        if (!bots.isValidTeam(team)) {
            lang.send(sender, "bot.invalid-team");
            return;
        }
        FormationManager.Formation formation = formations.get(args[2]);
        if (formation == null) {
            lang.send(sender, "formation.not-found", Placeholder.unparsed("name", args[2]));
            return;
        }

        formation.setTeam(team);
        formations.save();

        // Fill the team up to one bot per slot, each one spawned right at its slot.
        List<BotManager.Bot> members = bots.teamBots(team);
        Location anchor = player.getLocation();
        double front = plugin.getConfig().getDouble("formation.front-offset", 3.0);
        int max = plugin.getConfig().getInt("max-bots", 50);
        int missing = Math.max(0, formation.size() - members.size());
        int spawned = 0;

        for (int i = members.size(); i < formation.size(); i++) {
            if (bots.count() >= max) {
                break;
            }
            Location at = FormationManager.slotLocation(anchor, formation.slot(i), front);
            BotManager.Bot bot = bots.spawn(bots.randomName(), team, at);
            if (bot == null) {
                break;
            }
            members.add(bot);
            spawned++;
        }

        bots.applyFormation(formation, anchor, members);

        lang.send(sender, "formation.team-set",
                Placeholder.unparsed("team", team),
                Placeholder.unparsed("formation", formation.getName()),
                Placeholder.unparsed("spawned", String.valueOf(spawned)));
        if (spawned < missing) {
            lang.send(sender, "bot.limit", Placeholder.unparsed("max", String.valueOf(max)));
        }
    }

    // ------------------------------------------------------------------- list

    private void list(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        FormationManager formations = plugin.getFormationManager();

        if (formations.all().isEmpty()) {
            lang.send(sender, "formation.none");
            return;
        }
        lang.send(sender, "formation.list-header",
                Placeholder.unparsed("count", String.valueOf(formations.all().size())));
        for (FormationManager.Formation formation : formations.all()) {
            String team = formation.getTeam() == null ? "-" : formation.getTeam();
            lang.send(sender, "formation.list-entry",
                    Placeholder.unparsed("name", formation.getName()),
                    Placeholder.unparsed("slots", String.valueOf(formation.size())),
                    Placeholder.unparsed("team", team));
        }
    }

    // ------------------------------------------------------------------ apply

    private void apply(CommandSender sender, String name) {
        LanguageManager lang = plugin.getLanguageManager();
        BotManager bots = plugin.getBotManager();

        if (!(sender instanceof Player player)) {
            lang.send(sender, "players-only");
            return;
        }
        FormationManager.Formation formation = plugin.getFormationManager().get(name);
        if (formation == null) {
            lang.send(sender, "formation.not-found", Placeholder.unparsed("name", name));
            return;
        }

        List<BotManager.Bot> list = bots.botsFor(formation);
        if (list.isEmpty()) {
            lang.send(sender, "formation.no-bots");
            return;
        }

        bots.stopMarch();
        int moved = bots.applyFormation(formation, player.getLocation(), list);
        lang.send(sender, "formation.applied",
                Placeholder.unparsed("count", String.valueOf(moved)),
                Placeholder.unparsed("name", formation.getName()));
    }

    // ------------------------------------------------------------ tab complete

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            return List.of();
        }

        if (args.length == 1) {
            List<String> options = new ArrayList<>(SUBCOMMANDS);
            options.addAll(formationNames());
            return filter(options, args[0]);
        }

        String sub = args[0].toLowerCase(Locale.ROOT);

        if (args.length == 2 && sub.equals("delete")) {
            return filter(formationNames(), args[1]);
        }
        if (args.length == 2 && sub.equals("setteam")) {
            return filter(new ArrayList<>(teamNames()), args[1]);
        }
        if (args.length == 3 && sub.equals("setteam")) {
            return filter(formationNames(), args[2]);
        }
        if (args.length == 3 && sub.equals("create")) {
            return filter(FormationManager.SHAPES, args[2]);
        }
        return List.of();
    }

    private List<String> formationNames() {
        List<String> names = new ArrayList<>();
        for (FormationManager.Formation formation : plugin.getFormationManager().all()) {
            names.add(formation.getName());
        }
        return names;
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
