package vn.panel;

import java.util.*;

/**
 * Dựng panel "thanh bên + danh sách" thành chuỗi ký tự cho resource pack KzdtnUI.
 * Mỗi dòng chữ cao 9 px: lượt đầu trải nền (nhận cú bấm), lùi về đầu dòng rồi vẽ icon và chữ đè lên.
 * Icon và chữ được phát ở dòng ngay dưới (font đã đẩy lên 9 px) để nền dòng dưới không che mất.
 * Không phụ thuộc Bukkit.
 */
final class PanelLayout {
    record Run(String font, int color, String text, String action, String tip) { }

    record Nav(String icon, String label, int count, boolean selected, String action) { }

    /** state = null: dòng mở trang; starred = null: không phải chức năng bật/tắt. */
    record Item(String icon, String title, String desc, String action, String tip, Boolean state,
                Boolean starred, String starAction, String gearAction, String gearTip) { }

    record Page(String title, String subtitle, String search, List<Nav> nav, List<Item> items,
                String pager, String filter, String homeAction, String searchAction, String closeAction,
                String prevAction, String nextAction, String filterAction) { }

    static final int WIDTH = 394, ROWS = 7;
    private static final int LINES = 28, SIDE = 112, LEFT = 121, RIGHT = 386;
    private static final int PANEL = 0x15151B, SIDEBAR = 0x101015, ROW = 0x1E1E27, FIELD = 0x0D0D12, LINE = 0x2C2C38;
    private static final int WHITE = 0xF2F2F6, GRAY = 0x9292A2, DIM = 0x626274;

    private record Span(int x0, int x1, char shape, int color, String action, String tip) { }
    private record Mark(int x, String font, int color, String text, int advance) { }

    private final Map<Object, Object> metrics;
    private final List<List<Span>> spans = new ArrayList<>();
    private final List<List<Mark>> marks = new ArrayList<>();

    private PanelLayout(Map<Object, Object> metrics) {
        this.metrics = metrics;
        for (int i = 0; i < LINES; i++) {
            spans.add(new ArrayList<>());
            marks.add(new ArrayList<>());
        }
    }

    static List<Run> render(Map<Object, Object> metrics, Page page, int accent, int selected) {
        PanelLayout c = new PanelLayout(metrics);
        c.sidebar(page, accent, selected);
        c.header(page, accent);
        for (int i = 0; i < Math.min(ROWS, page.items().size()); i++) c.row(5 + i * 3, page.items().get(i), accent);
        c.footer(page, accent);
        return c.runs();
    }

    private void sidebar(Page page, int accent, int selected) {
        for (int line = 0; line < LINES; line++) span(line, 0, SIDE, 'f', SIDEBAR, null, null);
        for (int line = 0; line < 2; line++) span(line, 0, SIDE, 'f', SIDEBAR, page.homeAction(), "Về trang chủ");
        icon(0, 8, "sideicon", "home");
        text(0, 24, "sidebold", accent, "KzdtnBOTpl", SIDE - 26);
        for (int i = 0; i < page.nav().size() && 2 + i * 2 + 1 < LINES; i++) {
            Nav nav = page.nav().get(i);
            int line = 2 + i * 2;
            int fill = nav.selected() ? selected : SIDEBAR;
            span(line, 5, SIDE - 5, 'f', fill, nav.action(), "Mở mục " + nav.label());
            span(line + 1, 5, SIDE - 5, 'u', fill, nav.action(), "Mở mục " + nav.label());
            if (nav.selected()) {
                block(line, 5, 2, 'f', accent);
                block(line + 1, 5, 2, 'u', accent);
            }
            icon(line, 10, "sideicon", nav.icon());
            text(line, 26, nav.selected() ? "sidebold" : "side", nav.selected() ? WHITE : GRAY, nav.label(), 62);
            if (nav.count() > 0) textRight(line, SIDE - 9, "side", DIM, Integer.toString(nav.count()));
        }
        for (int line = 0; line < LINES; line++) block(line, SIDE, 1, 'f', LINE);
    }

