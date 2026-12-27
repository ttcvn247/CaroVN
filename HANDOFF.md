# HANDOFF.md — Cờ Caro AI (Luật Việt Nam)

## Trạng thái hiện tại
- Đã khởi tạo đầy đủ cấu trúc `.agent/` (rules, skills, workflows) và `PROJECT_MAP.md`.
- Đã hoàn thiện `domain/model/CaroModels.kt` (bao gồm `Difficulty`).
- Đã hoàn thiện `domain/rule/VietnamCaroRuleEngine.kt` (hỗ trợ luật chặn 2 đầu không thắng, cấu hình Overline và cạnh bàn cờ) kèm `VietnamCaroRuleEngineTest.kt`.
- Đã hoàn thiện `domain/ai/` (`CaroAI.kt`, `CaroHeuristicEvaluator.kt`, `MinimaxCaroAI.kt` với Candidate Generation bán kính 2, Move Ordering, Minimax + Alpha-Beta Iterative Deepening và VCF cho độ khó `HARD`) kèm `CaroAITest.kt`, `CaroHeuristicEvaluatorTest.kt`, `CaroAIBenchmarkTest.kt`.
- Đã hoàn thiện `core/ui/Theme.kt` (Light Mode `#F7F3E8`/`#C7BFA6` & Dark Mode `#0F1117`/`#181B24`/`#2A2F3D`).
- Đã hoàn thiện tầng `presentation/game/` (`GameUiState.kt`, `GameViewModel.kt`, `BoardCanvas.kt`, `GameScreen.kt`) kèm `GameViewModelTest.kt`.

## TODO tiếp theo
1. Tích hợp vào Android Studio project (có Gradle + Jetpack Compose + Material 3 + JUnit + Coroutines) để chạy toàn bộ Unit Test & Benchmark `HARD` (`< 800ms`/nước) và preview UI.
2. Thiết lập Room DB & DataStore (`data/local/`) để lưu lịch sử ván đấu (replay) và cài đặt người dùng (theme, chế độ chạm 2 lần, độ khó mặc định).
3. Bổ sung âm thanh "cạch" gọn gàng (`SoundManager` trong `core/ui/`) và màn hình `HomeScreen` / `HistoryScreen`.
