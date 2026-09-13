package com.brandon.bankersandbonds.gui;

import com.brandon.bankersandbonds.bank.BenchBankService;
import com.brandon.bankersandbonds.bank.BenchBankStorage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;

public final class BankManagementGUIListener implements Listener {

    private final JavaPlugin plugin;
    private final BankerSessionManager sessions;
    private final BenchBankService bank;

    public BankManagementGUIListener(
            JavaPlugin plugin,
            BankerSessionManager sessions,
            BenchBankService bank
    ) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.bank = bank;
    }

    private static boolean isMgmtGui(InventoryView view) {
        if (view == null) return false;
        String plain = PlainTextComponentSerializer.plainText()
                .serialize(view.title());
        return BankManagementGUI.TITLE.equals(plain);
    }

    private static boolean isNameGui(InventoryView view) {
        if (view == null) return false;
        String plain = PlainTextComponentSerializer.plainText()
                .serialize(view.title());
        return BankNameAnvilUI.TITLE.equals(plain);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (isMgmtGui(event.getView()) || isNameGui(event.getView())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onMgmtOpen(InventoryOpenEvent event) {
        if (!isMgmtGui(event.getView())) return;
        if (!(event.getPlayer() instanceof Player player)) return;

        BankerSession session = sessions.getOrCreate(
                player.getUniqueId(),
                "SHEKEL",
                "JDN"
        );
        sessions.hydrateBenchFromPlayer(player, session);

        if (session.benchId == null || session.benchId.isBlank()) {
            player.sendMessage("§cBench context missing. Re-open the bench.");
            player.closeInventory();
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(
                session.benchId,
                session.benchOwnerUuid,
                "SHEKEL",
                "Local Bank"
        );

        if (meta.president == null && session.benchOwnerUuid != null) {
            meta.president = session.benchOwnerUuid;
            bank.save();
        }

        BankManagementGUI.render(
                plugin,
                event.getView().getTopInventory(),
                meta,
                bank.totalDeposits(session.benchId),
                bank.isPresident(meta, player.getUniqueId())
        );
    }

    @EventHandler
    public void onMgmtClick(InventoryClickEvent event) {
        if (!isMgmtGui(event.getView())) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;

        if (event.getClickedInventory() == null
                || !event.getClickedInventory().equals(
                event.getView().getTopInventory()
        )) {
            return;
        }

        event.setCancelled(true);

        BankerSession session = sessions.getOrCreate(
                player.getUniqueId(),
                "SHEKEL",
                "JDN"
        );
        sessions.hydrateBenchFromPlayer(player, session);

        if (session.benchId == null || session.benchId.isBlank()) {
            player.sendMessage("§cBench context missing. Re-open the bench.");
            player.closeInventory();
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(
                session.benchId,
                session.benchOwnerUuid,
                "SHEKEL",
                "Local Bank"
        );

        if (meta.president == null && session.benchOwnerUuid != null) {
            meta.president = session.benchOwnerUuid;
            bank.save();
        }

        if (!bank.isPresident(meta, player.getUniqueId())) {
            player.sendMessage("§cYou are not the bank president.");
            player.closeInventory();
            return;
        }

        String action = BankManagementGUI.actionOf(
                plugin,
                event.getCurrentItem()
        );
        if (action == null) return;

        switch (action) {
            case BankManagementGUI.ACT_BACK -> {
                BankerGUI.open(player);
                return;
            }
            case BankManagementGUI.ACT_RENAME -> {
                BankNameAnvilUI.open(player, meta.name);
                return;
            }
            case BankManagementGUI.ACT_APR -> {
                if (event.isLeftClick()) {
                    bank.adjustDepositApr(player, meta, 0.005);
                } else if (event.isRightClick()) {
                    bank.adjustDepositApr(player, meta, -0.005);
                }
            }
            case BankManagementGUI.ACT_SPREAD -> {
                if (event.isLeftClick()) {
                    meta.spreadPct = clamp(
                            meta.spreadPct + 0.01,
                            0.0,
                            0.50
                    );
                } else if (event.isRightClick()) {
                    meta.spreadPct = clamp(
                            meta.spreadPct - 0.01,
                            0.0,
                            0.50
                    );
                }

                player.sendMessage(
                        "§6Exchange spread: §f"
                                + String.format(
                                Locale.US,
                                "%.1f%%",
                                meta.spreadPct * 100.0
                        )
                );
                bank.save();
            }
            case BankManagementGUI.ACT_ALERTS -> {
                if (event.isShiftClick() && event.isLeftClick()) {
                    meta.lowReserveRatio = clamp(
                            meta.lowReserveRatio + 0.05,
                            0.0,
                            1.0
                    );
                    player.sendMessage(
                            "§6Low reserve ratio: §f"
                                    + fmt(meta.lowReserveRatio)
                    );
                } else if (event.isShiftClick()
                        && event.isRightClick()) {
                    meta.lowReserveRatio = clamp(
                            meta.lowReserveRatio - 0.05,
                            0.0,
                            1.0
                    );
                    player.sendMessage(
                            "§6Low reserve ratio: §f"
                                    + fmt(meta.lowReserveRatio)
                    );
                } else if (event.isLeftClick()) {
                    meta.lowReserveAmount = Math.max(
                            0L,
                            meta.lowReserveAmount + 50L
                    );
                    player.sendMessage(
                            "§6Low reserve amount: §f"
                                    + meta.lowReserveAmount
                    );
                } else if (event.isRightClick()) {
                    meta.lowReserveAmount = Math.max(
                            0L,
                            meta.lowReserveAmount - 50L
                    );
                    player.sendMessage(
                            "§6Low reserve amount: §f"
                                    + meta.lowReserveAmount
                    );
                }
                bank.save();
            }
            default -> {
                return;
            }
        }

        BankManagementGUI.render(
                plugin,
                event.getView().getTopInventory(),
                meta,
                bank.totalDeposits(session.benchId),
                true
        );
    }

    @EventHandler
    public void onNameGuiClick(InventoryClickEvent event) {
        if (!isNameGui(event.getView())) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getInventory() instanceof AnvilInventory anvil)) return;

        if (event.getRawSlot() != 2) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(true);

        BankerSession session = sessions.getOrCreate(
                player.getUniqueId(),
                "SHEKEL",
                "JDN"
        );
        sessions.hydrateBenchFromPlayer(player, session);

        if (session.benchId == null || session.benchId.isBlank()) {
            player.sendMessage("§cBench context missing. Re-open the bench.");
            player.closeInventory();
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(
                session.benchId,
                session.benchOwnerUuid,
                "SHEKEL",
                "Local Bank"
        );

        if (meta.president == null && session.benchOwnerUuid != null) {
            meta.president = session.benchOwnerUuid;
            bank.save();
        }

        if (!bank.isPresident(meta, player.getUniqueId())) {
            player.sendMessage("§cYou are not the bank president.");
            player.closeInventory();
            return;
        }

        String proposed = BankNameAnvilUI.getProposedName(anvil);
        if (proposed == null) proposed = "Local Bank";
        proposed = proposed.trim();

        if (proposed.isBlank()) {
            player.sendMessage("§cName cannot be blank.");
            return;
        }
        if (proposed.length() > 24) {
            player.sendMessage("§cName too long (max 24 chars).");
            return;
        }

        meta.name = proposed;
        bank.save();

        player.sendMessage("§aBank renamed to §f" + proposed + "§a.");
        BankManagementGUI.open(player);
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    private static String fmt(double value) {
        return String.format(Locale.US, "%.2f", value);
    }
}