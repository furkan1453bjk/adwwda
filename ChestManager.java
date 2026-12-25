package de.siegekills;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class ChestManager implements Listener {

    public static final int DEFAULT_SLOTS = 150;
    private static final int PAGE_SIZE = 45;

    public enum Kind {
        HEAL("Heal 2", Material.SPLASH_POTION, PotionType.STRONG_HEALING),
        SPEED("Speed 2", Material.SPLASH_POTION, PotionType.STRONG_SWIFTNESS),
        STRENGTH("Strength 2", Material.SPLASH_POTION, PotionType.STRONG_STRENGTH),
        FIRERESISTANCE("Fire Resistance", Material.SPLASH_POTION, PotionType.LONG_FIRE_RESISTANCE),
        STEAK("Steak", Material.COOKED_BEEF, null),
        TNTMINECART("TNT Minecarts", Material.TNT_MINECART, null),
        XP("XP Bottles", Material.EXPERIENCE_BOTTLE, null),
        RAILS("Rails", Material.RAIL, null),
        COBBLESTONE("Cobblestone", Material.COBBLESTONE, null);

        final String title;
        final Material material;
        final PotionType potion;

        Kind(String title, Material material, PotionType potion) {
            this.title = title;
            this.material = material;
            this.potion = potion;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Kind parse(String text) {
            for (Kind kind : values()) {
                if (kind.name().equalsIgnoreCase(text)) return kind;
            }
            return null;
        }

        ItemStack createItem() {
            ItemStack item = new ItemStack(material);
            if (potion != null) {
                PotionMeta meta = (PotionMeta) item.getItemMeta();
                meta.setBasePotionType(potion);
                item.setItemMeta(meta);
            }
            return item;
        }
    }

    private record Pos(String world, int x, int y, int z) {
        static Pos of(Block b) {
            return new Pos(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
        }
    }

    private static class ChestHolder implements InventoryHolder {
        final Pos pos;
        final int page;

        ChestHolder(Pos pos, int page) {
            this.pos = pos;
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return null;
        }
    }

    private static final BlockFace[] SIDES = {
            BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    private final SiegeKills plugin;
    private final NamespacedKey key;
    private final File file;
    private final Map<Pos, Kind> chests = new LinkedHashMap<>();
    private final Map<Pos, ItemStack[]> virtualInventories = new HashMap<>();
    private final Map<UUID, Pos> openChests = new HashMap<>();
    private long nextRestock;

    public ChestManager(SiegeKills plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "restock_kind");
        this.file = new File(plugin.getDataFolder(), "chests.yml");
        load();
        scheduleNext();
    }

    private int slotCount() {
        return Math.max(54, plugin.getConfig().getInt("chests.slots", DEFAULT_SLOTS));
    }

    private int pageCount() {
        return (int) Math.ceil(slotCount() / (double) PAGE_SIZE);
    }

    private void scheduleNext() {
        long minutes = Math.max(1, plugin.getConfig().getLong("chests.restock-minutes", 10));
        nextRestock = System.currentTimeMillis() + minutes * 60_000L;
    }

    public void tick() {
        if (System.currentTimeMillis() < nextRestock) return;
        scheduleNext();
        boolean changed = false;
        for (Map.Entry<Pos, Kind> entry : new ArrayList<>(chests.entrySet())) {
            Pos pos = entry.getKey();
            World world = Bukkit.getWorld(pos.world());
            if (world == null) continue;
            if (!restock(world.getBlockAt(pos.x(), pos.y(), pos.z()), entry.getValue())) {
                chests.remove(pos);
                virtualInventories.remove(pos);
                changed = true;
            }
        }
        if (changed) save();
        if (!chests.isEmpty()) {
            Bukkit.broadcastMessage(SiegeKills.PREFIX + "§aAll resource chests (" + slotCount() + " slots) have been restocked!");
        }
    }

    private boolean restock(Block block, Kind kind) {
        if (!(block.getState() instanceof Chest)) return false;
        Pos pos = Pos.of(block);
        int slots = slotCount();
        ItemStack[] contents = new ItemStack[slots];
        int amount = plugin.getConfig().getInt("chests.amounts." + kind.id(), 9);
        int remaining = amount;

        for (int i = 0; i < slots && remaining > 0; i++) {
            ItemStack stack = kind.createItem();
            int maxStack = stack.getMaxStackSize();
            int put = Math.min(maxStack, remaining);
            stack.setAmount(put);
            contents[i] = stack;
            remaining -= put;
        }
        virtualInventories.put(pos, contents);
        return true;
    }

    public void showResources(CommandSender sender) {
        long seconds = Math.max(0, (nextRestock - System.currentTimeMillis()) / 1000);
        sender.sendMessage(SiegeKills.PREFIX + "Next restock in §a"
                + seconds / 60 + "m " + seconds % 60 + "s §7(" + slotCount() + " slots/chest)");
        if (chests.isEmpty()) {
            sender.sendMessage("§7No chests have been placed yet.");
        }
        chests.forEach((pos, kind) -> sender.sendMessage("§8- §e" + kind.title + " §7at §f"
                + pos.x() + " " + pos.y() + " " + pos.z() + " §7(" + pos.world() + ")"));
    }

    public ItemStack createChestItem(Kind kind) {
        ItemStack item = new ItemStack(Material.CHEST);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("§6Restock Chest: §e" + kind.title);
        meta.setLore(List.of(
                "§7Virtual storage: §e" + slotCount() + " slots",
                "§7Automatically refills every "
                        + plugin.getConfig().getLong("chests.restock-minutes", 10) + " minutes."
        ));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, kind.name());
        item.setItemMeta(meta);
        return item;
    }

    private void openVirtualChest(Player player, Pos pos, Kind kind, int page) {
        int totalPages = pageCount();
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        int slots = slotCount();
        ItemStack[] contents = virtualInventories.computeIfAbsent(pos, k -> new ItemStack[slots]);
        if (contents.length != slots) {
            ItemStack[] resized = new ItemStack[slots];
            System.arraycopy(contents, 0, resized, 0, Math.min(contents.length, slots));
            contents = resized;
            virtualInventories.put(pos, contents);
        }

        Inventory inv = Bukkit.createInventory(new ChestHolder(pos, safePage), 54,
                "§6" + kind.title + " §8(" + (safePage + 1) + "/" + totalPages + " • " + slots + " slots)");

        int start = safePage * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = start + i;
            if (idx < slots) {
                inv.setItem(i, contents[idx]);
            }
        }

        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta fm = filler.getItemMeta();
        fm.setDisplayName(" ");
        filler.setItemMeta(fm);
        for (int i = 45; i < 54; i++) {
            inv.setItem(i, filler);
        }

        if (safePage > 0) {
            ItemStack prev = new ItemStack(Material.ARROW);
            ItemMeta pm = prev.getItemMeta();
            pm.setDisplayName("§ePrevious Page");
            prev.setItemMeta(pm);
            inv.setItem(45, prev);
        }

        ItemStack info = new ItemStack(Material.CHEST);
        ItemMeta im = info.getItemMeta();
        im.setDisplayName("§6Restock Chest: §e" + slots + " Slots");
        im.setLore(List.of("§7Page " + (safePage + 1) + " of " + totalPages));
        info.setItemMeta(im);
        inv.setItem(49, info);

        if (safePage + 1 < totalPages) {
            ItemStack next = new ItemStack(Material.ARROW);
            ItemMeta nm = next.getItemMeta();
            nm.setDisplayName("§eNext Page");
            next.setItemMeta(nm);
            inv.setItem(53, next);
        }

        openChests.put(player.getUniqueId(), pos);
        player.openInventory(inv);
    }

    private void syncPageToStorage(Inventory topInv, ChestHolder holder) {
        int slots = slotCount();
        ItemStack[] contents = virtualInventories.computeIfAbsent(holder.pos, k -> new ItemStack[slots]);
        if (contents.length != slots) {
            ItemStack[] resized = new ItemStack[slots];
            System.arraycopy(contents, 0, resized, 0, Math.min(contents.length, slots));
            contents = resized;
            virtualInventories.put(holder.pos, contents);
        }
        int start = holder.page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = start + i;
            if (idx < slots) {
                contents[idx] = topInv.getItem(i);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChestOpen(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.CHEST) return;
        Pos pos = Pos.of(block);
        Kind kind = chests.get(pos);
        if (kind == null) return;

        event.setCancelled(true);
        openVirtualChest(event.getPlayer(), pos, kind, 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVirtualClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof ChestHolder holder)) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;

        int rawSlot = event.getRawSlot();
        if (rawSlot >= 45 && rawSlot < 54) {
            event.setCancelled(true);
            Kind kind = chests.get(holder.pos);
            if (kind == null) return;
            syncPageToStorage(event.getInventory(), holder);
            if (rawSlot == 45 && holder.page > 0) {
                openVirtualChest(player, holder.pos, kind, holder.page - 1);
            } else if (rawSlot == 53 && holder.page + 1 < pageCount()) {
                openVirtualChest(player, holder.pos, kind, holder.page + 1);
            }
            return;
        }

        Bukkit.getScheduler().runTask(plugin, () -> syncPageToStorage(event.getInventory(), holder));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVirtualDrag(InventoryDragEvent event) {
        if (!(event.getInventory().getHolder() instanceof ChestHolder holder)) return;
        Bukkit.getScheduler().runTask(plugin, () -> syncPageToStorage(event.getInventory(), holder));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (block.getType() != Material.CHEST) return;

        ItemMeta meta = event.getItemInHand().getItemMeta();
        String id = meta == null ? null
                : meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        Kind kind = id == null ? null : Kind.parse(id);

        // Prevent double chests with restock chests
        for (BlockFace side : SIDES) {
            Block neighbour = block.getRelative(side);
            if (neighbour.getType() == Material.CHEST
                    && (kind != null || chests.containsKey(Pos.of(neighbour)))) {
                event.setCancelled(true);
                event.getPlayer().sendMessage(SiegeKills.PREFIX
                        + "§cRestock chests cannot be placed next to other chests.");
                return;
            }
        }
        if (kind == null) return;
        if (!event.getPlayer().hasPermission(SiegeKills.ADMIN)) {
            event.setCancelled(true);
            return;
        }
        Pos pos = Pos.of(block);
        chests.put(pos, kind);
        save();
        Bukkit.getScheduler().runTask(plugin, () -> restock(block, kind));
        event.getPlayer().sendMessage(SiegeKills.PREFIX + "§a" + kind.title + " chest (" + slotCount() + " slots) placed.");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Pos pos = Pos.of(event.getBlock());
        if (!chests.containsKey(pos)) return;
        if (!event.getPlayer().hasPermission(SiegeKills.ADMIN)) {
            event.setCancelled(true);
            return;
        }
        if (event.getBlock().getState() instanceof Chest chest) chest.getBlockInventory().clear();
        event.setDropItems(false);
        chests.remove(pos);
        virtualInventories.remove(pos);
        save();
        event.getPlayer().sendMessage(SiegeKills.PREFIX + "Restock chest removed.");
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent event) {
        if (isRestockChest(event.getSource()) || isRestockChest(event.getDestination())) {
            event.setCancelled(true);
        }
    }

    private boolean isRestockChest(Inventory inventory) {
        Location location = inventory.getLocation();
        return location != null && location.getWorld() != null
                && chests.containsKey(Pos.of(location.getBlock()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> chests.containsKey(Pos.of(b)));
    }

    private boolean tooLow(int y) {
        return y <= plugin.getConfig().getInt("tnt-minecart.min-y", 150);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCartPlace(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null) return;
        if (event.getItem() == null || event.getItem().getType() != Material.TNT_MINECART) return;
        if (!Tag.RAILS.isTagged(block.getType()) || !tooLow(block.getY())) return;
        event.setUseItemInHand(Event.Result.DENY);
        event.setCancelled(true);
        event.getPlayer().sendMessage(SiegeKills.PREFIX + "§cTNT minecarts can only be placed above Y "
                + plugin.getConfig().getInt("tnt-minecart.min-y", 150) + ".");
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (event.getItem().getType() == Material.TNT_MINECART && tooLow(event.getBlock().getY())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> chests.containsKey(Pos.of(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onCartDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof ExplosiveMinecart cart) {
            cart.setFuseTicks(Math.max(cart.getFuseTicks(), 80));
        }
    }

    private boolean onlyFromChests() {
        return plugin.getConfig().getBoolean("chests.only-from-chests");
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (onlyFromChests() && result != null && result.getType() == Material.TNT_MINECART) {
            event.getInventory().setResult(null);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        if (onlyFromChests() && event.getResult().getType() == Material.TNT_MINECART) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBrew(BrewEvent event) {
        if (!onlyFromChests()) return;
        for (ItemStack item : event.getResults()) {
            if (item == null || !(item.getItemMeta() instanceof PotionMeta meta)) continue;
            for (Kind kind : Kind.values()) {
                if (kind.potion != null && kind.potion == meta.getBasePotionType()) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        int i = 0;
        for (Map.Entry<Pos, Kind> entry : chests.entrySet()) {
            String path = "chests." + i++ + ".";
            yaml.set(path + "world", entry.getKey().world());
            yaml.set(path + "x", entry.getKey().x());
            yaml.set(path + "y", entry.getKey().y());
            yaml.set(path + "z", entry.getKey().z());
            yaml.set(path + "kind", entry.getValue().name());
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save chests.yml: " + e.getMessage());
        }
    }

    private void load() {
        ConfigurationSection root = YamlConfiguration.loadConfiguration(file)
                .getConfigurationSection("chests");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            Kind kind = Kind.parse(s.getString("kind", ""));
            if (kind == null) continue;
            chests.put(new Pos(s.getString("world"), s.getInt("x"), s.getInt("y"), s.getInt("z")), kind);
        }
    }
}
