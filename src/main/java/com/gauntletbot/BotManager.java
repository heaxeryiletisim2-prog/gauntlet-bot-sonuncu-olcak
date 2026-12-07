package com.gauntletbot;

import com.destroystokyo.paper.entity.Pathfinder;
import com.destroystokyo.paper.entity.ai.GoalType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Husk;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.Zombie;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Bots are ordinary Paper mobs whose vanilla goals are removed, so that they only do what the plugin
 * tells them to. No other plugin is needed.
 */
public final class BotManager {

    public enum Mode {
        IDLE, FOLLOW, ATTACK, FORMATION, MARCH
    }

    public static final class Bot {
        private final Mob mob;
        private LivingEntity skin;
        private final String name;
        private String team;
        private Mode mode = Mode.IDLE;
        private UUID targetId;
        private Location destination;
        private Float facingYaw;
        private boolean arrived;
        private int moveTicks;
        private int repath;
        private int attackCooldown;

        private Bot(Mob mob, String name) {
            this.mob = mob;
            this.name = name;
        }

        public Mob getMob() {
            return mob;
        }

        public String getName() {
            return name;
        }

        public String getTeam() {
            return team;
        }

        public Mode getMode() {
            return mode;
        }
    }

    private static final class March {
        private final List<Bot> bots;
        private final List<double[]> slots;
        private final Location anchor;
        private final double directionX;
        private final double directionZ;
        private final double front;

        private March(List<Bot> bots, List<double[]> slots, Location anchor, double front) {
            this.bots = bots;
            this.slots = slots;
            this.anchor = anchor;
            this.front = front;
            double yaw = Math.toRadians(anchor.getYaw());
            this.directionX = -Math.sin(yaw);
            this.directionZ = Math.cos(yaw);
        }
    }

    /** Ticks between two runs of the bot logic. */
    private static final int PERIOD = 5;

