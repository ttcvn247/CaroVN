---
name: caro-ai-minimax
description: Xây dựng và tối ưu AI cờ Caro dùng Heuristic Evaluation + Minimax Alpha-Beta.
---
# Caro AI Optimization Guidelines
Để AI đánh thông minh và phản hồi dưới 1 giây trên thiết bị Android:
1. **Candidate Generation:** Chỉ xét các ô trống nằm trong bán kính `2` ô tính từ các quân đã đánh (giảm nhánh tìm kiếm từ 225 xuống ~15-30 ô).
2. **Move Ordering:** Chấm điểm nhanh từng ô ứng viên để duyệt nước ngon trước (giúp Alpha-Beta cắt tỉa tối đa).
3. **Bảng điểm Heuristic (Luật VN):**
   - 5 liên tiếp không bị chặn 2 đầu: `100_000_000`
   - 4 mở (0 đầu chặn - Live Four): `1_000_000`
   - 4 chặn 1 đầu (Dead Four): `50_000`
   - 3 mở (Live Three): `40_000`
   - 3 chặn 1 đầu: `1_000`
   - 2 mở: `500`
   - *Lưu ý:* Nếu 5 quân bị chặn 2 đầu, điểm bằng `0`.
4. **Cấp độ khó (Difficulty):**
   - Dễ: Depth 1 + thêm nhiễu ngẫu nhiên nhẹ.
   - Trung bình: Depth 2 (ưu tiên tấn công/phòng thủ trực diện).
   - Khó: Depth 3-4 kết hợp tìm nước ép thắng (VCF - Victory by Continuous Four).