    private void header(Page page, int accent) {
        text(0, LEFT, "big", WHITE, page.title(), 220);
        for (int line = 0; line < 2; line++) span(line, RIGHT - 18, RIGHT, line == 0 ? 'f' : 'u', ROW, page.closeAction(), "Đóng");
        icon(0, RIGHT - 15, "sideicon", "close");
        text(2, LEFT, "sub", GRAY, page.subtitle(), RIGHT - LEFT);
        span(3, LEFT, RIGHT, 'f', FIELD, page.searchAction(), "Tìm chức năng");
        span(4, LEFT, RIGHT, 'u', FIELD, page.searchAction(), "Tìm chức năng");
        icon(3, LEFT + 5, "sideicon", "search");
        boolean empty = page.search().isEmpty();
        text(3, LEFT + 22, "side", empty ? DIM : accent, empty ? "Tìm chức năng…" : page.search(), RIGHT - LEFT - 30);
    }

    private void row(int line, Item item, int accent) {
        boolean feature = item.starred() != null;
        int main = feature ? RIGHT - 62 : RIGHT;
        area(line, LEFT, main, item.action(), item.tip());
        if (feature) {
            area(line, RIGHT - 62, RIGHT - 46, item.starAction(), item.starred() ? "Bỏ yêu thích" : "Thêm vào yêu thích");
            area(line, RIGHT - 46, RIGHT - 30, item.gearAction(), item.gearTip());
            area(line, RIGHT - 30, RIGHT, item.action(), item.state() ? "Đang bật. Bấm để tắt." : "Đang tắt. Bấm để bật.");
        }
        icon(line, LEFT + 6, "icon", item.icon());
        int room = (feature ? RIGHT - 66 : RIGHT - 24) - (LEFT + 24);
        text(line, LEFT + 24, "bold", WHITE, item.title(), room);
        text(line + 1, LEFT + 24, "text", GRAY, item.desc(), room);
        if (feature) {
            icon(line, RIGHT - 59, "icon", item.starred() ? "star_on" : "star_off");
            icon(line, RIGHT - 42, "icon", item.gearAction() == null ? "gear_off" : "gear");
        }
        if (item.state() != null) icon(line, RIGHT - 23, "icon", item.state() ? "on" : "off");
        else icon(line, RIGHT - 14, "icon", "chevron");
    }

    private void area(int line, int x0, int x1, String action, String tip) {
        span(line, x0, x1, 'f', ROW, action, tip);
        span(line + 1, x0, x1, 'f', ROW, action, tip);
        span(line + 2, x0, x1, 't', ROW, action, tip);
    }

    private void footer(Page page, int accent) {
        int line = LINES - 2;
        span(line, LEFT, LEFT + 20, 'f', ROW, page.prevAction(), "Trang trước");
        span(line + 1, LEFT, LEFT + 20, 'u', ROW, page.prevAction(), "Trang trước");
        icon(line, LEFT + 8, "icon", "left");
        text(line, LEFT + 27, "side", GRAY, page.pager(), 70);
        span(line, LEFT + 100, LEFT + 120, 'f', ROW, page.nextAction(), "Trang sau");
        span(line + 1, LEFT + 100, LEFT + 120, 'u', ROW, page.nextAction(), "Trang sau");
        icon(line, LEFT + 108, "icon", "right");
        span(line, RIGHT - 110, RIGHT, 'f', ROW, page.filterAction(), "Đổi bộ lọc");
        span(line + 1, RIGHT - 110, RIGHT, 'u', ROW, page.filterAction(), "Đổi bộ lọc");
        text(line, RIGHT - 102, "side", accent, page.filter(), 100);
    }

    /** Vùng nền; vùng thêm sau đè lên vùng trước. */
    private void span(int line, int x0, int x1, char shape, int color, String action, String tip) {
        List<Span> old = new ArrayList<>(spans.get(line));
        List<Span> next = spans.get(line);
        next.clear();
        for (Span s : old) {
            if (s.x1 <= x0 || s.x0 >= x1) { next.add(s); continue; }
            if (s.x0 < x0) next.add(new Span(s.x0, x0, s.shape, s.color, s.action, s.tip));
            if (s.x1 > x1) next.add(new Span(x1, s.x1, s.shape, s.color, s.action, s.tip));
        }
        next.add(new Span(x0, x1, shape, color, action, tip));
    }

    private void block(int line, int x, int width, char shape, int color) {
        marks.get(line).add(new Mark(x, "ui", color, tiles(width, shape), width));
    }