    private static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final Pattern TEAM_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,16}");

    private final GauntletBot plugin;
    private final Map<String, Bot> bots = new LinkedHashMap<>();
    private final Map<UUID, Bot> byEntity = new HashMap<>();
    private final Map<UUID, Bot> bySkin = new HashMap<>();
    private March march;
    private BukkitTask task;
    private BukkitTask skinTask;

    public BotManager(GauntletBot plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, PERIOD);
        skinTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::syncSkins, 20L, 1L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (skinTask != null) {
            skinTask.cancel();
            skinTask = null;
        }
        destroyAll();
    }

    // ---------------------------------------------------------------- lookup

    public boolean isValidName(String name) {
        return NAME_PATTERN.matcher(name).matches() && !name.equalsIgnoreCase("all");
    }

    public boolean isValidTeam(String team) {
        return TEAM_PATTERN.matcher(team).matches()
                && !team.equalsIgnoreCase("none") && !team.equalsIgnoreCase("all");
    }

    public Bot get(String name) {
        return bots.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<Bot> all() {
        return bots.values();
    }

    public int count() {
        return bots.size();
    }

    public String uniqueName(String base) {
        int i = 1;
        while (bots.containsKey((base + "_" + i).toLowerCase(Locale.ROOT))) {
            i++;
        }
        return base + "_" + i;
    }

    public String nextName() {
        return uniqueName("Bot");
    }

    /** A realistic player-style name from the configured pool that no living bot is using. */
    public String randomName() {
        List<String> free = new ArrayList<>();
        for (String candidate : plugin.getConfig().getStringList("names")) {
            if (isValidName(candidate) && !bots.containsKey(candidate.toLowerCase(Locale.ROOT))) {
                free.add(candidate);
            }
        }
        if (!free.isEmpty()) {
            return free.get(ThreadLocalRandom.current().nextInt(free.size()));
        }
        List<String> pool = plugin.getConfig().getStringList("names");
        if (!pool.isEmpty()) {
            String base = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
            if (isValidName(base) && base.length() <= 13) {
                return uniqueName(base);
            }
        }
        return nextName();
    }

    /** The bot whose visible player model this entity is, if any. */
    public Bot skinOwner(Entity entity) {
        return bySkin.get(entity.getUniqueId());
    }

    public Bot find(Entity entity) {
        return byEntity.get(entity.getUniqueId());
    }

    public List<Bot> teamBots(String team) {
        List<Bot> out = new ArrayList<>();
        for (Bot bot : bots.values()) {
            if (bot.team != null && bot.team.equalsIgnoreCase(team)) {
                out.add(bot);
            }
        }
        return out;
    }

    /** The bots a formation applies to: its team if it has one, otherwise every bot. */
    public List<Bot> botsFor(FormationManager.Formation formation) {
        if (formation.getTeam() != null) {
            return teamBots(formation.getTeam());
        }
        return new ArrayList<>(bots.values());
    }

    public void setTeam(Bot bot, String team) {
        bot.team = team;
    }

    // ------------------------------------------------------------- lifecycle

    public Bot spawn(String name, String team, Location location) {
        World world = location.getWorld();
        if (world == null) {
            return null;
        }

        Mob mob;
        try {
            mob = world.spawn(location, mobClass());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Could not spawn a bot: " + e.getMessage());
            return null;
        }
        if (!mob.isValid()) {
            mob.remove();
            return null;
        }

        setup(mob, name);

        Bot bot = new Bot(mob, name);
        bot.team = team;
        bots.put(name.toLowerCase(Locale.ROOT), bot);
        byEntity.put(mob.getUniqueId(), bot);
        attachSkin(bot);
        return bot;
    }

    // ------------------------------------------------------------------ skins

    /**
     * On 1.21.9 and newer the bot is shown as a player-shaped mannequin that follows the invisible
     * mob. Older versions have no such entity, so the bot stays a plain mob there.
     */
    private void attachSkin(Bot bot) {
        if (!plugin.getConfig().getBoolean("bot.player-skin", true)) {
            return;
        }
        EntityType type = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft("mannequin"));
        if (type == null || !bot.mob.isValid()) {
            return;
        }
        try {
            Entity spawned = bot.mob.getWorld().spawnEntity(bot.mob.getLocation(), type);
            if (!(spawned instanceof LivingEntity skin)) {
                spawned.remove();
                return;
            }
            skin.setGravity(false);
            skin.setCollidable(false);
            skin.setPersistent(false);
            skin.customName(Component.text(bot.name));
            skin.setCustomNameVisible(true);
            invoke(skin, "setDescription", null);
            invoke(skin, "setImmovable", true);

            bot.mob.setInvisible(true);
            bot.mob.setCustomNameVisible(false);

            bot.skin = skin;
            bySkin.put(skin.getUniqueId(), bot);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Could not create the player model: " + e.getMessage());
        }
    }

    private static void invoke(Object target, String method, Object argument) {
        for (java.lang.reflect.Method candidate : target.getClass().getMethods()) {
            if (candidate.getName().equals(method) && candidate.getParameterCount() == 1) {
                try {
                    candidate.invoke(target, argument);
                } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
                    // Not essential, the model works without it.
                }
                return;
            }
        }
    }

    private void removeSkin(Bot bot) {
        if (bot.skin != null) {
            bySkin.remove(bot.skin.getUniqueId());
            bot.skin.remove();
            bot.skin = null;
        }
    }

    private void syncSkins() {
        for (Bot bot : new ArrayList<>(bots.values())) {
            if (bot.skin == null || !bot.mob.isValid()) {
                continue;
            }
            if (!bot.skin.isValid()) {
                bySkin.remove(bot.skin.getUniqueId());
                bot.skin = null;
                attachSkin(bot);
                continue;
            }
            Location to = bot.mob.getLocation();
            Location at = bot.skin.getLocation();
            if (!to.getWorld().equals(at.getWorld()) || to.distanceSquared(at) > 1.0E-4
                    || to.getYaw() != at.getYaw() || to.getPitch() != at.getPitch()) {
                bot.skin.teleport(to);
            }
        }
    }

    /** A hit on the player model counts as a hit on the bot itself. */
    public void forwardDamage(Bot bot, double amount, Entity damager) {
        if (!bot.mob.isValid()) {
            return;
        }
        bot.mob.damage(amount, damager);
        if (bot.skin != null) {
            bot.skin.playHurtAnimation(damager.getLocation().getYaw());
        }
    }

    /** Spawns several bots with random names, scattered around the center. */
    public List<Bot> massSpawn(int count, String team, Location center) {
        List<Bot> spawned = new ArrayList<>();
        World world = center.getWorld();
        if (world == null) {
            return spawned;
        }
        double radius = Math.max(3.0, Math.sqrt(count) * 1.5);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = Math.sqrt(random.nextDouble()) * radius;
            Location spot = FormationManager.ground(world,
                    center.getX() + Math.cos(angle) * distance,
                    center.getY(),
                    center.getZ() + Math.sin(angle) * distance,
                    random.nextFloat() * 360f);
            Bot bot = spawn(randomName(), team, spot);
            if (bot != null) {
                spawned.add(bot);
            }
        }
        return spawned;
    }

    private Class<? extends Mob> mobClass() {
        String raw = plugin.getConfig().getString("bot.type", "ZOMBIE").toUpperCase(Locale.ROOT);
        return switch (raw) {
            case "HUSK" -> Husk.class;
            case "SKELETON" -> Skeleton.class;
            case "WITHER_SKELETON" -> WitherSkeleton.class;
            default -> Zombie.class;
        };
    }

    private void setup(Mob mob, String name) {
        // A natural-style spawn can add a chicken jockey or random gear; undo that.
        Entity vehicle = mob.getVehicle();
        if (vehicle != null) {
            vehicle.remove();
        }
        if (mob instanceof Ageable ageable) {
            ageable.setAdult();
        }

        EntityEquipment equipment = mob.getEquipment();
        if (equipment != null) {
            equipment.setHelmet(null);
            equipment.setChestplate(null);
            equipment.setLeggings(null);
            equipment.setBoots(null);
            equipment.setItemInOffHand(null);
            equipment.setItemInMainHand(null);

            equipment.setHelmetDropChance(0f);
            equipment.setChestplateDropChance(0f);
            equipment.setLeggingsDropChance(0f);
            equipment.setBootsDropChance(0f);
            equipment.setItemInMainHandDropChance(0f);
            equipment.setItemInOffHandDropChance(0f);
        }

        // Undead mobs would burn in daylight.
        mob.addPotionEffect(new PotionEffect(
                PotionEffectType.FIRE_RESISTANCE, PotionEffect.INFINITE_DURATION, 0, false, false));

        mob.setCanPickupItems(false);
        mob.setRemoveWhenFarAway(false);
        mob.setPersistent(false);
        mob.customName(Component.text(name));
        mob.setCustomNameVisible(true);

        // No wandering and no automatic targeting. Swimming and looking around stay.
        var goals = Bukkit.getMobGoals();
        goals.removeAllGoals(mob, GoalType.TARGET);
        goals.removeAllGoals(mob, GoalType.MOVE);
        mob.setTarget(null);

        Pathfinder pathfinder = mob.getPathfinder();
        pathfinder.setCanFloat(true);
        pathfinder.setCanOpenDoors(true);
        pathfinder.setCanPassDoors(true);
    }

    /** Removes a bot and its entity. */
    public void destroy(Bot bot) {
        unregister(bot);
        bot.mob.remove();
    }

    /** Forgets a bot whose entity is already gone or dead. */
    private void unregister(Bot bot) {
        removeSkin(bot);
        bots.remove(bot.name.toLowerCase(Locale.ROOT));
        byEntity.remove(bot.mob.getUniqueId());
        if (march != null) {
            march.bots.remove(bot);
        }
    }

    public int destroyAll() {
        int count = bots.size();
        march = null;
        for (Bot bot : new ArrayList<>(bots.values())) {
            destroy(bot);
        }
        return count;
    }

    // -------------------------------------------------------------- behavior

    private void clearMovement(Bot bot) {
        bot.destination = null;
        bot.facingYaw = null;
        bot.arrived = false;
        bot.moveTicks = 0;
        bot.repath = 0;
        if (march != null) {
            march.bots.remove(bot);
        }
        if (bot.mob.isValid()) {
            bot.mob.getPathfinder().stopPathfinding();
        }
    }

    public void attack(Bot bot, LivingEntity target) {
        clearMovement(bot);
        bot.mode = Mode.ATTACK;
        bot.targetId = target.getUniqueId();
    }

    public void follow(Bot bot, Player player) {
        clearMovement(bot);
        bot.mode = Mode.FOLLOW;
        bot.targetId = player.getUniqueId();
    }

    public void stop(Bot bot) {
        clearMovement(bot);
        bot.mode = Mode.IDLE;
        bot.targetId = null;
    }

    /** Sends a bot to a spot and keeps it there. */
    private void holdAt(Bot bot, Location destination, float yaw) {
        clearMovement(bot);
        bot.mode = Mode.FORMATION;
        bot.targetId = null;
        bot.destination = destination;
        bot.facingYaw = yaw;
    }

    // ------------------------------------------------------------- formations

    /** Moves the bots into the formation, every bot to its own slot. Returns how many bots got a slot. */
    public int applyFormation(FormationManager.Formation formation, Location anchor, List<Bot> list) {
        double front = plugin.getConfig().getDouble("formation.front-offset", 3.0);
        int count = Math.min(list.size(), formation.size());
        for (int i = 0; i < count; i++) {
            Location slot = FormationManager.slotLocation(anchor, formation.slot(i), front);
            holdAt(list.get(i), slot, anchor.getYaw());
        }
        return count;
    }

    // ------------------------------------------------------------------ march

    public boolean isMarching() {
        return march != null;
    }

    /** Starts an advance in the direction the anchor faces. A null formation means a simple line. */
    public int startMarch(FormationManager.Formation formation, Location start, List<Bot> list) {
        march = null;
        if (list.isEmpty()) {
            return 0;
        }

        double front = plugin.getConfig().getDouble("formation.front-offset", 3.0);
        List<double[]> slots;
        int count;
        if (formation == null) {
            double spacing = plugin.getConfig().getDouble("formation.spacing", 2.0);
            slots = FormationManager.preset("line", list.size(), spacing);
            count = list.size();
        } else {
            slots = new ArrayList<>();
            for (int i = 0; i < formation.size(); i++) {
                slots.add(formation.slot(i));
            }
            count = Math.min(list.size(), formation.size());
        }

        List<Bot> marching = new ArrayList<>(list.subList(0, count));
        March created = new March(marching, slots, start.clone(), front);
        for (int i = 0; i < marching.size(); i++) {
            Bot bot = marching.get(i);
            clearMovement(bot);
            bot.mode = Mode.MARCH;
            bot.targetId = null;
            bot.destination = FormationManager.slotLocation(created.anchor, slots.get(i), front);
        }
        march = created;
        return count;
    }

    /** Ends the march. Bots keep standing where their slots are. */
    public void stopMarch() {
        March current = march;
        march = null;
        if (current == null) {
            return;
        }
        for (Bot bot : current.bots) {
            if (bot.mob.isValid() && bot.destination != null) {
                holdAt(bot, bot.destination, current.anchor.getYaw());
            }
        }
    }

    private void updateMarch() {
        March current = march;
        current.bots.removeIf(bot -> !bot.mob.isValid() || bots.get(bot.name.toLowerCase(Locale.ROOT)) != bot);
        if (current.bots.isEmpty()) {
            march = null;
            return;
        }

        FileConfiguration config = plugin.getConfig();
        double lagLimit = config.getDouble("march.max-lag", 6.0);

        double maxLag = 0;
        for (Bot bot : current.bots) {
            Location destination = bot.destination;
            if (destination != null && destination.getWorld() != null
                    && destination.getWorld().equals(bot.mob.getWorld())) {
                maxLag = Math.max(maxLag, bot.mob.getLocation().distance(destination));
            }
        }

        // The army waits for stragglers instead of leaving them behind.
        if (maxLag <= lagLimit) {
            double step = config.getDouble("march.speed", 2.5) * PERIOD / 20.0;
            current.anchor.add(current.directionX * step, 0, current.directionZ * step);
            Location ground = FormationManager.ground(current.anchor.getWorld(),
                    current.anchor.getX(), current.anchor.getY(), current.anchor.getZ(),
                    current.anchor.getYaw());
            current.anchor.setY(ground.getY());
        }

        for (int i = 0; i < current.bots.size(); i++) {
            current.bots.get(i).destination =
                    FormationManager.slotLocation(current.anchor, current.slots.get(i), current.front);
        }
    }

    // ------------------------------------------------------------------- tick

    private static boolean canTarget(Player player) {
        GameMode mode = player.getGameMode();
        return player.isOnline() && !player.isDead()
                && (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE);
    }

    private void tick() {
        if (march != null) {
            updateMarch();
        }

        FileConfiguration config = plugin.getConfig();
        boolean autoTarget = config.getBoolean("auto-target.enabled", false);
        double radius = config.getDouble("auto-target.radius", 16.0);

        for (Bot bot : new ArrayList<>(bots.values())) {
            if (!bot.mob.isValid()) {
                unregister(bot);
                continue;
            }
            if (bot.attackCooldown > 0) {
                bot.attackCooldown -= PERIOD;
            }
            if (bot.repath > 0) {
                bot.repath -= PERIOD;
            }

            switch (bot.mode) {
                case ATTACK -> tickAttack(bot);
                case FOLLOW -> tickFollow(bot);
                case FORMATION -> tickMove(bot, false);
                case MARCH -> tickMove(bot, true);
                case IDLE -> {
                    if (autoTarget) {
                        Player nearest = findNearestPlayer(bot.mob.getLocation(), radius);
                        if (nearest != null) {
                            attack(bot, nearest);
                        }
                    }
                }
            }
        }
    }

    private void tickAttack(Bot bot) {
        Mob mob = bot.mob;
        FileConfiguration config = plugin.getConfig();

        Entity found = bot.targetId == null ? null : Bukkit.getEntity(bot.targetId);
        LivingEntity target = found instanceof LivingEntity living ? living : null;
        if (target == null || !target.isValid() || target.isDead()
                || (target instanceof Player player && !canTarget(player))
                || !target.getWorld().equals(mob.getWorld())) {
            stop(bot);
            return;
        }

        Location from = mob.getLocation();
        Location to = target.getLocation();
        double range = config.getDouble("bot.attack-range", 2.6);
        boolean close = from.distance(to) <= range && Math.abs(from.getY() - to.getY()) < 2.5;

        if (close) {
            mob.getPathfinder().stopPathfinding();
            mob.lookAt(target);
            if (bot.attackCooldown <= 0) {
                mob.swingMainHand();
                if (bot.skin != null) {
                    bot.skin.swingMainHand();
                }
                mob.attack(target);
                bot.attackCooldown = config.getInt("bot.attack-interval-ticks", 12);
            }
        } else if (bot.repath <= 0) {
            mob.getPathfinder().moveTo(target, config.getDouble("bot.speed", 1.0));
            bot.repath = 10;
        }
    }

    private void tickFollow(Bot bot) {
        Mob mob = bot.mob;
        FileConfiguration config = plugin.getConfig();

        Player owner = bot.targetId == null ? null : Bukkit.getPlayer(bot.targetId);
        if (owner == null || !owner.isOnline() || !owner.getWorld().equals(mob.getWorld())) {
            stop(bot);
            return;
        }

        double distance = mob.getLocation().distance(owner.getLocation());
        if (distance > config.getDouble("bot.follow-distance", 3.0)) {
            if (bot.repath <= 0) {
                mob.getPathfinder().moveTo(owner, config.getDouble("bot.speed", 1.0));
                bot.repath = 10;
            }
        } else {
            mob.getPathfinder().stopPathfinding();
            mob.lookAt(owner);
        }
    }

    private void tickMove(Bot bot, boolean marching) {
        Mob mob = bot.mob;
        FileConfiguration config = plugin.getConfig();
        Location destination = bot.destination;

        if (destination == null || destination.getWorld() == null) {
            stop(bot);
            return;
        }
        if (!destination.getWorld().equals(mob.getWorld())) {
            mob.teleport(destination);
            return;
        }

        double distance = mob.getLocation().distance(destination);
        double speed = config.getDouble("bot.speed", 1.0);
        Pathfinder pathfinder = mob.getPathfinder();

        if (marching) {
            if (distance > 0.8 && bot.repath <= 0) {
                pathfinder.moveTo(destination, speed);
                bot.repath = 10;
            }
            return;
        }

        if (bot.arrived) {
            if (distance <= 2.0) {
                return;
            }
            bot.arrived = false;
            bot.moveTicks = 0;
        }

        if (distance <= 1.2) {
            bot.arrived = true;
            pathfinder.stopPathfinding();
            faceForward(bot);
            return;
        }

        bot.moveTicks += PERIOD;
        int limit = config.getInt("formation.teleport-after-seconds", 20) * 20;
        if (limit > 0 && bot.moveTicks >= limit) {
            mob.teleport(destination);
            bot.moveTicks = 0;
            return;
        }

        if (bot.repath <= 0) {
            pathfinder.moveTo(destination, speed);
            bot.repath = 20;
        }
    }

    private void faceForward(Bot bot) {
        if (bot.facingYaw == null) {
            return;
        }
        Location at = bot.mob.getLocation();
        double yaw = Math.toRadians(bot.facingYaw);
        bot.mob.lookAt(at.getX() - Math.sin(yaw) * 8, at.getY() + 1.6, at.getZ() + Math.cos(yaw) * 8);
    }

    private Player findNearestPlayer(Location from, double radius) {
        if (from.getWorld() == null) {
            return null;
        }
        Player best = null;
        double bestDistance = radius * radius;
        for (Player player : from.getWorld().getPlayers()) {
            if (!canTarget(player)) {
                continue;
            }
            double distance = player.getLocation().distanceSquared(from);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = player;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- events

    /** Revenge mode: a bot that gets hit by a player starts attacking that player. */
    public void onDamaged(Entity victim, Entity damager) {
        FileConfiguration config = plugin.getConfig();
        if (!config.getBoolean("revenge-mode", true)) {
            return;
        }
        Bot bot = find(victim);
        if (bot == null || !(damager instanceof Player player) || !canTarget(player)) {
            return;
        }
        boolean inFormation = bot.mode == Mode.FORMATION || bot.mode == Mode.MARCH;
        if (inFormation && !config.getBoolean("revenge-in-formation", false)) {
            return;
        }
        if (bot.mode != Mode.ATTACK) {
            attack(bot, player);
        }
    }

    public void onDeath(EntityDeathEvent event) {
        Bot bot = find(event.getEntity());
        if (bot == null) {
            return;
        }
        if (!plugin.getConfig().getBoolean("bot.drop-items", false)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
        unregister(bot);
        if (plugin.getConfig().getBoolean("death-messages", true)) {
            announceDeath(event.getEntity(), bot.name);
        }
    }

    /** "Bot was slain by X", followed by "Bot left the game". */
    private void announceDeath(LivingEntity victim, String botName) {
        LanguageManager lang = plugin.getLanguageManager();
        String killer = null;
        if (victim.getLastDamageCause() instanceof EntityDamageByEntityEvent hit) {
            Entity source = hit.getDamager();
            if (source instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
                source = shooter;
            }
            Bot killerBot = find(source);
            killer = killerBot != null ? killerBot.name : source.getName();
        }

        if (killer != null) {
            lang.broadcast("death.by",
                    Placeholder.unparsed("bot", botName), Placeholder.unparsed("killer", killer));
        } else {
            lang.broadcast("death.generic", Placeholder.unparsed("bot", botName));
        }
        lang.broadcast("death.left", Placeholder.unparsed("bot", botName));
    }
}
