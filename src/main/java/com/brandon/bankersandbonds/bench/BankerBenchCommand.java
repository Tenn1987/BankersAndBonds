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

    public BankerBenchCommand(JavaPlugin plugin, NamespacedKey benchKey, NamespacedKey benchIdKey) {
        this.plugin = plugin;
        this.benchKey = benchKey;
        this.benchIdKey = benchIdKey;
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
            pdc.set(benchIdKey, PersistentDataType.STRING, UUID.randomUUID().toString());
            tile.update(true);
            p.sendMessage("§aBanker bench created.");
            return true;
        }

        if (sub.equals("remove")) {
            pdc.remove(benchKey);
            pdc.remove(benchIdKey);
            tile.update(true);
            p.sendMessage("§cBanker bench removed.");
            return true;
        }

        return false;
    }
}
