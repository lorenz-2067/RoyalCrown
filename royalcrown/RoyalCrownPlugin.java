package com.example.royalcrown;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.*;

public class RoyalCrownPlugin extends JavaPlugin implements Listener {

    private NamespacedKey crownKey;
    private Inventory royalTreasury;
    private File treasuryFile;
    private FileConfiguration treasuryConfig;
    private UUID currentKingUuid;

    private static final String TREASURY_TITLE = "§6§lCassa Reale";
    private static final double BASE_MAX_HEALTH = 20.0;
    private static final double KING_MAX_HEALTH = 40.0; // 20 cuori

    @Override
    public void onEnable() {
        this.crownKey = new NamespacedKey(this, "is_royal_crown");
        this.royalTreasury = Bukkit.createInventory(null, 54, TREASURY_TITLE);

        loadTreasury();
        Bukkit.getPluginManager().registerEvents(this, this);

        // Task ogni secondo (20 tick) per effetti del Re e corona a terra
        Bukkit.getScheduler().runTaskTimer(this, this::tickKingAndWorld, 20L, 20L);
        getLogger().info("RoyalCrown abilitato!");
    }

    @Override
    public void onDisable() {
        saveTreasury();
        for (Player p : Bukkit.getOnlinePlayers()) {
            removeKingVisuals(p);
        }
    }

    public ItemStack createCrownItem() {
        ItemStack crown = new ItemStack(Material.GOLDEN_HELMET);
        ItemMeta meta = crown.getItemMeta();
        if (meta != null) {
            meta.setDisplayName("§6§lCorona Reale");
            meta.setLore(Arrays.asList(
                    "§7Simbolo del potere supremo.",
                    "§e+20 Cuori §7| §bResistenza I",
                    "§cLuminescenza §7| §6Fame più rapida",
                    "§8Non riponibile nei bauli"
            ));
            meta.setUnbreakable(true);
            meta.getPersistentDataContainer().set(crownKey, PersistentDataType.BYTE, (byte) 1);
            crown.setItemMeta(meta);
        }
        return crown;
    }

    public boolean isCrown(ItemStack item) {
        if (item == null || item.getType() != Material.GOLDEN_HELMET) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        return meta.getPersistentDataContainer().has(crownKey, PersistentDataType.BYTE);
    }

    private boolean wearsCrown(Player player) {
        return isCrown(player.getInventory().getHelmet());
    }

    private void tickKingAndWorld() {
        Player foundKing = null;

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (wearsCrown(player)) {
                foundKing = player;
                applyKingEffects(player);
            } else {
                removeKingEffects(player);
            }
        }

        UUID newKingId = (foundKing != null) ? foundKing.getUniqueId() : null;
        if (!Objects.equals(currentKingUuid, newKingId)) {
            if (currentKingUuid != null) {
                Player oldKing = Bukkit.getPlayer(currentKingUuid);
                if (oldKing != null) {
                    removeKingVisuals(oldKing);
                }
            }
            currentKingUuid = newKingId;
            if (foundKing != null) {
                applyKingVisuals(foundKing);
            }
        }

