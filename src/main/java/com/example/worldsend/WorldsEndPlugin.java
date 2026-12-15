package com.example.worldsend;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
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
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class WorldsEndPlugin extends JavaPlugin implements Listener {

    private NamespacedKey swordKey;
    private final Map<UUID, UUID> lastCombatTarget = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private static final long COOLDOWN_MS = 1000L;
    private static final double LOOK_LOCK_RANGE = 50.0;
    private static final double SKILL_DAMAGE = 24.0;

    @Override
    public void onEnable() {
        this.swordKey = new NamespacedKey(this, "worlds_end");
        Bukkit.getPluginManager().registerEvents(this, this);
    }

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
                    Component.text("  鎖定 50 格內視線目標或最後交戰者並瞬移至其背後", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("  對目標發動虛空斬擊，造成 24 點雙倍傷害", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("  冷卻時間：1 秒", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false)
            ));
            meta.setUnbreakable(true);
            meta.getPersistentDataContainer().set(swordKey, PersistentDataType.BYTE, (byte) 1);
            sword.setItemMeta(meta);
        }
        return sword;
    }

    private boolean isWorldsEnd(ItemStack item) {
        if (item == null || item.getType() != Material.NETHERITE_SWORD || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(swordKey, PersistentDataType.BYTE);
    }

    @EventHandler
    public void onCombat(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player attacker && event.getEntity() instanceof LivingEntity victim) {
            lastCombatTarget.put(attacker.getUniqueId(), victim.getUniqueId());
        }
        if (event.getEntity() instanceof Player defender && event.getDamager() instanceof LivingEntity damager) {
            lastCombatTarget.put(defender.getUniqueId(), damager.getUniqueId());
        }
    }

    private LivingEntity getLookedAtTarget(Player player) {
        Location eyeLoc = player.getEyeLocation();
        RayTraceResult result = player.getWorld().rayTrace(
                eyeLoc, eyeLoc.getDirection(), LOOK_LOCK_RANGE, FluidCollisionMode.NEVER, true, 1.0,
                entity -> entity instanceof LivingEntity && !entity.equals(player) && !entity.isDead()
        );
        return (result != null && result.getHitEntity() instanceof LivingEntity target) ? target : null;
    }

    @EventHandler
    public void onRightClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        if (!isWorldsEnd(player.getInventory().getItemInMainHand())) return;
        event.setCancelled(true);
        triggerSkill(player, null);
    }

    @EventHandler
    public void onRightClickEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        if (!isWorldsEnd(player.getInventory().getItemInMainHand())) return;
        event.setCancelled(true);
        LivingEntity directTarget = (event.getRightClicked() instanceof LivingEntity living && !living.isDead()) ? living : null;
        triggerSkill(player, directTarget);
    }

    private void triggerSkill(Player player, LivingEntity directTarget) {
        long now = System.currentTimeMillis();
        long lastUsed = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - lastUsed < COOLDOWN_MS) {
            double remaining = (COOLDOWN_MS - (now - lastUsed)) / 1000.0;
            player.sendActionBar(Component.text(String.format("技能冷卻中：%.1f 秒", remaining), NamedTextColor.RED));
            return;
        }
        LivingEntity target = (directTarget != null) ? directTarget : getLookedAtTarget(player);
        if (target != null) {
            lastCombatTarget.put(player.getUniqueId(), target.getUniqueId());
        } else {
            UUID targetId = lastCombatTarget.get(player.getUniqueId());
            if (targetId == null) {
                player.sendActionBar(Component.text("視線 50 格內無目標，且沒有可鎖定的交戰對象！", NamedTextColor.GRAY));
                return;
            }
            Entity targetEntity = Bukkit.getEntity(targetId);
            if (!(targetEntity instanceof LivingEntity livingTarget) || livingTarget.isDead() || !livingTarget.getWorld().equals(player.getWorld())) {
                player.sendActionBar(Component.text("目標已死亡或不在同一個世界！", NamedTextColor.GRAY));
                return;
            }
            target = livingTarget;
        }
        float originalPitch = player.getLocation().getPitch();
        Location startLoc = player.getLocation().add(0, 1, 0);
        Location targetLoc = target.getLocation();
        Vector backDir = targetLoc.getDirection().setY(0);
        backDir = (backDir.lengthSquared() < 0.001) ? new Vector(0, 0, -1) : backDir.normalize().multiply(-1.5);
        Location teleportLoc = targetLoc.clone().add(backDir);
        if (teleportLoc.getBlock().getType().isSolid() || teleportLoc.clone().add(0, 1, 0).getBlock().getType().isSolid()) {
            teleportLoc = targetLoc.clone();
        }
        Vector toTarget = targetLoc.toVector().subtract(teleportLoc.toVector()).setY(0);
        if (toTarget.lengthSquared() > 0.001) teleportLoc.setDirection(toTarget);
        teleportLoc.setPitch(originalPitch);

        player.teleport(teleportLoc);
        target.setNoDamageTicks(0);
        target.damage(SKILL_DAMAGE, player);
        player.swingMainHand();

        Sound lungeSound = Sound.sound(Key.key("minecraft", "item.spear.lunge"), Sound.Source.PLAYER, 1.0f, 1.0f);
        player.getWorld().playSound(lungeSound, teleportLoc.getX(), teleportLoc.getY(), teleportLoc.getZ());

        cooldowns.put(player.getUniqueId(), now);
        player.setCooldown(Material.NETHERITE_SWORD, 20);

        try {
            Location endLoc = teleportLoc.clone().add(0, 1, 0);
            player.getWorld().spawnParticle(Particle.PORTAL, startLoc, 40, 0.4, 0.6, 0.4, 0.15);
            player.getWorld().spawnParticle(Particle.DRAGON_BREATH, startLoc, 20, 0.3, 0.5, 0.3, 0.05, 1.0f);
            player.getWorld().spawnParticle(Particle.PORTAL, endLoc, 50, 0.5, 0.7, 0.5, 0.2);
            player.getWorld().spawnParticle(Particle.DRAGON_BREATH, endLoc, 30, 0.4, 0.5, 0.4, 0.08, 1.0f);
            player.getWorld().spawnParticle(Particle.WITCH, endLoc, 25, 0.4, 0.6, 0.4, 0.1);
            player.getWorld().spawnParticle(Particle.CRIT, target.getLocation().add(0, 1, 0), 20, 0.3, 0.4, 0.3, 0.2);
        } catch (Exception ignored) {}
    }
}


