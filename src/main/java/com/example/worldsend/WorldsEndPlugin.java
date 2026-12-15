package com.example.worldsend;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class WorldsEndPlugin extends JavaPlugin implements Listener {

    private NamespacedKey swordKey;
    // 記錄玩家最後戰鬥互動的目標（攻擊者或被攻擊者）
    private final Map<UUID, UUID> lastCombatTarget = new HashMap<>();
    // 記錄技能冷卻時間 (毫秒)
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private static final long COOLDOWN_MS = 2000L; // 2秒冷卻

    @Override
    public void onEnable() {
        this.swordKey = new NamespacedKey(this, "worlds_end");
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    // 指令：/worldsend 取得武器
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("只有玩家可以執行此指令！", NamedTextColor.RED));
            return true;
        }
        player.getInventory().addItem(createWorldsEnd());
        player.sendMessage(Component.text("你獲得了 ", NamedTextColor.GREEN)
                .append(Component.text("【世界之終】", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD)));
        return true;
    }

    // 建立帶有特殊 PDC 標籤的終界主題劍
    private ItemStack createWorldsEnd() {
        ItemStack sword = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = sword.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("世界之終", NamedTextColor.DARK_PURPLE)
                    .decoration(TextDecoration.ITALIC, false)
                    .decorate(TextDecoration.BOLD));
            meta.lore(List.of(
                    Component.text("蘊含終界虛空之力的神兵", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.empty(),
                    Component.text("▶ 右鍵技能：虛空背刺", NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.ITALIC, false),
                    Component.text("  瞬移至最後交戰目標的背後", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("  並施加 立即傷害 II 效果", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("  冷卻時間：2 秒", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false)
            ));
            // 寫入專屬特殊標籤
            meta.getPersistentDataContainer().set(swordKey, PersistentDataType.BYTE, (byte) 1);
            sword.setItemMeta(meta);
        }
        return sword;
    }

    private boolean isWorldsEnd(ItemStack item) {
        if (item == null || item.getType() != Material.NETHERITE_SWORD || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(swordKey, PersistentDataType.BYTE);
    }

    // 追蹤「最後攻擊你的人」與「你最後攻擊的人」
    @EventHandler
    public void onCombat(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        Entity victim = event.getEntity();

        // 情況 1：玩家攻擊某個生物/玩家
        if (damager instanceof Player attacker && victim instanceof LivingEntity) {
            lastCombatTarget.put(attacker.getUniqueId(), victim.getUniqueId());
        }

        // 情況 2：某個生物/玩家攻擊了玩家
        if (victim instanceof Player defender && damager instanceof LivingEntity) {
            lastCombatTarget.put(defender.getUniqueId(), damager.getUniqueId());
        }
    }

    // 右鍵觸發技能
    @EventHandler
    public void onRightClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItemInMainHand();
        if (!isWorldsEnd(item)) return;

        // 檢查 2 秒冷卻
        long now = System.currentTimeMillis();
        long lastUsed = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - lastUsed < COOLDOWN_MS) {
            double remaining = (COOLDOWN_MS - (now - lastUsed)) / 1000.0;
            player.sendActionBar(Component.text(String.format("技能冷卻中：%.1f 秒", remaining), NamedTextColor.RED));
            return;
        }

        // 檢查是否有最後交戰目標
        UUID targetId = lastCombatTarget.get(player.getUniqueId());
        if (targetId == null) {
            player.sendActionBar(Component.text("沒有可鎖定的交戰目標！", NamedTextColor.GRAY));
            return;
        }

        Entity targetEntity = Bukkit.getEntity(targetId);
        if (!(targetEntity instanceof LivingEntity target) || target.isDead() || !target.getWorld().equals(player.getWorld())) {
            player.sendActionBar(Component.text("目標已死亡或不在同一個世界！", NamedTextColor.GRAY));
            return;
        }

        // 計算目標背後 1.5 格的位置，並面向目標
        Location targetLoc = target.getLocation();
        Vector backDir = targetLoc.getDirection().setY(0).normalize().multiply(-1.5);
        Location teleportLoc = targetLoc.clone().add(backDir);
        teleportLoc.setDirection(targetLoc.toVector().subtract(teleportLoc.toVector()));

        // 若背後有方塊阻擋，改為直接傳送到目標腳下避免卡牆窒息
        if (teleportLoc.getBlock().getType().isSolid() || teleportLoc.clone().add(0, 1, 0).getBlock().getType().isSolid()) {
            teleportLoc = targetLoc.clone();
        }

        // 執行傳送與終界粒子特效
        player.getWorld().spawnParticle(Particle.PORTAL, player.getLocation().add(0, 1, 0), 30, 0.5, 0.5, 0.5, 0.1);
        player.teleport(teleportLoc);
        player.getWorld().spawnParticle(Particle.PORTAL, teleportLoc.clone().add(0, 1, 0), 30, 0.5, 0.5, 0.5, 0.1);

        // 施加藥水效果：立即傷害 II (amplifier = 1 代表等級 II)
        target.addPotionEffect(new PotionEffect(PotionEffectType.INSTANT_DAMAGE, 1, 1));

        // 播放長矛突刺音效 (item.spear.lunge)
        Sound lungeSound = Sound.sound(Key.key("minecraft", "item.spear.lunge"), Sound.Source.PLAYER, 1.0f, 1.0f);
        player.getWorld().playSound(lungeSound, teleportLoc.getX(), teleportLoc.getY(), teleportLoc.getZ());

        // 更新冷卻並顯示原版物品冷卻動畫
        cooldowns.put(player.getUniqueId(), now);
        player.setCooldown(Material.NETHERITE_SWORD, 40); // 40 ticks = 2秒
    }
}
