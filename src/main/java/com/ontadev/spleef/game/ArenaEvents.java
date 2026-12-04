package com.ontadev.spleef.game;

import com.ontadev.libs.ioc.annotation.AutoListener;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.message.Message;
import com.ontadev.spleef.arena.ArenaEditor;
import com.ontadev.spleef.arena.EditorTools;
import com.ontadev.spleef.menu.MenuService;
import com.ontadev.spleef.player.PlayerSessions;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;

@Component
@AutoListener
@RequiredArgsConstructor
public class ArenaEvents implements Listener {
    private static final Message COMMANDS_DISABLED = new Message("<red>До конца матча команды недоступны.");

    private final ArenaEditor editor;
    private final EditorTools editorTools;
    private final MatchService matches;
    private final Matchmaking matchmaking;
    private final MenuService menus;
    private final PlayerSessions sessions;

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        PlayerQuitEvent.QuitReason reason = event.getReason();
        if (reason == PlayerQuitEvent.QuitReason.DISCONNECTED || reason == PlayerQuitEvent.QuitReason.TIMED_OUT) {
            Match match = matches.matchFor(playerId);
            if (match != null) {
                match.recordCountdownDisconnect(playerId);
            }
        }

        sessions.leave(player);
        matchmaking.leaveParty(playerId);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) {
        sessions.recoverAtLogin(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void blockMatchCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!matches.hasMatch(player.getUniqueId())) {
            return;
        }

        event.setCancelled(true);
        player.sendMessage(COMMANDS_DISABLED.getFirstComponentParsed());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void breakBlock(BlockBreakEvent event) {
        World world = event.getBlock().getWorld();
        if (!sessions.isProtectedWorld(world)) {
            return;
        }

        if (editor.mayEditBlocks(event.getPlayer(), world)) {
            editor.editorHere(event.getPlayer()).markBlocksChanged();
            event.setDropItems(false);
            return;
        }

        Match match = matches.matchIn(world);
        if (match == null || !match.canBreak(event.getPlayer(), event.getBlock())) {
            event.setCancelled(true);
        } else {
            event.setDropItems(false);
            event.setExpToDrop(0);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void countSnow(BlockBreakEvent event) {
        Material material = event.getBlock().getType();
        if (material != Material.SNOW_BLOCK) {
            return;
        }

        Match match = matches.matchIn(event.getBlock().getWorld());
        if (match != null && match.canBreak(event.getPlayer(), event.getBlock())) {
            match.countSnow(event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || event.getTo() == null) {
            return;
        }

        Match match = matches.matchFor(event.getPlayer().getUniqueId());
        Location from = event.getFrom();
        Location to = event.getTo();
        if (match != null && match.isCountingDown() && from.getWorld() == match.world()
                && (from.getX() != to.getX() || from.getZ() != to.getZ())) {
            event.setTo(new Location(from.getWorld(), from.getX(), from.getY(), from.getZ(), to.getYaw(), to.getPitch()));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void enterWorld(PlayerTeleportEvent event) {
        Location target = event.getTo();
        if (target == null || target.getWorld() == event.getFrom().getWorld()) {
            return;
        }

        UUID id = event.getPlayer().getUniqueId();
        World destination = target.getWorld();
        Match match = matches.matchIn(destination);
        ArenaEditor.Editor editing = editor.session(id);

        if ((match != null && matches.matchFor(id) != match)
                || (editor.owns(destination)
                    && (editing == null || editing.getWorld() == null || editing.getWorld().requireWorld() != destination))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void changedWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        ArenaEditor.Editor editing = editor.session(player.getUniqueId());
        if (editing != null && editing.getWorld() != null && editing.getWorld().requireWorld() == event.getFrom()) {
            editor.closeEditor(player, false);
        }

        Match match = matches.matchFor(player.getUniqueId());
        if (match != null && match.world() == event.getFrom()) {
            match.leave(player, false);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        World world = event.getBlock().getWorld();
        if (!sessions.isProtectedWorld(world)) {
            return;
        }

        if (editor.mayEditBlocks(event.getPlayer(), world)) {
            editor.editorHere(event.getPlayer()).markBlocksChanged();
        } else {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void explode(EntityExplodeEvent event) {
        if (sessions.isProtectedWorld(event.getLocation().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void explode(BlockExplodeEvent event) {
        if (sessions.isProtectedWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void damage(EntityDamageEvent event) {
        if (sessions.isProtectedWorld(event.getEntity().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void interact(PlayerInteractEvent event) {
        World world = event.getPlayer().getWorld();
        if (!sessions.isProtectedWorld(world)) {
            return;
        }

        Player player = event.getPlayer();
        if (editor.editorHere(player) != null && event.getHand() == EquipmentSlot.HAND) {
            String tool = editorTools.type(event.getItem());
            Action action = event.getAction();

            if (EditorTools.MENU.equals(tool)) {
                event.setCancelled(true);
                if (action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) {
                    menus.open(player, "editor");
                }
                return;
            }

            if (EditorTools.CORNERS.equals(tool)) {
                event.setCancelled(true);
                if (event.getClickedBlock() != null
                        && (action == Action.LEFT_CLICK_BLOCK || action == Action.RIGHT_CLICK_BLOCK)) {
                    editor.selectCorner(player, action == Action.LEFT_CLICK_BLOCK, event.getClickedBlock().getLocation());
                }
                return;
            }
        }

        if (editor.mayEditBlocks(player, world)) {
            return;
        }

        Match match = matches.matchIn(world);
        if (event.getAction() != Action.LEFT_CLICK_BLOCK || match == null
                || !match.canBreak(event.getPlayer(), event.getClickedBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void interact(PlayerInteractEntityEvent event) {
        if (sessions.isProtectedWorld(event.getPlayer().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void drop(PlayerDropItemEvent event) {
        if (sessions.isProtectedWorld(event.getPlayer().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void pickup(EntityPickupItemEvent event) {
        if (sessions.isProtectedWorld(event.getEntity().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void openInventory(InventoryOpenEvent event) {
        if (sessions.isProtectedWorld(event.getPlayer().getWorld()) && event.getInventory().getLocation() != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void fillBucket(PlayerBucketFillEvent event) {
        if (sessions.isProtectedWorld(event.getPlayer().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void emptyBucket(PlayerBucketEmptyEvent event) {
        if (sessions.isProtectedWorld(event.getPlayer().getWorld())) {
            event.setCancelled(true);
        }
    }

}
