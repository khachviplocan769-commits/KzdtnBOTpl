package vn.panel;

import java.util.List;

/** Một màn hình chọn nhân vật: các nhóm nhân vật xếp hai cột, mỗi người có đầu skin và người đang đóng. */
record CastScreen(String title, String hint, List<Group> groups, List<Option> options, Runnable back) {
    record Group(String name, List<Entry> entries) {}

    /** head: tên để lấy đầu skin, null nếu không cần; note: chữ vàng bên phải (ai đang chơi). */
    record Entry(String head, String label, String note, Runnable click) {}

    /** closes: bấm xong thì đóng menu. */
    record Option(String label, String tooltip, boolean closes, Runnable click) {}
}
