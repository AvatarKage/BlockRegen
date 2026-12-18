package nl.aurorion.blockregen.listener;

import com.cryptomorin.xseries.XMaterial;
import lombok.extern.java.Log;
import nl.aurorion.blockregen.BlockRegenPlugin;
import nl.aurorion.blockregen.regeneration.EventControl;
import nl.aurorion.blockregen.regeneration.RegenerationEventType;
import nl.aurorion.blockregen.util.BukkitVersions;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.sk89q.worldguard.config.WorldConfiguration.log;

@Log
public class RegenerationListener implements Listener {

    private final BlockRegenPlugin plugin;

    public RegenerationListener(BlockRegenPlugin plugin) {
        this.plugin = plugin;
    }

    // Block trampling
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.PHYSICAL || event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }

        Block block = event.getClickedBlock();

        if (block == null) {
            // shouldn't happen with trampling
            return;
        }

        XMaterial xMaterial = plugin.getBlockType(block);
        if (xMaterial != XMaterial.FARMLAND) {
            return;
        }

        Player player = event.getPlayer();
        Block cropBlock = block.getRelative(BlockFace.UP);

        plugin.getRegenerationEventHandler().handleEvent(cropBlock, player, event, new EventControl<PlayerInteractEvent>() {
            @Override
            public void cancelDrops() {
                //
            }

            @Override
            public void cancel() {
                event.setCancelled(true);
            }

            @Override
            public int getDefaultExperience() {
                return 0;
            }
        }, RegenerationEventType.TRAMPLING);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlock();

        int defaultExperience = event.getExpToDrop();

        plugin.getRegenerationEventHandler().handleEvent(block, player, event, new EventControl<BlockBreakEvent>() {
            @Override
            public void cancelDrops() {
                // We're dropping the items ourselves.
                if (BukkitVersions.isCurrentAbove("1.8", false)) {
                    event.setDropItems(false);
                    log.fine(() -> "Cancelled BlockDropItemEvent");
                }

                event.setExpToDrop(0);
            }

            @Override
            public int getDefaultExperience() {
                return defaultExperience;
            }

            @Override
            public void cancel() {
                event.setCancelled(true);
            }
        }, RegenerationEventType.BLOCK_BREAK);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBrushLeftClickBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (XMaterial.matchXMaterial(mainHand) == XMaterial.BRUSH) {
            event.setCancelled(true);
        }
    }

    private final Map<UUID, BukkitTask> activeHolds = new HashMap<>();

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBrushInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        ItemStack item = event.getItem();

        if (block == null || item == null || plugin.getBlockType(block) != XMaterial.SNOW) {
            return;
        }

        int x = block.getX();
        int z = block.getZ();

        int minX = 159;
        int maxX = 167;
        int minZ = -433;
        int maxZ = -411;

        if (x < minX || x > maxX || z < minZ || z > maxZ) {
            return;
        }

        if (XMaterial.matchXMaterial(item) != XMaterial.BRUSH) {
            return;
        }

        UUID uuid = player.getUniqueId();

        if (activeHolds.containsKey(uuid)) {
            return;
        }

        final long startTimeMs = System.currentTimeMillis();
        final Block targetBlock = block;

        BukkitTask task = new BukkitRunnable() {
            @Override
            public void run() {
                if (!player.isOnline() || player.isDead()) {
                    cancelHold(uuid);
                    return;
                }

                ItemStack currentItem = player.getInventory().getItemInMainHand();
                if (XMaterial.matchXMaterial(currentItem) != XMaterial.BRUSH) {
                    cancelHold(uuid);
                    return;
                }

                if (plugin.getBlockType(targetBlock) != XMaterial.SNOW
                        || !targetBlock.getWorld().equals(player.getWorld())
                        || targetBlock.getLocation().distanceSquared(player.getLocation()) > 36.0) {
                    cancelHold(uuid);
                    return;
                }

                Block lookingAt = player.getTargetBlockExact(6);
                if (lookingAt == null || !lookingAt.equals(targetBlock)) {
                    cancelHold(uuid);
                    return;
                }

                long elapsedMs = System.currentTimeMillis() - startTimeMs;
                if (elapsedMs >= 1000L) {
                    cancelHold(uuid);

                    BlockBreakEvent breakEvent = new BlockBreakEvent(targetBlock, player);
                    onBreak(breakEvent);

                    if (!breakEvent.isCancelled()) {
                        targetBlock.setType(Material.AIR);
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 2L);

        activeHolds.put(uuid, task);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        cancelHold(uuid);
    }

    private void cancelHold(UUID uuid) {
        BukkitTask task = activeHolds.remove(uuid);
        if (task != null) {
            task.cancel();
        }
    }
}
