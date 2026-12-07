package com.gauntletbot;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;

public final class BotListener implements Listener {

    private final BotManager bots;

    public BotListener(BotManager bots) {
        this.bots = bots;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            damager = shooter;
        }
        bots.onDamaged(event.getEntity(), damager);
    }

    /** The visible player model takes no damage itself; its hits go to the real bot. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSkinDamage(EntityDamageEvent event) {
        BotManager.Bot bot = bots.skinOwner(event.getEntity());
        if (bot == null) {
            return;
        }
        event.setCancelled(true);
        if (event instanceof EntityDamageByEntityEvent byEntity) {
            bots.forwardDamage(bot, byEntity.getDamage(), byEntity.getDamager());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent event) {
        bots.onDeath(event);
    }

    /** Bots only attack what the plugin tells them to, never on their own. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent event) {
        if (bots.find(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    /** Stops zombies from turning into drowned (which would replace the bot entity). */
    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent event) {
        if (bots.find(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }
}
