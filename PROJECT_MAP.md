# PROJECT_MAP.md — Cờ Caro AI (Luật Việt Nam)

## Tech Stack
- **Platform:** Android (minSdk 24, targetSdk 35)
- **Language:** Kotlin 2.x, Coroutines
- **UI:** Jetpack Compose + Material 3 + Custom Canvas (Board Rendering)
- **Architecture:** Clean Architecture + MVI / MVVM
- **DI / Storage:** Hilt (hoặc Koin), DataStore Preferences, Room (lưu lịch sử ván đấu)

## Directory Structure
```text
├── .agent/
│   ├── rules/
│   │   ├── project-standards.md
│   │   └── ui-design-standards.md
│   ├── skills/
│   │   ├── vietnam-caro-rule-engine/SKILL.md
│   │   ├── caro-ai-minimax/SKILL.md
│   │   └── compose-board-canvas/SKILL.md
│   └── workflows/
│       ├── init-feature.md
│       ├── benchmark-ai.md
│       └── handoff.md
├── app/src/main/java/com/caro/vn/
│   ├── core/
│   │   ├── ui/             # Theme, Color, Typography, Sound/Haptic Manager
│   │   └── util/           # Constants, Extensions
│   ├── domain/
│   │   ├── model/          # Board, Cell, Player, Move, GameState, Difficulty
│   │   ├── rule/           # VietnamCaroRuleEngine (Luật chặn 2 đầu)
│   │   └── ai/             # CaroAI (Minimax + Alpha-Beta + Threat Space Search)
│   ├── data/
│   │   ├── local/          # DataStore (settings), Room (match history/replay)
│   │   └── repository/     # GameRepositoryImpl
│   └── presentation/
│       ├── home/           # Menu chọn chế độ, độ khó
│       ├── game/           # GameScreen, BoardCanvas, GameViewModel, HudControls
│       └── history/        # Xem lại các ván đã đấu
└── app/src/test/java/com/caro/vn/
    └── domain/rule/        # VietnamCaroRuleEngineTest.kt
```