    private void icon(int line, int x, String font, String name) {
        String[] glyph = metrics.get("icon." + name).toString().split(",");
        marks.get(line + 1).add(new Mark(x, font, 0xFFFFFF,
            Character.toString(Integer.parseInt(glyph[0])), Integer.parseInt(glyph[1])));
    }

    private void text(int line, int x, String font, int color, String text, int room) {
        String fitted = fit(font, text, room);
        if (!fitted.isEmpty()) marks.get(line + 1).add(new Mark(x, font, color, fitted, width(font, fitted)));
    }

    private void textRight(int line, int right, String font, int color, String text) {
        marks.get(line + 1).add(new Mark(right - width(font, text), font, color, text, width(font, text)));
    }

    private String face(String font) {
        return font.equals("big") ? "big" : font.endsWith("bold") ? "bold" : "text";
    }

    private int advance(String face, int codepoint) {
        Object value = metrics.get(face + "." + codepoint);
        return value == null ? -1 : Integer.parseInt(value.toString());
    }

    private int width(String font, String text) {
        String face = face(font);
        return text.codePoints().map(c -> Math.max(0, advance(face, c))).sum();
    }

    /** Bỏ ký tự pack không có và cắt bằng "…" cho vừa chỗ. */
    private String fit(String font, String text, int room) {
        if (text == null) return "";
        String face = face(font);
        StringBuilder clean = new StringBuilder();
        java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC).codePoints()
            .filter(c -> advance(face, c) >= 0).forEach(clean::appendCodePoint);
        if (width(font, clean.toString()) <= room) return clean.toString();
        while (clean.length() > 0 && width(font, clean + "…") > room) clean.setLength(clean.length() - 1);
        return clean.toString().stripTrailing() + "…";
    }

    private static String tiles(int width, char shape) {
        int base = 0xE000 + "ftbud".indexOf(shape) * 16;
        StringBuilder out = new StringBuilder();
        for (int bit = 8; bit >= 0; bit--) {
            while (width >= 1 << bit) {
                out.append((char) (base + bit)).append('\uF100'); // ô khối tiến thêm 1 px, lùi lại
                width -= 1 << bit;
            }
        }
        return out.toString();
    }

    private static String move(int dx) {
        StringBuilder out = new StringBuilder();
        int base = dx < 0 ? 0xF100 : 0xF000;
        for (int left = Math.abs(dx), bit = 9; bit >= 0; bit--) {
            while (left >= 1 << bit) {
                out.append((char) (base + bit));
                left -= 1 << bit;
            }
        }
        return out.toString();
    }

    private List<Run> runs() {
        List<Run> out = new ArrayList<>();
        for (int line = 0; line < LINES; line++) {
            List<Span> row = new ArrayList<>(spans.get(line));
            row.sort(Comparator.comparingInt(Span::x0));
            int cursor = 0;
            for (Span s : row) {
                if (s.x0 > cursor) out.add(new Run("ui", PANEL, tiles(s.x0 - cursor, 'f'), null, null));
                out.add(new Run("ui", s.color, tiles(s.x1 - s.x0, s.shape), s.action, s.tip));
                cursor = s.x1;
            }
            if (cursor < WIDTH) out.add(new Run("ui", PANEL, tiles(WIDTH - cursor, 'f'), null, null));
            cursor = WIDTH;
            // Phần không tô của ô lửng được lấp lại bằng màu nền xung quanh.
            List<Mark> draw = new ArrayList<>();
            for (Span s : row) {
                if (s.shape == 'f') continue;
                int around = s.x1 <= SIDE ? SIDEBAR : PANEL;
                char rest = s.shape == 't' ? 'b' : 'd';
                draw.add(new Mark(s.x0, "ui", around, tiles(s.x1 - s.x0, rest), s.x1 - s.x0));
            }
            draw.addAll(marks.get(line));
            for (Mark m : draw) {
                out.add(new Run("ui", 0xFFFFFF, move(m.x - cursor), null, null));
                out.add(new Run(m.font, m.color, m.text, null, null));
                cursor = m.x + m.advance;
            }
            out.add(new Run("ui", 0xFFFFFF, move(WIDTH - cursor) + (line < LINES - 1 ? "\n" : ""), null, null));
        }
        return out;
    }
}
