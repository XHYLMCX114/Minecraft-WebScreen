package io.github.webscreen.screen;

import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ScreenInteractionListener implements Listener {

    private static final long CLICK_COOLDOWN_MS = 140L;

    private final ScreenManager manager;
    private final Map<UUID, long[]> cooldowns = new ConcurrentHashMap<>();

    public ScreenInteractionListener(ScreenManager manager) {
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        WebScreen screen = manager.getByFrame(event.getRightClicked());
        if (screen == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        if (!allow(player.getUniqueId(), 1)) {
            return;
        }
        screen.click(player, "right");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                && event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        WebScreen screen = manager.findScreenAt(player);
        if (screen == null) {
            return;
        }
        ScreenGeometry.Hit hit = screen.geometry().raycast(player, manager.config().viewDistance);
        if (hit == null || screen.isOccluded(player, hit)) {
            return;
        }
        event.setCancelled(true);
        if (!allow(player.getUniqueId(), 1)) {
            return;
        }
        screen.click(player, "right");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) {
            return;
        }
        Player player = event.getPlayer();
        WebScreen screen = manager.findScreenAt(player);
        if (screen == null) {
            return;
        }
        ScreenGeometry.Hit hit = screen.geometry().raycast(player, manager.config().viewDistance);
        if (hit == null || screen.isOccluded(player, hit)) {
            return;
        }
        if (!allow(player.getUniqueId(), 0)) {
            return;
        }
        screen.click(player, "left");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onFrameDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof ItemFrame && manager.isScreenFrame(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onFrameBreak(HangingBreakEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof ItemFrame && manager.isScreenFrame(entity)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        manager.removeViewer(playerId);
        cooldowns.remove(playerId);
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        manager.removeViewer(event.getPlayer().getUniqueId());
    }

    private boolean allow(UUID playerId, int button) {
        long now = System.currentTimeMillis();
        long[] times = cooldowns.computeIfAbsent(playerId, ignored -> new long[]{0L, 0L});
        if (now - times[button] < CLICK_COOLDOWN_MS) {
            return false;
        }
        times[button] = now;
        return true;
    }
}
