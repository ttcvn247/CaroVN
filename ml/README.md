# CaroVN — Hướng dẫn Kích hoạt Tự học Toàn cầu (Supabase + Cloud GPU)

## Bước 1: Tạo Project Supabase (Miễn phí)
1. Tạo project mới trên [Supabase](https://supabase.com/).
2. Mở **SQL Editor** → dán toàn bộ nội dung file `supabase/schema.sql` và bấm **Run**.
3. Vào **Project Settings → API**, lấy:
   - `Project URL` (dạng `https://xxxx.supabase.co`)
   - `anon public key` (dán vào `SupabaseLearningConfig` trong `MainActivity.kt`)
   - `service_role key` (CHỈ dùng trên Cloud GPU Trainer, KHÔNG đặt trong app Android!).

## Bước 2: Kích hoạt đồng bộ trong App Android
Trong `app/src/main/java/com/caro/vn/MainActivity.kt`, điền `projectUrl` và `anonKey`:
```kotlin
val supabaseClient = SupabaseCloudLearningClient(
    SupabaseLearningConfig(
        projectUrl = "https://xxxx.supabase.co",
        anonKey = "eyJhbGciOi..."
    )
)
```
Từ thời điểm này, mọi máy tính bảng cài app sẽ tự động:
- Gửi ẩn danh các ván đấu hoàn chỉnh lên bảng `match_telemetry`.
- Tải nền sổ kinh nghiệm chuẩn `global_experience_book` về chạy offline trên máy.

## Bước 3: Chạy Huấn luyện trên Cloud GPU (Google Colab / Kaggle T4 miễn phí)
```bash
pip install torch numpy onnx
export SUPABASE_URL="https://xxxx.supabase.co"
export SUPABASE_SERVICE_ROLE_KEY="eyJhbGciOi..."
python ml/train_caro_alphazero.py
```
File đầu ra `caro_vn_20x20.onnx` có thể chuyển sang `.tflite` (`onnx2tf` / `ai-edge-torch`), upload lên **Supabase Storage** và khai báo 1 dòng trong bảng `ai_model_releases` để mọi thiết bị tự động cập nhật OTA.
