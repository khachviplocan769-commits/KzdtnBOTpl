# ⚔️ KzdtnBOTpl

Chạy trên Paper **1.21.7 trở lên** (kể cả 26.x). Bản cũ hơn chưa có Dialog API mà panel dùng.

<p align="center">
  <strong>Plugin quản lý máy chủ Minecraft Paper</strong><br>
  Menu quản trị • Fake Player Bot • PvP & SMP modes • Công cụ tiện ích
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Minecraft-1.21.11%2B-2ea44f?logo=minecraft&logoColor=white" alt="Minecraft 1.21.11+">
  <img src="https://img.shields.io/badge/Paper-1.21.11%2B-orange?logo=papermc" alt="Paper 1.21.11+">
  <img src="https://img.shields.io/badge/Java-25-red?logo=openjdk&logoColor=white" alt="Java 25">
  <img src="https://img.shields.io/badge/License-See%20Repository-lightgrey" alt="License">
</p>

## Dùng chung với VexBot

Cài thêm [VexBot](https://modrinth.com/plugin/vexbot) thì tab **Bots** trong `/panel` điều khiển bot VexBot (bấm nút = chạy lệnh `/vexbot`). Không cài thì tab này dùng bot riêng của plugin. Cài đặt bot và quản lý team thì dùng thẳng lệnh của VexBot.

Quân gọi bằng cần cổng, Soul Keepers, Portal Army, Nether Horn, Null Rod, null totem và vương quốc tự vào team của bạn (chưa có team thì plugin tạo `doi_<tên bạn>`), nên không đánh bạn.
Portal Army (`/kz portalrod`), Soul Keepers (`/orbital soulkeepers`), null totem (`/kz nulltotem`) và `/kz kingdom <tên> [kit]` cũng dùng VexBot khi có cài. Tù và (goat horn, kèn tập hợp, Nether Horn, Null Rod) cũng điều khiển bot VexBot.

Panel có mục **Nhân vật** ở thanh bên để chọn ai chơi nhân vật nào (cần VexBot), và không còn mục Horns. Tù và và lệnh `/horn` vẫn dùng được (`/horn settings` để chỉnh quân Nether).

## Trận mô phỏng (cần VexBot)

Mở `/panel` > **Trận mô phỏng**, hoặc gõ `/kz sim <tap_kich|thu_thanh|dai_chien|san_trum> [a|b|xem]`, dừng bằng `/kz sim stop`.

- Hai đội bot VexBot đánh nhau, có thủ lĩnh và viện binh.
- Trong menu, chọn trận rồi bấm vào từng nhân vật để giao cho người chơi (nhiều người cùng vào được); còn lại là bot. Không giao ai thì bạn đứng xem.
- Tab Bots > **Vương quốc**: chọn thủ lĩnh, ai ở nhà, đồ, giáp, độ khó, đội rồi gọi.
- Đồ, máu, vị trí của bạn được lưu ra file trước trận và trả lại khi hết trận (kể cả khi thoát game giữa chừng).
- Đứng ở bãi đất bằng, rộng: phe địch xuất hiện cách 30 block phía trước mặt. Bot có thể làm thay đổi địa hình.
- Sửa trận, quân số, đồ trong `plugins/KzdtnBOTpl/simulators.yml`, rồi `/kz sim reload`.

## Lính canh, động tác, công trình, cổng

- `/kz guard` (bot của bạn canh tại chỗ, `/kz guard stop`), `/kz allow <tên>` cho người được vào.
- `/kz record <tên>` rồi `/kz record stop`: ghi đi, nhìn, vung tay, ngồi, món cầm tay. Bot dùng lại khi đánh; chỉnh tần suất bằng `/kz moves often|sometimes|rarely|off`. `/kz replay <tên>` để xem.
- Bỏ file `.litematic` vào `plugins/KzdtnBOTpl/builds/`, gõ `/kz build <tên> slow|normal|fast`; `/kz build stop|undo`.
- `/kz portalrod` (Portal Army) hoặc `/kz portalrod stasis`; hoặc `/kz portal <người> [army|stasis]`.
- Portal Army: bạn hiện ra trước mặt mục tiêu, quân ra xong thì TNT phá cổng. `/kz portal keep on` để giữ cổng, `/kz portal clear` để dỡ.
- `/kz kingdom <null|soulkeepers|guards>` (hoặc nút trong tab Bots), `/kz nulltotem`, `/kz ambient <1-20>`.
- `/orbital drill`, `/orbital soulkeepers`, `/orbital set pearls 0-1000`.
- `/kz arena` (có khán giả), `/kz prison cell|yard`, `/kz jail <tên>`, `/kz free <tên>`, `/kz freetime`.
- Nuke: `/orbital set power 1-10 | spacing 1-6 | rings 1-40 | double on|off`.

## ✨ Giới thiệu

**KzdtnBOTpl** là plugin đa chức năng dành cho máy chủ Minecraft Paper. Plugin cung cấp bảng điều khiển trực quan, hệ thống bot dạng người chơi giả, các luật PvP/SMP và nhiều tiện ích quản lý server.

## 🧭 Bảng điều khiển

- Mở menu bằng **`/panel`** hoặc **`/sp`** (bảng thoại Dialog, không cần resource pack).
- Tìm chức năng: **`/panel search <từ khóa>`**, xóa tìm kiếm: **`/panel clear`**.
- Giao diện chia theo danh mục, có tìm kiếm, bộ lọc, yêu thích và công tắc bật/tắt.
- Có thể bật nhiều chế độ SMP cùng lúc; các chế độ không còn tự loại trừ nhau.
- Quyền quản trị: **`panel.admin`** (mặc định dành cho OP).

## 🤖 Fake Player Bot

Bot xuất hiện như người chơi trong thế giới, có thể được triệu hồi và điều khiển bằng lệnh **`/kz`**.

Các nhóm thao tác gồm:
- Triệu hồi một bot hoặc nhiều bot.
- Xem danh sách, xem túi đồ và Ender Chest.
- Điều khiển di chuyển, theo sau, đi đến vị trí và hướng nhìn.
- Cấu hình hành vi/PvP, bộ trang bị (kit) và tên bot.
- Thiết lập độ khó PvPTech dùng chung trong phần cài đặt bot.

- Tạo đội bằng lệnh: `/kz team create do red` (bạn vào đội luôn), `/kz team spawn do 3`, `/kz team war do xanh 5`, `/kz team kill do`. Màu: aqua, gold, purple, green, yellow, red, blue, cyan, white.
- Bot **không tự được cấp** mace, spear, elytra, đồ cart, cầu gió hay pháo hoa. Muốn bot dùng thì phát kit có món đó; bật mode chỉ cho phép dùng.
- Bot có skin ngẫu nhiên lấy từ Mojang theo tên tài khoản. Thêm tên (copy từ NameMC) vào `bot.skins.names` rồi `/kz skin reload`.
- Nuke chọn số vòng: `/orbital nuke 30` (1-40), hoặc lấy sẵn trong `/panel` > Orbitals. Từ 30 vòng trở lên rất nặng.
- Orbital: `/orbital nuke|stab|dogs|wither|chunkeater|stasis|totem|warden|pearl`, `/orbital give <người> <loại>`. Làm theo [Orbitalstrike-Plugin](https://github.com/xFairyzz/Orbitalstrike-Plugin) của Fairyzz (MIT). Nên đặt `max-tnt-per-tick: 1000` trong `spigot.yml`.
- Sau khi sửa file trong `Kz_kits/`, dùng **`/kz reloadkits`** để kiểm tra lỗi và phát lại kit cho bot đang dùng.

Dùng **`/kz help`** để xem cú pháp lệnh trong game.

## 🏆 Các chế độ SMP

Bật/tắt từng chế độ trong **Panel → Plugins**. Có thể kết hợp nhiều chế độ trên cùng máy chủ.

| Chế độ | Mô tả |
|---|---|
| 💥 **Unstable SMP** | Kỹ năng pháo quỹ đạo: Nuke, Stab, Wither và Dog. |
| 💎 **Bliss SMP** | Gem có nội tại/kỹ năng và năng lượng nhận được qua giao tranh. |
| 🌀 **Glitch SMP** | 21 loại Glitch với cơ chế tìm, lưu trữ và kích hoạt. |
| 🧪 **Infuse SMP** | Kết hợp một hiệu ứng Primary, một Support và Spark. |
| ❤️ **Lifesteal SMP** | Hạ gục người chơi để cướp tim; hết tim sẽ bị loại khỏi cuộc chơi. |
| 🥇 **Ranked SMP** | Xếp hạng từ #1 đến #20; thứ hạng ảnh hưởng lượng máu. |
| 💪 **Strength SMP** | Sức mạnh thay đổi khi hạ gục hoặc bị hạ gục, giới hạn từ -3 đến +5. |
| 🛡️ **Trim SMP** | Rèn kiếm với 18 khuôn Trim; mỗi khuôn gắn một kỹ năng riêng. Dùng chuột phải hoặc `/ability`. |
| 📈 **Level SMP** | Cấp XP quyết định lượng máu; khi chết mất cấp và người hạ gục nhận số cấp bị mất. |

### Lệnh SMP

- **`/smp`** — lệnh quản lý vật phẩm và hồi sinh SMP.
- **`/ability`** — kích hoạt kỹ năng của kiếm Trim đang cầm.
- **`/kzitem`** — phát vật phẩm tùy chỉnh (quyền quản trị).

> ℹ️ Một số chế độ có thiết lập riêng trong Panel. Hãy kiểm tra mô tả và giá trị đang chọn trong menu trước khi mở chế độ trên server chính.

## 🏛️ Structures — dán công trình một phát

Đặt file `.nbt` (structure block) hoặc `.schem` vào `plugins/KzdtnBOTpl/structures/`, rồi mở **Panel → Structures** và bấm vào tên file. Công trình hiện ngay trước mặt, đáy ngang chân bạn.

Tự tạo công trình: nhìn vào một góc bấm **Đặt điểm 1**, nhìn góc đối diện bấm **Đặt điểm 2**, rồi **Lưu vùng đã chọn**. Lệnh tương ứng: `/panel pos1|pos2|save <tên>|paste <tên>|undo`.

- Hoàn tác được 5 lần dán gần nhất (mất khi khởi động lại server).
- Không dán kèm mob. File `.schem` chỉ có khối, không có đồ trong rương hay chữ trên bảng.
- Không hỗ trợ `.schematic` cũ và `.litematic`.
- Giới hạn mặc định 500.000 khối (`structures.max-blocks`).

## 🖼️ Panel dạng ảnh (resource pack)

Gõ `/panel` lần đầu, server gửi `KzdtnUI.zip`; bấm đồng ý, đợi tải xong rồi gõ `/panel` lại. Chưa có pack thì vẫn dùng menu nút bấm.

- `/panel pack` — gửi lại pack. `/panel classic` — dùng menu nút bấm.
- Muốn cài tay: chép `resourcepack/KzdtnUI.zip` vào thư mục resourcepacks và đặt `menu.pack.assume-loaded: true`.
- Font: Inter (SIL OFL). Icon tự vẽ. Sinh lại pack: `python3 resourcepack/make_pack.py`.

## 🚀 Orbital

- **Nuke**: nhiều vòng TNT rơi từ trên cao xuống điểm đang nhìn (tầm 200 khối).
- **Stab**: khoan thẳng xuống đáy thế giới, obsidian chặn lại.
- **Hoàn tác hố nổ**: dựng lại hố của các đợt gần nhất. Rương và khối có dữ liệu không bị phá.

## ⚔️ Luật PvP & chiến đấu

Các tùy chọn trong Panel có thể dùng để cấu hình:
- Hoán đổi thuộc tính vũ khí, chặn hit Mace ngay sau khi đổi slot.
- Cấm Elytra, Mace, Totem, Crystal/Respawn Anchor hoặc giường nổ ở Nether/End.
- Tắt PvP, chống thoát giao tranh (Combat Log), hồi chiêu Ender Pearl.
- Giới hạn sát thương theo loại vũ khí và vụ nổ.

## 🌍 Thế giới & vật phẩm

- Chống Creeper/TNT phá địa hình, Enderman nhặt block và Phantom xuất hiện.
- Khóa Nether/End, chống giẫm ruộng, điều chỉnh thời tiết và lửa lan.
- Tự nung quặng, điều chỉnh tỉ lệ rớt táo, bảo vệ chất lỏng và tùy chỉnh dân làng.
- Cấu hình vật phẩm bị cấm, giới hạn chế tạo/số lượng, phù phép, thuốc và công thức.

## 👥 Tiện ích người chơi & quản trị

- **`/back`** — quay lại vị trí chết hoặc vị trí trước khi dịch chuyển.
- **`/coords`** — bật/tắt HUD tọa độ và hướng nhìn.
- **`/menti`** — bật/tắt ping khi được nhắc tên trong chat.
- Rương đồ khi chết, báo tọa độ chết, rương Ender 54 ô riêng.
- Bảo vệ/kick AFK, lời chào người chơi, giữ đồ khi chết.
- **`/announce`** — gửi thông báo tiêu đề đến toàn server.
- Các công cụ quản trị chat: chống spam, lọc từ cấm, khóa chat, chat chậm và bảo trì.

## 📋 Lệnh nhanh

| Lệnh | Chức năng |
|---|---|
| `/panel`, `/sp` | Mở bảng điều khiển |
| `/kz help` | Xem trợ giúp hệ thống bot |
| `/smp` | Quản lý tính năng SMP |
| `/ability` | Dùng kỹ năng kiếm Trim |
| `/kzitem` | Phát vật phẩm tùy chỉnh |
| `/back` | Quay lại vị trí trước đó |
| `/coords` | Bật/tắt HUD tọa độ |
| `/menti` | Bật/tắt ping nhắc tên |
| `/announce` | Gửi thông báo server |

## 📦 Cài đặt

- Phiên bản nền: **Paper 1.21.11**.
- Môi trường chạy và build: **Java 25**.
- CI kiểm tra trên Paper **1.21.11** và **26.2** bằng Java 25.
- Các phiên bản Paper mới hơn cần được xác nhận qua CI trước khi xem là tương thích, đặc biệt do Fake Player Bot sử dụng NMS.

1. Tải file `.jar` từ GitHub Actions artifact.
2. Chép file `.jar` vào thư mục `plugins/`.
3. Khởi động server bằng Java 25 và chạy **`/panel`** để cấu hình.

## 🛠️ Build từ mã nguồn

Dự án sử dụng Gradle và Java 25:

```bash
./gradlew clean jar
```

Trên Windows:

```bat
gradlew.bat clean jar
```

File JAR được tạo trong **`build/libs/`**.

## 🐛 Báo lỗi & đóng góp

Khi báo lỗi, vui lòng gửi:
- Phiên bản Minecraft/Paper và Java.
- Log lỗi đầy đủ từ console.
- Các bước tái hiện lỗi và tính năng đang bật.

---

<p align="center">
  <strong>⚙️ KzdtnBOTpl — Tùy chỉnh server theo cách của bạn!</strong>
</p>
