# Project Standards — Caro AI Android

## 1. Architecture & State
- Mọi logic bàn cờ và AI phải nằm ở tầng `domain/` (pure Kotlin, không phụ thuộc Android Framework) để chạy Unit Test nhanh.
- Giao diện Compose chỉ nhận `GameUiState` (immutable) và bắn `GameIntent` / gọi hàm ViewModel.
- Tuyệt đối không chạy thuật toán AI trên Main Thread. Luôn sử dụng `withContext(Dispatchers.Default)`.

## 2. Vietnam Caro Rules (Luật bất biến)
- Bàn cờ mặc định: **15x15** (hỗ trợ mở rộng 19x19).
- **Điều kiện thắng:** Có đúng 5 quân liên tiếp (ngang, dọc, chéo chính, chéo phụ) VÀ **không bị đối thủ chặn cả 2 đầu**.
- Nếu 5 quân liên tiếp bị chặn cả 2 đầu → **Không thắng**, ván đấu tiếp tục.
- Nếu có >= 6 quân liên tiếp (Overline) không bị chặn 2 đầu → Tuỳ biến trong cấu hình (mặc định: vẫn thắng nếu không bị chặn 2 đầu).

## 3. Token & Edit Hygiene
- Trước khi sửa code, luôn đọc `PROJECT_MAP.md` và file liên quan bằng narrow read.
- Không đọc/ghi đè các file build, `.gradle/`, `build/`, hoặc lock file.
- Mỗi thay đổi logic luật chơi/AI bắt buộc đi kèm Unit Test tương ứng.
