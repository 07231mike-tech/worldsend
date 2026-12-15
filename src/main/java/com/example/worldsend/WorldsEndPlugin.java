package com.example.worldsend;

import com.sun.net.httpserver.HttpServer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.resource.*;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;

public class WorldsEndPlugin extends JavaPlugin implements Listener {
    private NamespacedKey swordKey;
    private final Map<UUID, UUID> lastTarget = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, String> loginHost = new HashMap<>();
    private HttpServer httpServer;
    private byte[] packBytes;
    private String packHash;
    private static final int PACK_PORT = 8123;
    private static final UUID PACK_UUID = UUID.nameUUIDFromBytes("WorldsEndBundledPack".getBytes());

    @Override
    public void onEnable() {
        this.swordKey = new NamespacedKey(this, "worlds_end");
        Bukkit.getPluginManager().registerEvents(this, this);
        try (InputStream in = getResource("WorldsEndPack.zip")) {
            if (in == null) {
                getLogger().severe("【嚴重錯誤】.jar 裡面找不到 WorldsEndPack.zip！請檢查 build.yml 是否有成功壓縮 resourcepack！");
                return;
            }
            this.packBytes = in.readAllBytes();
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(packBytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            this.packHash = sb.toString();
            this.httpServer = HttpServer.create(new InetSocketAddress("0.0.0.0", PACK_PORT), 0);
            this.httpServer.createContext("/WorldsEndPack.zip", ex -> {
                ex.getResponseHeaders().add("Content-Type", "application/zip");
                ex.sendResponseHeaders(200, packBytes.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(packBytes); }
            });
            this.httpServer.start();
            getLogger().info("【成功】內建材質包伺服器已啟動！Port: " + PACK_PORT + "，大小: " + packBytes.length + " bytes");
        } catch (Exception e) { getLogger().severe("【嚴重錯誤】材質伺服器啟動失敗: " + e.getMessage()); }
    }

    @Override
    public void onDisable() { if (httpServer != null) httpServer.stop(0); }

    @EventHandler
    public void onLogin(PlayerLoginEvent e) {
        String host = e.getHostname().split(":")[0];
        loginHost.put(e.getPlayer().getUniqueId(), host.isEmpty() ? "127.0.0.1" : host);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        // 延遲 10 ticks (0.5秒) 發送，避免進服畫面還在載入時被客戶端忽略
        Bukkit.getScheduler().runTaskLater(this, () -> sendPackToPlayer(e.getPlayer()), 10L);
    }

    private void sendPackToPlayer(Player p) {
        if (!p.isOnline()) return;
        if (packBytes == null) {
            p.sendMessage(Component.text("【警告】插件內部缺少 WorldsEndPack.zip 材質包檔案！", NamedTextColor.RED));
            return;
        }
        String url = "http://" + loginHost.getOrDefault(p.getUniqueId(), "127.0.0.1") + ":" + PACK_PORT + "/WorldsEndPack.zip";
        ResourcePackInfo info = ResourcePackInfo.resourcePackInfo().id(PACK_UUID).uri(URI.create(url)).hash(packHash).build();
        p.sendResourcePacks(ResourcePackRequest.resourcePackRequest().packs(info)
                .prompt(Component.text("本伺服器需要安裝【世界之終】材質包！拒絕將會被踢出。", NamedTextColor.LIGHT_PURPLE)).required(true).build());
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent e) {
        if (!e.getID().equals(PACK_UUID)) return;
        if (e.getStatus() == PlayerResourcePackStatusEvent.Status.DECLINED) e.getPlayer().kick(Component.text("必須安裝材質包才能進入伺服器！", NamedTextColor.RED));
        else if (e.getStatus().name().startsWith("FAILED") || e.getStatus() == PlayerResourcePackStatusEvent.Status.INVALID_URL)
            e.getPlayer().kick(Component.text("材質包下載失敗！請確認伺服器埠口 " + PACK_PORT + " 已開啟或檢查網址連線。", NamedTextColor.RED));
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) return true;
        if (a.length > 0 && a[0].equalsIgnoreCase("pack")) {
            sendPackToPlayer(p);
            return true;
        }
        ItemStack sword = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = sword.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("世界之終", NamedTextColor.DARK_PURPLE).decoration(TextDecoration.ITALIC, false).decorate(TextDecoration.BOLD));
            meta.lore(List.of(Component.text("▶ 右鍵：瞬移至 50 格內目標背後並造成 24 點傷害（冷卻 1 秒）", NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.ITALIC, false)));
            meta.setUnbreakable(true);
            meta.setItemModel(new NamespacedKey("worldsend", "worlds_end"));
            meta.getPersistentDataContainer().set(swordKey, PersistentDataType.BYTE, (byte) 1);
            sword.setItemMeta(meta);
        }
        p.getInventory().addItem(sword);
        p.sendMessage(Component.text("你獲得了【世界之終】", NamedTextColor.GREEN));
        return true;
    }

    private boolean isSword(ItemStack i) {
        return i != null && i.getType() == Material.NETHERITE_SWORD && i.hasItemMeta() && i.getItemMeta().getPersistentDataContainer().has(swordKey, PersistentDataType.BYTE);
    }

    @EventHandler
    public void onCombat(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player a && e.getEntity() instanceof LivingEntity v) lastTarget.put(a.getUniqueId(), v.getUniqueId());
        if (e.getEntity() instanceof Player d && e.getDamager() instanceof LivingEntity m) lastTarget.put(d.getUniqueId(), m.getUniqueId());
    }

    @EventHandler
    public void onClick(PlayerInteractEvent e) {
        if (e.getHand() == EquipmentSlot.HAND && (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) && isSword(e.getPlayer().getInventory().getItemInMainHand())) {
            e.setCancelled(true); triggerSkill(e.getPlayer(), null);
        }
    }

    @EventHandler
    public void onClickEntity(PlayerInteractEntityEvent e) {
        if (e.getHand() == EquipmentSlot.HAND && isSword(e.getPlayer().getInventory().getItemInMainHand())) {
            e.setCancelled(true); triggerSkill(e.getPlayer(), e.getRightClicked() instanceof LivingEntity l && !l.isDead() ? l : null);
        }
    }

    private void triggerSkill(Player p, LivingEntity direct) {
        long now = System.currentTimeMillis(), last = cooldowns.getOrDefault(p.getUniqueId(), 0L);
        if (now - last < 1000L) { p.sendActionBar(Component.text(String.format("冷卻中：%.1f 秒", (1000L - (now - last)) / 1000.0), NamedTextColor.RED)); return; }
        RayTraceResult res = p.getWorld().rayTrace(p.getEyeLocation(), p.getEyeLocation().getDirection(), 50.0, FluidCollisionMode.NEVER, true, 1.0, en -> en instanceof LivingEntity && !en.equals(p) && !en.isDead());
        LivingEntity target = direct != null ? direct : (res != null && res.getHitEntity() instanceof LivingEntity t ? t : null);
        if (target != null) lastTarget.put(p.getUniqueId(), target.getUniqueId());
        else if (lastTarget.get(p.getUniqueId()) != null && Bukkit.getEntity(lastTarget.get(p.getUniqueId())) instanceof LivingEntity lt && !lt.isDead() && lt.getWorld().equals(p.getWorld())) target = lt;
        else { p.sendActionBar(Component.text("無可鎖定目標！", NamedTextColor.GRAY)); return; }

        float pitch = p.getLocation().getPitch();
        Location start = p.getLocation().add(0, 1, 0), tLoc = target.getLocation();
        Vector back = tLoc.getDirection().setY(0);
        back = back.lengthSquared() < 0.001 ? new Vector(0, 0, -1) : back.normalize().multiply(-1.5);
        Location tp = tLoc.clone().add(back);
        if (tp.getBlock().getType().isSolid() || tp.clone().add(0, 1, 0).getBlock().getType().isSolid()) tp = tLoc.clone();
        Vector toTarget = tLoc.toVector().subtract(tp.toVector()).setY(0);
        if (toTarget.lengthSquared() > 0.001) tp.setDirection(toTarget);
        tp.setPitch(pitch);

        p.teleport(tp);
        target.setNoDamageTicks(0);
        target.damage(24.0, p);
        p.swingMainHand();
        p.getWorld().playSound(Sound.sound(Key.key("minecraft", "item.spear.lunge"), Sound.Source.PLAYER, 1.0f, 1.0f), tp.getX(), tp.getY(), tp.getZ());
        cooldowns.put(p.getUniqueId(), now);
        p.setCooldown(Material.NETHERITE_SWORD, 20);
        try {
            Location end = tp.clone().add(0, 1, 0);
            p.getWorld().spawnParticle(Particle.PORTAL, start, 40, 0.4, 0.6, 0.4, 0.15);
            p.getWorld().spawnParticle(Particle.DRAGON_BREATH, start, 20, 0.3, 0.5, 0.3, 0.05, 1.0f);
            p.getWorld().spawnParticle(Particle.PORTAL, end, 50, 0.5, 0.7, 0.5, 0.2);
            p.getWorld().spawnParticle(Particle.DRAGON_BREATH, end, 30, 0.4, 0.5, 0.4, 0.08, 1.0f);
            p.getWorld().spawnParticle(Particle.WITCH, end, 25, 0.4, 0.6, 0.4, 0.1);
            p.getWorld().spawnParticle(Particle.CRIT, target.getLocation().add(0, 1, 0), 20, 0.3, 0.4, 0.3, 0.2);
        } catch (Exception ignored) {}
    }
}
