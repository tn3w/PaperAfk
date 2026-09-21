package dev.tn3w.paperafk;

import java.util.Arrays;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.Jukebox;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

final class JukeboxMenu implements Listener {
    private static final List<Material> DISCS =
            Arrays.stream(Material.values()).filter(Material::isRecord).toList();
    private static final int SIZE = (DISCS.size() / 9 + 2) * 9;

    private final NamespacedKey preferenceKey;

    JukeboxMenu(Plugin plugin) {
        preferenceKey = new NamespacedKey(plugin, "jukebox_preference");
    }

    private static final class Holder implements InventoryHolder {
        private final Block jukebox;
        private final Inventory inventory;

        Holder(Block jukebox) {
            this.jukebox = jukebox;
            var title = Component.text("Jukebox", NamedTextColor.BLUE);
            this.inventory = Bukkit.createInventory(this, SIZE, title);
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    void open(Player player, Block jukebox) {
        Inventory inventory = new Holder(jukebox).getInventory();

        DISCS.forEach(disc -> inventory.addItem(new ItemStack(disc)));
        var stop = new ItemStack(Material.BARRIER);
        var stopLabel = Component.text("Stop", NamedTextColor.RED);
        stop.editMeta(meta -> meta.displayName(stopLabel));
        inventory.setItem(SIZE - 5, stop);
        player.openInventory(inventory);
    }

    void playPreference(Player player, Block jukebox) {
        String saved = player.getPersistentDataContainer()
                .get(preferenceKey, PersistentDataType.STRING);
        Material disc = saved == null ? null : Material.matchMaterial(saved);
        if (disc != null && disc.isRecord()) play(jukebox, disc);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);

        ItemStack item = event.getCurrentItem();
        if (item == null || !(event.getWhoClicked() instanceof Player player)) return;

        var preferences = player.getPersistentDataContainer();
        if (item.getType() == Material.BARRIER) {
            stop(holder.jukebox);
            preferences.remove(preferenceKey);
        } else if (item.getType().isRecord()) {
            play(holder.jukebox, item.getType());
            String discName = item.getType().name();
            preferences.set(preferenceKey, PersistentDataType.STRING, discName);
        } else {
            return;
        }
        player.closeInventory();
    }

    private static void play(Block block, Material disc) {
        if (!(block.getState() instanceof Jukebox jukebox)) return;
        jukebox.stopPlaying();
        jukebox.setRecord(new ItemStack(disc));
        jukebox.update(true);
    }

    private static void stop(Block block) {
        if (!(block.getState() instanceof Jukebox jukebox)) return;
        jukebox.stopPlaying();
        jukebox.setRecord(null);
        jukebox.update(true);
    }
}
