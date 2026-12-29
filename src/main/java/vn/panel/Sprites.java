package vn.panel;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.ObjectContents;

/** Biểu tượng vẽ trong chữ chỉ có từ 1.21.9; bản cũ hơn thì bỏ biểu tượng. */
final class Sprites {
    private static final boolean SUPPORTED = supported();

    private static boolean supported() {
        try {
            Class.forName("net.kyori.adventure.text.object.ObjectContents");
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    static Component of(String atlas, String sprite) {
        return SUPPORTED ? Holder.create(atlas, sprite) : Component.empty();
    }

    /** Đầu skin của một tên người chơi. */
    static Component head(String name) {
        return SUPPORTED ? Holder.head(name) : Component.empty();
    }

    // Lớp riêng để server cũ không bao giờ phải nạp ObjectContents.
    private static final class Holder {
        static Component create(String atlas, String sprite) {
            return Component.object(ObjectContents.sprite(Key.key("minecraft", atlas), Key.key("minecraft", sprite)));
        }

        static Component head(String name) {
            return Component.object(ObjectContents.playerHead(name));
        }
    }
}
