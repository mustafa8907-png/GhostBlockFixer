package com.ghostfixer;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.wrappers.EnumWrappers;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class GhostBlockFixer extends JavaPlugin implements Listener {

    // --- ANSI RENK KODLARI VE SEMBOLLER (Konsol İçin) ---
    private static final String ANSI_CYAN = "\u001B[36m";
    private static final String ANSI_GREEN = "\u001B[32m";
    private static final String ANSI_YELLOW = "\u001B[33m";
    private static final String ANSI_PURPLE = "\u001B[35m";
    private static final String ANSI_RED = "\u001B[31m";
    private static final String ANSI_RESET = "\u001B[0m";
    private static final String CHECK = "\u2713"; 
    private static final String CROSS = "\u274C"; 

    private long delayTicks;
    private long cooldownMs;
    private boolean anchorFixEnabled;
    private boolean debug;
    private boolean chunkFixEnabled;
    private int chunkFixRadius;
    private long chunkFixIntervalMs;
    private boolean explosionFixEnabled;
    private boolean pistonFixEnabled;
    // "uuid:x:y:z" -> son senkron zamanı (paket içindeki blok pozisyonuna göre)
    private final Map<String, Long> cooldowns = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        // --- N-E-X-U-S BAŞLANGIÇ LOGU ---
        Bukkit.getConsoleSender().sendMessage(ANSI_CYAN + "------------N-E-X-U-S-------------" + ANSI_RESET);
        Bukkit.getConsoleSender().sendMessage(ANSI_GREEN + "Plugin created by mustafa8907" + ANSI_RESET);
        Bukkit.getConsoleSender().sendMessage(ANSI_YELLOW + "Website: mustafa8907.com.tr" + ANSI_RESET);
        Bukkit.getConsoleSender().sendMessage(ANSI_PURPLE + "Discord: discord.gg/mustafa8907" + ANSI_RESET);
        Bukkit.getConsoleSender().sendMessage(ANSI_CYAN + "-----------S-E-T-UP-S---------------" + ANSI_RESET);

        // --- PROTOCOLLIB KONTROLÜ ---
        if (getServer().getPluginManager().getPlugin("ProtocolLib") == null) {
            Bukkit.getConsoleSender().sendMessage(ANSI_RED + "ProtocolLib Undetected " + CROSS + ANSI_RESET);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Bukkit.getConsoleSender().sendMessage(ANSI_GREEN + "ProtocolLib Detected " + CHECK + ANSI_RESET);

        // --- VERSİYON KONTROLÜ VE BAŞLATMA MESAJLARI ---
        String serverVersion = Bukkit.getServer().getBukkitVersion().split("-")[0];
        
        Bukkit.getConsoleSender().sendMessage(ANSI_YELLOW + serverVersion + " detected" + ANSI_RESET);
        Bukkit.getConsoleSender().sendMessage(ANSI_CYAN + "GhostBlocks Fixing..." + ANSI_RESET);
        
        // Config Ayarları
        getConfig().options().copyDefaults(true);
        saveDefaultConfig();
        loadConfigValues();

        // Event Kayıtları
        getServer().getPluginManager().registerEvents(this, this);
        registerPacketListeners();

        Bukkit.getConsoleSender().sendMessage(ANSI_GREEN + "GhostBlockFixer is Working" + ANSI_RESET);
    }

    private void loadConfigValues() {
        reloadConfig();
        this.delayTicks = getConfig().getLong("sync-delay-ticks", 1L);
        this.cooldownMs = getConfig().getLong("cooldown-ms", 50L);
        this.anchorFixEnabled = getConfig().getBoolean("enable-ghost-anchor-fix", true);
        this.debug = getConfig().getBoolean("debug-messages", false);
        this.chunkFixEnabled = getConfig().getBoolean("chunk-enter-fix", true);
        this.chunkFixRadius = Math.max(1, Math.min(8, getConfig().getInt("chunk-fix-radius", 4)));
        this.chunkFixIntervalMs = getConfig().getLong("chunk-fix-interval-ms", 1000L);
        this.explosionFixEnabled = getConfig().getBoolean("explosion-fix", true);
        this.pistonFixEnabled = getConfig().getBoolean("piston-fix", true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("ghostfixer")) {
            if (!sender.hasPermission("ghostfixer.admin")) {
                sender.sendMessage(ChatColor.RED + "No permission.");
                return true;
            }
            if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                loadConfigValues();
                sender.sendMessage(ChatColor.GREEN + "[GhostBlockFixer] Reloaded!");
                return true;
            }
        }
        return false;
    }

    private void registerPacketListeners() {
        // 1.17+ üzerinde BLOCK_PLACE paketi kaldırıldı; yerleştirme artık
        // USE_ITEM paketiyle geliyor. Sadece sunucu sürümünün desteklediği
        // paketleri kaydediyoruz ki modern sürümlerde kayıt hatası olmasın.
        List<PacketType> types = new ArrayList<>();
        for (PacketType type : new PacketType[]{
                PacketType.Play.Client.BLOCK_DIG,
                PacketType.Play.Client.BLOCK_PLACE,
                PacketType.Play.Client.USE_ITEM}) {
            if (type.isSupported()) {
                types.add(type);
            }
        }

        if (types.isEmpty()) {
            getLogger().warning("No supported block interaction packets found; packet listener disabled.");
            return;
        }

        ProtocolLibrary.getProtocolManager().addPacketListener(new PacketAdapter(this,
                ListenerPriority.HIGHEST,
                types.toArray(new PacketType[0])) {
            @Override
            public void onPacketReceiving(PacketEvent event) {
                final Player player = event.getPlayer();
                if (player == null) return;

                // Kazma paketlerinde sadece gerçek kırma aşamalarını senkronla;
                // DROP_ITEM, RELEASE_USE_ITEM vb. paketlerde gereksiz iş yapma.
                if (event.getPacketType() == PacketType.Play.Client.BLOCK_DIG
                        && !isRelevantDigStatus(event.getPacket())) return;

                // Paketin hedef blok pozisyonunu oku; pozisyona göre cooldown tutuyoruz.
                // Eski global cooldown, hızlı kazarken (ghost block'ların en sık
                // oluştuğu an) sync'i atlıyordu ve fix'i fiilen etkisiz kılıyordu.
                String posKey;
                try {
                    posKey = event.getPacket().getBlockPositionModifier().read(0).toString();
                } catch (Exception ex) {
                    posKey = "any"; // Pozisyon okunamadıysa oyuncu bazlı düş
                }

                if (isOnCooldown(player, posKey)) return;
                setCooldown(player, posKey);

                Bukkit.getScheduler().runTaskLater(GhostBlockFixer.this, () -> {
                    if (player.isOnline()) {
                        syncTargetBlock(player);
                    }
                }, delayTicks);
            }
        });
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        Player player = event.getPlayer();
        Location from = event.getFrom();
        Location to = event.getTo();

        boolean sameBlock = from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ();

        // --- Ghost Anchor Fix (havada takılma) ---
        if (!sameBlock && anchorFixEnabled) {
            Block blockUnder = player.getLocation().clone().subtract(0, 1, 0).getBlock();
            if (blockUnder.getType() == Material.AIR && player.isOnGround()) {
                updateBlock(player, blockUnder);
            }
        }

        // --- Chunk Giriş Fix (chunk yüklenirken oluşan ghost block'lar) ---
        if (chunkFixEnabled && !sameBlock
                && (from.getBlockX() >> 4 != to.getBlockX() >> 4
                    || from.getBlockZ() >> 4 != to.getBlockZ() >> 4)) {
            if (isOnCooldownFor(player, "chunk", chunkFixIntervalMs)) return;
            setCooldown(player, "chunk");
            final Location target = to.clone();
            // Move event içinden ağır işi yapmayalım; bir sonraki tick'e at
            Bukkit.getScheduler().runTask(this, () -> {
                if (player.isOnline() && player.getWorld().equals(target.getWorld())) {
                    resyncAround(player, target);
                }
            });
        }
    }

    // --- Patlama Fix'i: TNT/Creeper sonrası havada kalan bloklar ---
    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        if (!explosionFixEnabled) return;
        scheduleExplosionResync(event.getLocation(), new ArrayList<>(event.blockList()));
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent event) {
        if (!explosionFixEnabled) return;
        scheduleExplosionResync(event.getBlock().getLocation(), new ArrayList<>(event.blockList()));
    }

    // --- Piston Fix'i: itme/çekme sırasında oluşan ghost block'lar ---
    @EventHandler
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (!pistonFixEnabled) return;
        List<Block> affected = new ArrayList<>(event.getBlocks());
        for (Block b : event.getBlocks()) {
            affected.add(b.getRelative(event.getDirection())); // itilen blokların yeni konumları
        }
        affected.add(event.getBlock());
        scheduleResync(event.getBlock().getLocation(), affected);
    }

    @EventHandler
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (!pistonFixEnabled) return;
        List<Block> affected = new ArrayList<>(event.getBlocks());
        for (Block b : event.getBlocks()) {
            affected.add(b.getRelative(event.getDirection())); // çekilen blokların yeni konumları
        }
        affected.add(event.getBlock());
        scheduleResync(event.getBlock().getLocation(), affected);
    }

    private void scheduleExplosionResync(Location origin, List<Block> blocks) {
        if (blocks.isEmpty()) return;
        // Event anında bloklar henüz kaldırılmamış olabilir; 2 tick sonra gönder
        scheduleResync(origin, blocks, 2L);
    }

    private void scheduleResync(Location origin, List<Block> blocks) {
        scheduleResync(origin, blocks, 2L);
    }

    private void scheduleResync(Location origin, List<Block> blocks, long delayTicks) {
        final List<Block> snapshot = new ArrayList<>(blocks);
        final Location center = origin.clone();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            // Patlama/piston civarındaki oyunculara (64 blok içinde) sunucu durumunu gönder
            for (Player p : center.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(center) > 64 * 64) continue;
                for (Block b : snapshot) {
                    updateBlock(p, b);
                }
            }
        }, delayTicks);
    }

    // Oyuncunun etrafındaki (chunkFixRadius küpündeki) tüm blokları sunucu
    // durumuna göre yeniden gönderir; AIR bloklar atlanır.
    private void resyncAround(Player player, Location center) {
        int r = chunkFixRadius;
        int baseX = center.getBlockX();
        int baseY = center.getBlockY();
        int baseZ = center.getBlockZ();
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    Block block = center.getWorld().getBlockAt(baseX + x, baseY + y, baseZ + z);
                    if (block.getType() == Material.AIR) continue;
                    updateBlock(player, block);
                }
            }
        }
        if (debug) getLogger().info("Chunk-enter resync done for " + player.getName());
    }

    // BLOCK_DIG paketinde kırma aşamasını okur: sadece START ve STOP anlamlıdır
    private boolean isRelevantDigStatus(com.comphenix.protocol.events.PacketContainer packet) {
        try {
            EnumWrappers.PlayerDigType type =
                    packet.getEnumModifier(EnumWrappers.PlayerDigType.class, 0).read(0);
            return type == EnumWrappers.PlayerDigType.START_DESTROY_BLOCK
                    || type == EnumWrappers.PlayerDigType.STOP_DESTROY_BLOCK;
        } catch (Exception ignored) {
        }
        try {
            int status = packet.getIntegers().read(0);
            return status == 0 || status == 2; // 0=START, 2=STOP (legacy int status)
        } catch (Exception ignored) {
        }
        return true; // Okunamadıysa eski davranış: her pakette sync dene
    }

    private void syncTargetBlock(Player player) {
        // Set<Material> null castine artık gerek yok, modern sürümde çalışıyoruz
        Block targetBlock = player.getTargetBlock(null, 6);
        if (targetBlock != null) {
            updateBlock(player, targetBlock);
            updateBlock(player, targetBlock.getRelative(1, 0, 0));
            updateBlock(player, targetBlock.getRelative(-1, 0, 0));
            updateBlock(player, targetBlock.getRelative(0, 1, 0));
            updateBlock(player, targetBlock.getRelative(0, -1, 0));
            updateBlock(player, targetBlock.getRelative(0, 0, 1));
            updateBlock(player, targetBlock.getRelative(0, 0, -1));
        }
    }

    private void updateBlock(Player player, Block block) {
        try {
            // Modern API: Direkt getBlockData() kullanımı
            player.sendBlockChange(block.getLocation(), block.getBlockData());
        } catch (Exception e) {
            if (debug) getLogger().warning("Failed to sync block at: " + block.getLocation());
        }
    }

    private boolean isOnCooldown(Player player, String posKey) {
        return isOnCooldownFor(player, posKey, cooldownMs);
    }

    private boolean isOnCooldownFor(Player player, String posKey, long intervalMs) {
        Long last = cooldowns.get(keyOf(player, posKey));
        return last != null && (System.currentTimeMillis() - last < intervalMs);
    }

    private void setCooldown(Player player, String posKey) {
        // Haritanın sınırsız büyümesini engellemek için basit üst limit
        if (cooldowns.size() > 4096) {
            cooldowns.clear();
        }
        cooldowns.put(keyOf(player, posKey), System.currentTimeMillis());
    }

    private String keyOf(Player player, String posKey) {
        return player.getUniqueId() + ":" + posKey;
    }
}
