# AGENTS.md

> If you made some changes.Before your PR,pls edit the [``PROGRESS.md``](./docs/PROGRESS.md),too.
> 
Instructions for AI coding agents working in this repository (`Tactical Tank Arena`, Java 17 Swing/Java2D).
For human-oriented project overview and gameplay details, see `README.md`.

## 1. Environment & Commands (Cross-Platform: Linux/macOS Bash & Windows PowerShell 5.1)

- **JDK**: Pure **JDK 17** (`javac`, `java`, `jar`). No Maven, no Gradle, no external JARs.
- **Shells**: Maintain parity between `.sh` (Linux/macOS Bash) and `.ps1` (Windows PowerShell 5.1). For any `.ps1` script, avoid bash `&&`/`||` chaining; use `;` and check `$LASTEXITCODE`.
- **Compile**:
  ```bash
  # Linux / macOS
  ./scripts/build.sh
  ```
  ```powershell
  # Windows PowerShell 5.1
  .\scripts\build.ps1
  ```
- **Run Tests** (pure Java assertions, zero test-framework dependencies; note classpath separator `:` on Linux/macOS vs `;` on Windows):
  ```bash
  # Linux / macOS
  java -ea -cp out/main:out/test com.tankarena.TestRunner
  ```
  ```powershell
  # Windows PowerShell 5.1
  java -ea -cp out/main;out/test com.tankarena.TestRunner
  ```
- **Run App**:
  ```bash
  # Linux / macOS
  ./scripts/run.sh
  ```
  ```powershell
  # Windows PowerShell 5.1
  .\scripts\run.ps1
  ```
- **Package Executable JAR**:
  ```bash
  # Linux / macOS
  ./scripts/package.sh
  ```
  ```powershell
  # Windows PowerShell 5.1
  .\scripts\package.ps1
  ```

## 2. Hard Constraints (Course Grading Red Lines — Zero Tolerance)

1. **Zero External Dependencies**: Use ONLY JDK 17 standard library (`java.*`, `javax.swing.*`, `javax.sound.sampled.*`). Do NOT add Maven/Gradle deps, external JARs, JavaFX, or database drivers.
2. **Pure GUI Only**: All user flows (menus, mode/map select, gameplay, pause, results, leaderboard) must run in Swing GUI. No console I/O loops.
3. **No Pinyin Abbreviations**: Every package, class, interface, enum, method, field, variable, and constant must use clear, idiomatic English names.
   - Forbidden: `Tk`, `Zd`, `fs`, `wj1`, `dtPath`, `pengZhuang()`
   - Required: `Tank`, `Bullet`, `score`, `playerOne`, `mapPath`, `resolveCollision()`
4. **Java Formatting**: UTF-8 encoding, 4-space indentation (no tabs), K&R braces, standard casing (`UpperCamelCase`, `lowerCamelCase`, `UPPER_SNAKE_CASE`, lowercase packages).
5. **Mandatory Chinese Javadoc Everywhere**: **Every class, interface, enum, and method** MUST have a Chinese Javadoc comment explaining its purpose, including `@param`, `@return`, and `@throws` where applicable.
6. **Crash-Free Error Handling**: Catch and handle missing/malformed map files, corrupted save files, and invalid inputs gracefully (prefer custom exceptions such as `MapParseException`) with UI alerts or safe fallbacks. Never let uncaught exceptions crash the app.
7. **Beginner-Readable OOP**: Code is read and defended by Java beginners. Prefer textbook, clean OOP (encapsulation, inheritance, polymorphism, Strategy, Observer) over clever abstractions; add concise Chinese inline comments on non-trivial physics/AI math.

## 3. Architecture & Ownership Boundaries

### Strict Layer Isolation
- Packages `config`, `math`, `event`, `model`, `engine`, `controller`, `ai`, `map`, `match`, `storage` **MUST NOT** import `javax.swing.*` or AWT GUI/rendering classes.
- `engine` / `PhysicsEngine` communicates collisions, bounces, hits, and pickups via `event` (`GameEventBus` / `GameEventListener`), never by directly calling `ui` or `audio`.
- Persistence MUST go through `ScoreRepository` interface (default: `FileScoreRepository`).

### Cross-Module Contracts
- **`ui` → `controller` Input Decoupling**: `ui` translates Swing `KeyEvent` / `KeyBindings` into framework-agnostic input state (e.g., boolean flags or a plain `InputState` DTO) and passes it to `PlayerController`. `controller` must never import AWT/Swing classes.
- **Dual-Stage Map Loading**: The `map` loader checks external `resources/maps/*.txt` first (allowing custom maps without recompiling) and automatically falls back to classpath/JAR-bundled default maps so double-clicked executable JARs run regardless of working directory.
- **Conflict-Free Test Organization**: Split test cases into per-module suites (`EngineTests`, `AiMapTests`, `UiStorageTests`). `TestRunner` only delegates to those three entry points to minimize merge conflicts during parallel work.

### Package Ownership (Multi-Agent / 3-Person Parallel Work)
Only modify packages assigned to your current task. Do not break public contract signatures without explicit coordination.

| Package / Path | Owner | Scope |
| :--- | :--- | :--- |
| `com.tankarena.config`, `math`, `event` | Shared Contract | Constants, enums, `Vector2D`, `RectBounds`, event bus |
| `com.tankarena.controller` | Shared Contract / A | `TankController`, `ControlCommand`, `PlayerController` |
| `com.tankarena.model`, `engine` | Member A | `GameEntity` hierarchy, `GameWorld`, `PhysicsEngine`, `GameLoop` |
| `com.tankarena.ai`, `map`, `match`, `resources/maps/` | Member B | `AiController`/`AiStrategy`, `.txt` map loader, `MatchSession`, spawner |
| `com.tankarena.ui`, `audio`, `storage` | Member C | Swing panels, `ArenaCanvas`, particles/HUD, synth audio, local scores |
| `src/test/java/com/tankarena/` | All | Pure `java -ea` unit/regression tests matching modified modules |
| `docs/` | All | Sync architecture/UML docs when contracts or structure change |

## 4. Core Gameplay Invariants (Do Not Drift)

- **Movement**: 8-direction normalized `WASD` (P1) / Arrow keys (P2), smooth turret angle interpolation; shoot via `J` (P1) / `Enter`, Numpad `0`, `/`, or Right `Shift` (P2 — fallback keys prevent issues on laptops without numpads and avoid Swing button `Enter` focus conflicts); `P`/`ESC` pause, `M` mute.
- **Ricochet Physics**: Sub-stepped bullet movement against AABB walls to prevent tunneling; mirror reflection up to 4 bounces (or 5s TTL); record trail vertices for glowing trajectory rendering.
- **Combat**: 3 HP default, best-of-3 rounds; default enemy-only damage with `GameConfig.selfDamageEnabled` toggle; 3 polymorphic `PowerUp` subclasses (`ShieldPowerUp`, `SpeedBoostPowerUp`, `TripleShotPowerUp`).

## 5. Definition of Done (Required Before Reporting Completion)

1. Compile all main and test sources cleanly with `javac -encoding UTF-8` (zero errors, zero encoding warnings).
2. Run relevant `java -ea` tests and verify all assertions pass.
3. Audit touched files:
   - Zero pinyin abbreviations;
   - 100% Chinese Javadoc on every class/interface/enum/method;
   - Zero Swing/AWT UI imports leaked into domain packages;
   - PowerShell 5.1 compatibility for any `.ps1` script changes.
4. Never commit directly to `main`; keep work on feature branches (`feat/a-engine`, `feat/b-ai-map`, `feat/c-ui-audio`) or `dev`.