        // Protegge le corone a terra e gestisce eventuale caduta nel Void
        for (World world : Bukkit.getWorlds()) {
            for (Item itemEntity : world.getEntitiesByClass(Item.class)) {
                if (isCrown(itemEntity.getItemStack())) {
                    itemEntity.setInvulnerable(true);
                    itemEntity.setUnlimitedLifetime(true);
                    itemEntity.setGlowing(true);

                    if (itemEntity.getLocation().getY() < world.getMinHeight()) {
                        Location safeLoc = world.getSpawnLocation().clone().add(0, 2, 0);
                        itemEntity.teleport(safeLoc);
                        itemEntity.setVelocity(itemEntity.getVelocity().zero());
                        Bukkit.broadcastMessage("§6§l[CORONA] §eLa Corona è risalita dal Vuoto allo spawn!");
                    }
                }
            }
        }
    }

    private void applyKingEffects(Player player) {
        AttributeInstance maxHealthAttr = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealthAttr != null && maxHealthAttr.getBaseValue() != KING_MAX_HEALTH) {
            maxHealthAttr.setBaseValue(KING_MAX_HEALTH);
        }

        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 60, 0, true, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0, true, false, false));

        // Aumenta leggermente la stanchezza per far calare la fame più rapidamente
        float newExhaustion = Math.min(4.0f, player.getExhaustion() + 0.35f);
        player.setExhaustion(newExhaustion);
    }

    private void removeKingEffects(Player player) {
        AttributeInstance maxHealthAttr = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealthAttr != null && maxHealthAttr.getBaseValue() != BASE_MAX_HEALTH) {
            maxHealthAttr.setBaseValue(BASE_MAX_HEALTH);
            if (player.getHealth() > BASE_MAX_HEALTH) {
                player.setHealth(BASE_MAX_HEALTH);
            }
        }
        player.removePotionEffect(PotionEffectType.RESISTANCE);
        player.removePotionEffect(PotionEffectType.GLOWING);
    }

    private void applyKingVisuals(Player player) {
        String prefixName = "👑 " + player.getName();
        player.setPlayerListName(prefixName);
        player.setDisplayName(prefixName);
    }

    private void removeKingVisuals(Player player) {
        player.setPlayerListName(player.getName());
        player.setDisplayName(player.getName());
    }

    private void removeExistingCrownsEverywhere() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (int i = 0; i < p.getInventory().getSize(); i++) {
                if (isCrown(p.getInventory().getItem(i))) {
                    p.getInventory().setItem(i, null);
                }
            }
            if (isCrown(p.getInventory().getHelmet())) {
                p.getInventory().setHelmet(null);
            }
            for (int i = 0; i < p.getEnderChest().getSize(); i++) {
                if (isCrown(p.getEnderChest().getItem(i))) {
                    p.getEnderChest().setItem(i, null);
                }
            }
        }
        for (World w : Bukkit.getWorlds()) {
            for (Item item : w.getEntitiesByClass(Item.class)) {
                if (isCrown(item.getItemStack())) {
                    item.remove();
                }
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase();

        if (cmd.equals("incorona")) {
            if (!sender.hasPermission("royalcrown.admin")) {
                sender.sendMessage("§cNon hai il permesso per usare questo comando.");
                return true;
            }
            if (args.length < 1) {
                sender.sendMessage("§eUso: /incorona <giocatore>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage("§cGiocatore non trovato o non online.");
                return true;
            }

            removeExistingCrownsEverywhere();
            ItemStack oldHelmet = target.getInventory().getHelmet();
            if (oldHelmet != null && oldHelmet.getType() != Material.AIR) {
                HashMap<Integer, ItemStack> leftover = target.getInventory().addItem(oldHelmet);
                for (ItemStack drop : leftover.values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), drop);
                }
            }

            target.getInventory().setHelmet(createCrownItem());
            currentKingUuid = target.getUniqueId();
            applyKingVisuals(target);
            applyKingEffects(target);
            target.setHealth(KING_MAX_HEALTH);

            for (Player online : Bukkit.getOnlinePlayers()) {
                online.sendTitle("§6§lNUOVO RE!", "§e" + target.getName() + " è stato incoronato!", 10, 70, 20);
                online.playSound(online.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
            }
            Bukkit.broadcastMessage("§6§l[CORONA] §e" + target.getName() + " è ora il Re del server!");
            return true;
        }

        if (cmd.equals("proclama")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Solo un giocatore può usare /proclama.");
                return true;
            }
            if (!wearsCrown(player)) {
                player.sendMessage("§cSolo il Re (chi indossa la corona) può emettere un proclama!");
                return true;
            }
            if (args.length == 0) {
                player.sendMessage("§eUso: /proclama <messaggio>");
                return true;
            }
            String message = String.join(" ", args);
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.sendTitle("§6§lPROCLAMA REALE", "§f" + message, 10, 80, 20);
                online.playSound(online.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 1.0f, 1.0f);
                online.sendMessage("§6§m----------------------------------------");
                online.sendMessage("§6§lPROCLAMA DEL RE §e" + player.getName() + "§6: §f" + message);
                online.sendMessage("§6§m----------------------------------------");
            }
            return true;
        }

        if (cmd.equals("tributo")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Solo un giocatore può usare /tributo.");
                return true;
            }
            ItemStack inHand = player.getInventory().getItemInMainHand();
            if (inHand.getType() == Material.AIR || inHand.getAmount() <= 0) {
                player.sendMessage("§cTieni in mano l'oggetto che vuoi offrire come tributo!");
                return true;
            }
            if (isCrown(inHand)) {
                player.sendMessage("§cLa Corona non può essere offerta come tributo!");
                return true;
            }

            ItemStack offering = inHand.clone();
            HashMap<Integer, ItemStack> overflow = royalTreasury.addItem(offering);

            if (!overflow.isEmpty()) {
                // Ripristina eventuali oggetti non entrati
                int offeredAmount = offering.getAmount();
                int notAddedAmount = 0;
                for (ItemStack rem : overflow.values()) {
                    notAddedAmount += rem.getAmount();
                }
                int actuallyAdded = offeredAmount - notAddedAmount;

                if (actuallyAdded <= 0) {
                    player.sendMessage("§cLa Cassa Reale è piena! Impossibile depositare il tributo.");
                    return true;
                }

                // Rimuove solo la parte effettivamente aggiunta e rimette l'eccesso nella cassa
                royalTreasury.removeItem(offering);
                ItemStack partial = offering.clone();
                partial.setAmount(actuallyAdded);
                royalTreasury.addItem(partial);

                inHand.setAmount(inHand.getAmount() - actuallyAdded);
                saveTreasury();
                player.sendMessage("§eHai versato §6" + actuallyAdded + "x " + formatItemName(offering)
                        + " §ena Cassa Reale (la cassa è ora piena per il resto).");
            } else {
                player.getInventory().setItemInMainHand(null);
                saveTreasury();
                player.sendMessage("§aHai versato §6" + offering.getAmount() + "x " + formatItemName(offering)
                        + " §ana Cassa Reale!");
            }

            if (currentKingUuid != null) {
                Player king = Bukkit.getPlayer(currentKingUuid);
                if (king != null) {
                    king.sendMessage("§6§l[TRIBUTO] §e" + player.getName() + " §fha versato §6"
                            + offering.getAmount() + "x " + formatItemName(offering) + " §fnella Cassa Reale.");
                }
            }
            return true;
        }

        if (cmd.equals("tesoro")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Solo un giocatore può usare /tesoro.");
                return true;
            }
            if (!wearsCrown(player)) {
                player.sendMessage("§cSolo il Re può aprire la Cassa Reale!");
                return true;
            }
            player.openInventory(royalTreasury);
            player.playSound(player.getLocation(), Sound.BLOCK_CHEST_OPEN, 0.8f, 1.0f);
            return true;
        }

        return false;
    }

    private String formatItemName(ItemStack item) {
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return item.getItemMeta().getDisplayName();
        }
        String raw = item.getType().name().toLowerCase().replace('_', ' ');
        return Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (TREASURY_TITLE.equals(event.getView().getTitle())) {
            saveTreasury();
        }
    }

    // Impedisce di mettere la corona in bauli, ender chest, shulker, ecc.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();

        if (!isCrown(current) && !isCrown(cursor)) return;

        Inventory top = event.getView().getTopInventory();
        Inventory clicked = event.getClickedInventory();

        // Blocca spostamento verso inventari esterni (chest, enderchest, shulker, ecc.)
        if (top.getType() != InventoryType.CRAFTING && top.getType() != InventoryType.PLAYER) {
            if (clicked == top || event.isShiftClick() || event.getClick() == ClickType.NUMBER_KEY) {
                event.setCancelled(true);
                return;
            }
        }

        // Se il giocatore toglie la corona dallo slot elmo (slot 39 nell'inventario giocatore)
        if (clicked != null && clicked.getType() == InventoryType.PLAYER && event.getSlot() == 39 && isCrown(current)) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player) {
                player.getInventory().setHelmet(null);
                dropIndestructibleCrown(player.getLocation());
                removeKingEffects(player);
                removeKingVisuals(player);
                currentKingUuid = null;
                Bukkit.broadcastMessage("§6§l[CORONA] §e" + player.getName()
                        + " §fha rimosso la Corona! È caduta a terra!");
            }
        }
    }

    @EventHandler
    public void onInventoryMoveItem(InventoryMoveItemEvent event) {
        if (isCrown(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        Item itemEntity = event.getItemDrop();
        if (isCrown(itemEntity.getItemStack())) {
            itemEntity.setInvulnerable(true);
            itemEntity.setUnlimitedLifetime(true);
            itemEntity.setGlowing(true);
        }
    }

    @EventHandler
    public void onItemDespawn(ItemDespawnEvent event) {
        if (isCrown(event.getEntity().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Item itemEntity && isCrown(itemEntity.getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player dead = event.getEntity();
        ItemStack helmet = dead.getInventory().getHelmet();

        boolean hadCrownInDrops = event.getDrops().removeIf(this::isCrown);
        boolean hadCrownEquipped = isCrown(helmet);

        if (hadCrownInDrops || hadCrownEquipped) {
            dead.getInventory().setHelmet(null);
            removeKingEffects(dead);
            removeKingVisuals(dead);
            currentKingUuid = null;

            Location loc = dead.getLocation();
            dropIndestructibleCrown(loc);

            String worldName = switch (loc.getWorld().getEnvironment()) {
                case NETHER -> "Nether";
                case THE_END -> "End";
                default -> "Overworld";
            };

            Bukkit.broadcastMessage("§c§l========================================");
            Bukkit.broadcastMessage("§c§lIL RE È CADUTO! §6La Corona è a terra!");
            Bukkit.broadcastMessage("§eCoordinate: §fX: " + loc.getBlockX()
                    + " §7| §fY: " + loc.getBlockY()
                    + " §7| §fZ: " + loc.getBlockZ()
                    + " §7(" + worldName + ")");
            Bukkit.broadcastMessage("§c§l========================================");
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        removeKingEffects(player);
        removeKingVisuals(player);
    }

    private void dropIndestructibleCrown(Location loc) {
        if (loc.getWorld() == null) return;
        Item dropped = loc.getWorld().dropItemNaturally(loc, createCrownItem());
        dropped.setInvulnerable(true);
        dropped.setUnlimitedLifetime(true);
        dropped.setGlowing(true);
    }

    private void loadTreasury() {
        treasuryFile = new File(getDataFolder(), "treasury.yml");
        if (!treasuryFile.exists()) {
            getDataFolder().mkdirs();
            try {
                treasuryFile.createNewFile();
            } catch (IOException e) {
                getLogger().severe("Impossibile creare treasury.yml: " + e.getMessage());
            }
        }
        treasuryConfig = YamlConfiguration.loadConfiguration(treasuryFile);
        String encoded = treasuryConfig.getString("items", "");
        if (!encoded.isEmpty()) {
            try {
                ItemStack[] items = itemStackArrayFromBase64(encoded);
                for (int i = 0; i < Math.min(items.length, royalTreasury.getSize()); i++) {
                    royalTreasury.setItem(i, items[i]);
                }
            } catch (IOException | ClassNotFoundException e) {
                getLogger().warning("Errore nel caricamento della Cassa Reale: " + e.getMessage());
            }
        }
    }

    private void saveTreasury() {
        if (treasuryConfig == null || treasuryFile == null) return;
        try {
            treasuryConfig.set("items", itemStackArrayToBase64(royalTreasury.getContents()));
            treasuryConfig.save(treasuryFile);
        } catch (IOException e) {
            getLogger().severe("Errore nel salvataggio della Cassa Reale: " + e.getMessage());
        }
    }

    private String itemStackArrayToBase64(ItemStack[] items) throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        BukkitObjectOutputStream dataOutput = new BukkitObjectOutputStream(outputStream);
        dataOutput.writeInt(items.length);
        for (ItemStack item : items) {
            dataOutput.writeObject(item);
        }
        dataOutput.close();
        return Base64Coder.encodeLines(outputStream.toByteArray());
    }

    private ItemStack[] itemStackArrayFromBase64(String data) throws IOException, ClassNotFoundException {
        ByteArrayInputStream inputStream = new ByteArrayInputStream(Base64Coder.decodeLines(data));
        BukkitObjectInputStream dataInput = new BukkitObjectInputStream(inputStream);
        ItemStack[] items = new ItemStack[dataInput.readInt()];
        for (int i = 0; i < items.length; i++) {
            items[i] = (ItemStack) dataInput.readObject();
        }
        dataInput.close();
        return items;
    }
}