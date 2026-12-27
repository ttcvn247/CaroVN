---
name: vietnam-caro-rule-engine
description: Thiết kế và kiểm thử logic luật cờ Caro Việt Nam (chặn 2 đầu không thắng).
---
# Vietnam Caro Rule Engine Guidelines
Khi viết hoặc sửa `VietnamCaroRuleEngine`:
1. Kiểm tra 4 hướng từ nước đi mới nhất `(row, col)`: `(0,1)`, `(1,0)`, `(1,1)`, `(1,-1)`.
2. Đếm số quân liên tiếp cùng màu ở cả 2 phía dương và âm.
3. Kiểm tra 2 ô biên ngay sát chuỗi liên tiếp:
   - Ô biên được coi là "bị chặn" nếu nó nằm **trong bàn cờ** và chứa **quân đối thủ**.
   - Ô biên nằm ngoài biên bàn cờ (cạnh bàn) **không** bị tính là quân đối thủ chặn (theo luật phổ biến tại VN).
4. Kết quả trả về `WinResult.Win(winningCells: List<Cell>)` chỉ khi `count >= 5 && !(blockedLeft && blockedRight)`.
5. Luôn viết Unit Test cho các case: chặn 1 đầu (thắng), chặn 2 đầu (không thắng), sát biên bàn cờ (thắng), nước đôi (double threat).
