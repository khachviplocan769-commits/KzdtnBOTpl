# ⚔️ KzdtnBOTpl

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

## ✨ Giới thiệu

**KzdtnBOTpl** là plugin đa chức năng dành cho máy chủ Minecraft Paper. Plugin cung cấp bảng điều khiển trực quan, hệ thống bot dạng người chơi giả, các luật PvP/SMP và nhiều tiện ích quản lý server.

## 🧭 Bảng điều khiển

- Mở menu trực tiếp trong game bằng **`/panel`** hoặc **`/sp`** (Paper Dialog API, không cần client mod).
- Có thể bật nhiều chế độ SMP cùng lúc; các chế độ không còn tự loại trừ nhau.
- Quyền quản trị: **`panel.admin`** (mặc định dành cho OP).

## 🤖 Fake Player Bot

Bot xuất hiện như người chơi trong thế giới, có thể được triệu hồi và điều khiển bằng lệnh **`/kz`**.

Các nhóm thao tác gồm:
- Triệu hồi một bot hoặc nhiều bot.
- Xem danh sách, xem túi đồ và Ender Chest.
- Điều khiển di chuyển, theo sau, đi đến vị trí và hướng nhìn.
- Trong tab **Bots**: chỉnh số lượng 1–10, team, độ khó, giáp, follow, bow và các mục tiêu AI; **Spawn selected** gọi theo cấu hình, **Clear my bots** thu hồi bot của bạn.
- Trong tab **Team Bots**: chọn team, đổi đội hình Circle/Triangle/Rectangle/Wall/Arrow/Star, chỉnh bán kính/khoảng cách và tập hợp đội.
- Cấu hình hành vi/PvP, bộ trang bị (kit) và tên bot.
- Thiết lập độ khó PvPTech dùng chung trong phần cài đặt bot.

Dùng **`/kz help`** để xem cú pháp lệnh trong game.

## 🏆 Các chế độ SMP

Bật/tắt từng chế độ trong **Panel → Plugins**. Có thể kết hợp nhiều chế độ trên cùng máy chủ.

| Chế độ | Mô tả |
|---|---|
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

## 🏛️ Structures & Dimensions

**Panel → Structures** có trình quản lý 5 điểm công trình:
- **2v1000 Arena**
- **Black Market**
- **Bridge Village**
- **Cindercrest Spawn**
- **Nether Civilization**

Đứng tại vị trí muốn lưu rồi bấm **Set here** ở đúng dòng. Sau khi lưu, bấm **Teleport** để dịch chuyển tới vị trí đó. Tọa độ và thế giới được lưu trong `plugins/KzdtnBOTpl/config.yml`; bạn tự xác định vị trí phù hợp với bản đồ server.

**Panel → Dimensions** quản lý riêng hai luật **Khóa Nether** và **Khóa End**. Các luật này không còn nằm lẫn trong mục World.

> Structures hiện là hệ thống lưu/đi tới tọa độ công trình, không tự dựng schematic hoặc xây công trình từ block. Plugin không tự bịa tọa độ cho bản đồ của bạn.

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

1. Tải artifact **`KzdtnBOTpl-java25`** từ GitHub Actions; giải nén và chép `KzdtnBOTpl.jar` vào thư mục `plugins/` của Paper.
2. Khởi động server Paper bằng Java 25. Người dùng cần quyền `panel.admin` (mặc định OP), vào server rồi chạy **`/panel`**.

 > **Lưu ý:** Panel sử dụng Dialog API native của Paper/Minecraft; người chơi không cần cài Fabric, mod client hoặc Resource Pack.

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


## Orbital system

The in-game Dialog panel includes the Orbital category. Current items include:

- Orbital Nuke and Stab with configurable TNT count, formation, ring count and spawn budget.
- Wither, Dog, Null Pearl, Portal TNT, Wind Charge, Soul Keeper, Mob/Warden, Rail Gun, Mafia Rod and Portal Stasis.
- Stasis Rod stores a safe return location; Null Horn and Null Totem summon the Null army.
- TNT spawning is tick-budgeted, concurrent TNT barrages are capped, temporary Vex/Warden summons are cleaned up, and Null army spawning uses the shared 200-bot server limit.

Orbital Nuke TNT count is configurable from 100 to 1,000. Soul Keeper and Warden counts can be adjusted from the Orbital panel.

- Farlands Orbital Cannon and Pearl Orbital TNT presets; Stasis Totem returns to a previously stored Stasis Rod anchor.
