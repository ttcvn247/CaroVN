# UI Design Standards — Caro AI

## 1. Theme & Visual Hierarchy
- Phong cách: **Clean Modern Wood / Minimal Dark** (tạo sự dịu mắt khi tập trung suy nghĩ).
  - **Light Mode (Mặc định - Bàn gỗ/Giấy kẻ):** Nền `#F7F3E8`, Đường kẻ lưới `#C7BFA6`.
  - **Dark Mode:** Nền `#0F1117`, Surface `#181B24`, Đường kẻ lưới `#2A2F3D`.
- **Quân cờ:**
  - **Quân X (Người chơi / Đỏ cam):** `#E53935` (Dark mode: `#FF5252`), nét vẽ bo tròn (`StrokeCap.Round`).
  - **Quân O (AI / Xanh dương):** `#1E88E5` (Dark mode: `#448AFF`), nét vẽ dày đồng bộ với X.
- **Highlight trực quan:**
  - Nước đi cuối cùng: Đổ nền cell màu `#FFE082` (alpha 0.45) + viền mảnh.
  - Chuỗi thắng (5 quân): Vẽ đường gạch ngang/dọc/chéo phát sáng (`strokeWidth` lớn) nối tâm 5 quân.

## 2. Touch UX & Ergonomics
- Hỗ trợ **Zoom (Pinch) & Pan (Kéo)** bàn cờ mượt mà trên màn hình nhỏ.
- Chống bấm nhầm (Fat-finger protection): Tuỳ chọn chế độ **"Chạm 2 lần để đặt quân"** (chạm lần 1 hiện bóng mờ preview, chạm lần 2 hoặc nhấn nút xác nhận mới đánh).
- Phản hồi vật lý: Rung nhẹ (`HapticFeedbackType.TextHandleMove`) khi đặt quân và hiệu ứng âm thanh "cạch" gọn gàng.
