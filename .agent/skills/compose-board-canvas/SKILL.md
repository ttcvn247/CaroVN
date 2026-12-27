---
name: compose-board-canvas
description: Vẽ bàn cờ Caro 15x15/19x19 tối ưu hiệu năng bằng Jetpack Compose Canvas.
---
# Compose Board Canvas Guidelines
1. Tách lớp vẽ tĩnh (lưới bàn cờ) và lớp vẽ động (quân cờ, highlight, preview) bằng `drawWithCache` để tránh vẽ lại toàn bộ lưới mỗi frame.
2. Sử dụng `pointerInput` với `detectTransformGestures` cho zoom/pan và `detectTapGestures` để quy đổi chính xác tọa độ pixel `(x, y)` sang `(row, col)`.
3. Giữ `offsetX`, `offsetY` và `scale` trong `BoardTransformState` để giới hạn biên kéo (không cho người dùng kéo bàn cờ bay khỏi màn hình).
