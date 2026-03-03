package com.brandon.bankersandbonds.bench;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public final class BankerBenchCommand implements CommandExecutor {

    private final JavaPlugin plugin;
    private final NamespacedKey benchKey;
    private final NamespacedKey benchIdKey;
    private final NamespacedKey benchOwnerKey;

    public BankerBenchCommand(JavaPlugin plugin, NamespacedKey benchKey, NamespacedKey benchIdKey) {
        this.plugin = plugin;
        this.benchKey = benchKey;
        this.benchIdKey = benchIdKey;
        this.benchOwnerKey = new NamespacedKey(plugin, "bench_owner");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {

        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only.");
            return true;
        }

        if (args.length != 1) return false;

        Block target = p.getTargetBlockExact(6);
        if (target == null || target.getType() != Material.LECTERN) {
            p.sendMessage("Look at a lectern (within 6 blocks).");
            return true;
        }

        if (!(target.getState() instanceof TileState tile)) {
            p.sendMessage("That lectern can't hold data (unexpected).");
            return true;
        }

        PersistentDataContainer pdc = tile.getPersistentDataContainer();
        String sub = args[0].toLowerCase();

        if (sub.equals("create")) {
            pdc.set(benchKey, PersistentDataType.BYTE, (byte) 1);

            String benchId = pdc.get(benchIdKey, PersistentDataType.STRING);
            if (benchId == null || benchId.isBlank()) {
                benchId = UUID.randomUUID().toString();
                pdc.set(benchIdKey, PersistentDataType.STRING, benchId);
            }

            pdc.set(benchOwnerKey, PersistentDataType.STRING, p.getUniqueId().toString());

            tile.update(true);
            p.sendMessage("§aBanker bench created. §7ID: §f" + benchId);
            return true;
        }

        if (sub.equals("remove")) {
            pdc.remove(benchKey);
            pdc.remove(benchIdKey);
            pdc.remove(benchOwnerKey);
            tile.update(true);
            p.sendMessage("§cBanker bench removed.");
            return true;
        }

        return false;
    }
}
