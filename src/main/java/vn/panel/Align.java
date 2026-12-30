package vn.panel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;

import java.text.Normalizer;

/**
 * Nút của dialog luôn canh giữa chữ. Để giống bảng điều khiển (tên bên trái, ghi chú bên phải)
 * thì tính độ rộng theo font mặc định rồi chèn dấu cách vào giữa.
 */
final class Align {
    private static final int MARGIN = 4;

    static Component row(int width, Component left, Component right) {
        int gap = width - MARGIN * 2 - width(left, false) - width(right, false);
        return left.append(space(Math.max(4, gap))).append(right);
    }

    /** Dấu cách thường rộng 4px, in đậm 5px: ghép lại canh được từng pixel. */
    private static Component space(int pixels) {
        int bold = pixels % 4;
        int normal = (pixels - bold * 5) / 4;
        if (normal < 0) {
            bold = 0;
            normal = pixels / 4;
        }
        return Component.text(" ".repeat(normal))
            .append(Component.text(" ".repeat(bold)).decorate(TextDecoration.BOLD));
    }

    private static int width(Component component, boolean inheritedBold) {
        TextDecoration.State state = component.decoration(TextDecoration.BOLD);
        boolean bold = state == TextDecoration.State.NOT_SET ? inheritedBold : state == TextDecoration.State.TRUE;
        int total = 0;
        if (component instanceof TextComponent text) {
            // chữ có dấu rộng bằng chữ gốc
            String plain = Normalizer.normalize(text.content(), Normalizer.Form.NFD);
            for (int i = 0; i < plain.length(); i++) {
                char c = plain.charAt(i);
                if (Character.getType(c) == Character.NON_SPACING_MARK) continue;
                total += advance(c) + (bold ? 1 : 0);
            }
        } else total = 8; // biểu tượng và đầu skin
        for (Component child : component.children()) total += width(child, bold);
        return total;
    }

    private static int advance(char c) {
        return switch (c) {
            case '!', ',', '.', ':', ';', 'i', '|', '\'' -> 2;
            case 'l', '`' -> 3;
            case ' ', 'I', 't', '[', ']', '"', '*' -> 4;
            case '(', ')', '{', '}', '<', '>', 'f', 'k', '▌' -> 5;
            case '@', '~' -> 7;
            default -> 6;
        };
    }
}
