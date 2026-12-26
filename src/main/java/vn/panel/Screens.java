package vn.panel;

import org.bukkit.entity.Player;

final class Screens {
    /** closeDialog() chỉ có từ 1.21.8; bản 1.21.7 đóng màn hình bằng closeInventory(). */
    static void close(Player player) {
        try {
            player.closeDialog();
        } catch (NoSuchMethodError older) {
            player.closeInventory();
        }
    }
}
