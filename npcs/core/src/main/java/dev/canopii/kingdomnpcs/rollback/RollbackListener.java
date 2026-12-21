package dev.canopii.kingdomnpcs.rollback;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Puts the natural consequences of a running scene into its journal: blocks destroyed by its
 * explosions, fire spreading and burning, sand falling, water flowing and items dropping inside
 * the scene's area.
 *
 * <p>Protection plugins (WorldGuard, GriefPrevention, ...) cancel explosions or take blocks out of
 * them in protected regions. Explosions the scene itself set off may go through anyway when
 * {@code scenes.bypass-protection} is on: the scene puts every block back when it stops. Explosions
 * caused by players are never let through.</p>
 */
public final class RollbackListener implements Listener {

    /** The scene settings this listener needs. */
    public record Settings(boolean bypassProtection, boolean explosionDrops) {
    }

    private record Claim(WorldJournal journal, List<Block> blocks, boolean own) {
    }

    private final Journals journals;
    private final Supplier<Settings> settings;
    private final Map<Object, Claim> claims = new IdentityHashMap<>();

    public RollbackListener(Journals journals, Supplier<Settings> settings) {
        this.journals = journals;
        this.settings = settings;
    }

    // ------------------------------------------------------------------ explosions

    @EventHandler(priority = EventPriority.LOWEST)
    public void claimEntityExplosion(EntityExplodeEvent event) {
        if (journals.isEmpty()) {
            return;
        }
        Entity entity = event.getEntity();
        WorldJournal own = journals.ownerOf(entity.getUniqueId());
        if (own == null) {
            own = journals.exploding();
        }
        WorldJournal journal = own != null ? own : journals.covering(event.getLocation());
        if (journal != null) {
            claims.put(event, new Claim(journal, new ArrayList<>(event.blockList()), own != null));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void claimBlockExplosion(BlockExplodeEvent event) {
        if (journals.isEmpty()) {
            return;
        }
        WorldJournal own = journals.exploding();
        WorldJournal journal = own != null ? own : journals.covering(event.getBlock().getLocation());
        if (journal != null) {
            claims.put(event, new Claim(journal, new ArrayList<>(event.blockList()), own != null));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void allowEntityExplosion(EntityExplodeEvent event) {
        Claim claim = claims.get(event);
        if (claim != null && claim.own()) {
            Settings s = settings.get();
            if (s.bypassProtection()) {
                restore(event.blockList(), claim.blocks());
                event.setCancelled(false);
            }
            if (!s.explosionDrops()) {
                event.setYield(0f);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void allowBlockExplosion(BlockExplodeEvent event) {
        Claim claim = claims.get(event);
        if (claim != null && claim.own()) {
            Settings s = settings.get();
            if (s.bypassProtection()) {
                restore(event.blockList(), claim.blocks());
                event.setCancelled(false);
            }
            if (!s.explosionDrops()) {
                event.setYield(0f);
            }
        }
    }

    private static void restore(List<Block> list, List<Block> original) {
        if (list.size() != original.size()) {
            list.clear();
            list.addAll(original);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void recordEntityExplosion(EntityExplodeEvent event) {
        Claim claim = claims.remove(event);
        if (claim != null && !event.isCancelled()) {
            record(claim.journal(), event.blockList(), event.getLocation(), event.getYield());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void recordBlockExplosion(BlockExplodeEvent event) {
        Claim claim = claims.remove(event);
        if (claim != null && !event.isCancelled()) {
            record(claim.journal(), event.blockList(), event.getBlock().getLocation(), event.getYield());
        }
    }

    private static void record(WorldJournal journal, List<Block> blocks, Location centre, float yield) {
        journal.include(centre, 8);
        for (Block block : blocks) {
            journal.record(block);
        }
    }

    // ------------------------------------------------------------------ follow-up changes in the area

    private void follow(Block block) {
        if (journals.isEmpty()) {
            return;
        }
        WorldJournal journal = journals.covering(block.getLocation());
        if (journal != null) {
            journal.record(block);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        follow(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        follow(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        follow(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        follow(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        follow(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        follow(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        follow(event.getToBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            follow(event.getBlock());
        }
    }

    /** Items, falling blocks, arrows and TNT that appear in the area are removed on rollback. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent event) {
        if (journals.isEmpty()) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof LivingEntity) {
            return;
        }
        WorldJournal journal = journals.covering(event.getLocation());
        if (journal == null) {
            return;
        }
        // TNT set off by the scene's own explosions is the scene's; TNT a player lit is not.
        if (entity instanceof TNTPrimed tnt && !(tnt.getSource() instanceof Player)) {
            journal.explosive(entity);
        } else if (!(entity instanceof Projectile projectile) || !(projectile.getShooter() instanceof Player)) {
            journal.entity(entity);
        }
    }
}
