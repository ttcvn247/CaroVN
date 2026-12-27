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

## Bước 3: Chạy Huấn luyện Tự động Liên tục 24/7 trên Modal.com ($0 — nằm gọn trong $30 credit/tháng)

File `ml/modal_auto_train.py` đã được thiết kế chạy đều đặn **4 lần/ngày (mỗi 6 tiếng)**, có khóa trần `timeout = 900s` (tối đa `$17.70/tháng`, thực tế chỉ `~$8.26/tháng` — dư hơn 70% credit miễn phí!):
- Tự tải Champion hiện tại từ Modal Volume → kéo ván người thật từ Supabase → chạy 80 ván Self-Play batch trên GPU T4 → train → đấu Arena 24 ván với Champion.
- Nếu thắng `>= 54%`: tự export `.tflite` FP16 → tự đăng lên **GitHub Releases** → tự kích hoạt OTA trong bảng `ai_model_releases` trên **Supabase**!

### Cài đặt 1 lần duy nhất (3 phút):
```bash
pip install modal
modal setup
```
Tạo 1 Secret tên **`caro-vn-secrets`** tại https://modal.com/secrets gồm 4 biến:
- `SUPABASE_URL` = `https://laejmgmqspbpxeuzewds.supabase.co`
- `SUPABASE_SECRET_KEY` = `sb_secret_...`
- `GITHUB_REPO` = `ttcvn247/CaroVN`
- `GITHUB_TOKEN` = GitHub Personal Access Token (Fine-grained token cấp quyền **Contents: Read and write** cho repo `CaroVN`)

Sau đó triển khai chạy tự động 24/7:
```bash
modal deploy ml/modal_auto_train.py
```
*(Muốn chạy thử ngay lập tức 1 vòng: `modal run ml/modal_auto_train.py`)*

---

## (Tuỳ chọn) Huấn luyện thủ công trên Google Colab T4 miễn phí
Mở trực tiếp trên Colab: https://colab.research.google.com/github/ttcvn247/CaroVN/blob/main/ml/CaroVN_AlphaZero_Colab.ipynb
