# Tactical Tank Arena（战术坦克大战）需求与系统架构设计书

> 本设计书严格对齐《黄淮学院面向对象程序设计课程设计指导书》的考核标准（系统实现 40% + 课程设计报告 30% + 答辩演示 30%）与编码规范要求，并与仓库根目录的 `AGENTS.md` 和 `README.md` 保持完全同步。所有架构图、类图与算法说明均可直接复用进课程设计报告第 2 章《设计方案》。

---

## 1. 项目概述与视觉风格目标

本项目是一款面向桌面的 **2D 俯视角战术跳弹坦克对战游戏**，采用「暗色战术网格 + 2.5D 斜面墙体 + 发光炮弹拖尾 + 撞墙跳弹波纹」现代极简画风。

### 视觉设计规范（Java2D 矢量色板）

| 视觉元素 | 渲染方式 | 推荐色值 |
| :--- | :--- | :--- |
| 战术网格背景 | 深蓝灰底色 + 细腻网格线 + 边缘发光围墙 | 底色 `#131B24`、网格线 `#1E2B38` |
| 地图障碍墙体 | 2.5D 斜面高光边 + 底部投影阴影 | 墙面 `#4F5D6B`、高光 `#6C7C8C`、投影 `rgba(0,0,0,0.45)` |
| 玩家 1（蓝方坦克） | 圆形战术外环 + 履带车体 + 独立炮塔与炮管 | 主色 `#4FC3F7`、高光 `#B3E5FC` |
| 玩家 2 / 人机（红方） | 同结构矢量坦克，支持按 AI 难度叠加标识环 | 主色 `#FF6E5A`、高光 `#FFCCBC` |
| 跳弹炮弹与拖尾 | 高亮白核 + 径向光晕 + 历史折线渐变尾迹 + 撞墙波纹环 | 蓝方 `#5CE1FF`、红方 `#FF8A65` |
| 底部战术 HUD | 深色磨砂状态栏，显示模式名、双方血量/护盾/胜场、计时器 `MM:SS.ms` | 底色 `#0D131A`、文字 `#E2E8F0` |

---

## 2. 需求规格说明（PRD）

### 2.1 功能需求清单

| 模块 | 核心需求 | 细化规则 |
| :--- | :--- | :--- |
| **操控手感** | 8 方向平滑移动 + 键盘射击 | P1：`W/A/S/D` 支持单键及双键斜向 45° 归一化平滑移动，炮管平滑插值转向当前朝向，`J` 键射击；P2（双人同屏）：`↑/↓/←/→` 移动，`Enter` / 小键盘 `0` / `/` / 右 `Shift` 射击（兼容无小键盘笔记本并规避 Swing 按钮焦点冲突） |
| **跳弹物理** | 炮弹撞墙镜像反射 | 炮弹碰到墙体按入射角等于反射角反弹，单发炮弹最多反弹 **4 次**（或存活 **5 秒** 后自然消散），带折线发光拖尾与碰撞波纹特效 |
| **战斗与胜负** | 多血量制 + 三局两胜 | 每辆坦克默认 **3 点血量**，受击扣 1 点血；默认**炮弹仅伤敌方**（`GameConfig.selfDamageEnabled` 预留开关，可一键开启跳弹自伤）；率先赢下 2 局（三局两胜）取得整场胜利 |
| **对战模式** | 人机对战 + 双人同屏 | 支持 **1v1 人机**、**1v多 人机**（可切换简单/普通/困难 3 档 AI）与 **2P 双人同屏对战** |
| **战场道具** | 3 种多态增益道具 | 对局中定时在空地刷出：**护盾 Shield**（额外抵挡 1 次伤害）、**加速 SpeedBoost**（短时间移速提升 45%）、**散射 TripleShot**（接下来数发炮弹呈扇形三发齐射） |
| **多地图关卡** | 双阶段纯文本加载 | 优先读取外部 `resources/maps/*.txt`（免编译即可新增/修改地图），缺失时自动回退至 classpath / JAR 内置默认地图，确保双击 JAR 任意工作目录均可运行 |
| **暂停与音效** | 暂停快捷键 | 支持 `P` / `ESC` 暂停。因机房无扬声器，`audio` 合成音效模块已按用户确认跳过。 |
| **本地战绩存档** | 无外部数据库依赖 | 使用本地纯文本/CSV 文件存储历史对局战绩与胜率排行榜（按胜场、最快用时排序），通过 `ScoreRepository` 接口解耦 |

### 2.2 战场坐标系与地图格式契约

- **网格与窗口尺寸**：
  - 地图固定为 **`24 列 × 15 行`**，每格 **`40 × 40` 逻辑像素**；
  - 逻辑战场尺寸 **`960 × 600`**，底部 HUD 状态栏高度 **`48`**，主窗口内容区 **`960 × 648`**。
- **实体碰撞尺寸**：
  - 墙体单元：`40 × 40` AABB；
  - 坦克碰撞半径：`15px`（直径 `30px < 40px`，可顺滑穿过单格通道）；
  - 炮弹碰撞半径：`5px`（视觉光晕半径 `9px`）；
  - 道具碰撞半径：`14px`。
- **文本地图符号契约（`resources/maps/*.txt`，24 列 × 15 行）**：
  - `#`：不可破坏墙体（外圈四边强制封墙）
  - `.` 或空格：可通行空地
  - `1`：玩家 1（蓝方）出生点
  - `2`：玩家 2 或主敌人（红方）出生点
  - `E`：额外 AI 敌方出生点（用于 1v多 人机模式）
  - `P`：道具推荐刷新点（若未配置则在空地随机刷）

### 2.3 课程设计硬性红线（指导书扣分项自查表）

- **纯图形界面实现**：完整桌面 GUI（开始菜单 → 模式/地图/难度选择 → 战斗画布 → 暂停浮层 → 结算与排行榜），无控制台交互循环。
- **严禁拼音简写**：所有包名、类名、方法名、变量名与常量名均使用规范英文语义化命名（如 `PhysicsEngine`、`TankController`、`MAX_BOUNCES`），杜绝 `tk`、`zd`、`fs` 等拼音简写。
- **全量 Javadoc 注释**：**每个类、接口、枚举和每个方法前必须包含规范中文 Javadoc 注释**（说明功能、用途、`@param`、`@return` 与 `@throws`）。
- **异常处理健壮**：地图文件缺失、格式错误、存档文件损坏时优雅捕获并提示，绝不崩溃闪退。

---

## 3. 技术栈选型与构建方式

- **语言与运行环境**为纯 JDK 17，使用 Swing / Java2D 矢量自绘和本地文件持久化，零第三方外部依赖。
- 因机房无扬声器，原计划使用 `javax.sound.sampled` 的 `audio` 合成音效模块已按用户确认跳过。
- **跨平台一键命令**（Linux/macOS 开发 + Windows 机房答辩）：
  - **Linux / macOS**：`./scripts/build.sh`、`./scripts/run.sh`、`./scripts/package.sh`；测试 `java -ea -cp out/main:out/test com.tankarena.TestRunner`
  - **Windows PowerShell 5.1**：`.\scripts\build.ps1`、`.\scripts\run.ps1`、`.\scripts\package.ps1`；测试 `java -ea -cp "out/main;out/test" com.tankarena.TestRunner`

---

## 4. 系统分层架构与跨模块契约

### 4.1 四层解耦架构图

核心设计原则：**领域与物理逻辑层完全不依赖 Swing/AWT 图形组件**。`ui` 层通过框架无关的 `InputState` DTO 向 `controller` 传递按键状态，并单向读取 `GameWorld` 与订阅 `GameEventBus`。

```mermaid
flowchart TD
    subgraph UI["表现与交互层 (成员 C)"]
        Frame["MainFrame 主窗口"]
        Canvas["ArenaCanvas 战斗画布"]
        Input["KeyboardInput 翻译 KeyEvent 为 InputState"]
        Menu["ui.menu 主菜单"]
        Setup["ui.setup 战前部署"]
        Manual["ui.manual 操作手册"]
        Leaderboard["ui.leaderboard 战绩排行榜"]
        Overlay["ui.overlay 暂停与结算"]
        Render["ui.render 渲染快照、战场与 HUD"]
        Vfx["ui.vfx 战斗特效"]
        Theme["ui.theme 色板与绘制工具"]
        Demo["ui.demo 演示与预览导出"]
        Audio["audio 合成音效（机房无扬声器，已按用户确认跳过）"]
    end

    subgraph App["控制与主循环层 (成员 A / B 协同)"]
        Loop["GameLoop 60FPS 固定步长主循环"]
        Session["MatchSession 对局流程与三局两胜状态机"]
        Bus["GameEventBus 领域事件分发"]
    end

    subgraph Domain["核心领域层 (成员 A & B)"]
        World["GameWorld 战场实体容器"]
        Entities["GameEntity 实体体系 (Tank / Bullet / Wall / PowerUp)"]
        Physics["PhysicsEngine 移动 / AABB碰撞 / 跳弹反射"]
        Ctrl["PlayerController (仅读取 InputState)"]
        AI["AiController & AiStrategy (简单/普通/困难)"]
    end

    subgraph Infra["基础设施与数据层 (成员 B / C)"]
        MapLoader["TextMapLoader 双阶段地图解析"]
        Repo["ScoreRepository / FileScoreRepository 本地排行"]
        Config["GameConfig 全局数值常量"]
    end

    Input --> Ctrl
    Ctrl --> Loop
    Loop --> Session
    Session --> World
    Loop --> Physics
    Loop --> AI
    Physics --> Entities
    AI --> World
    Physics --> Bus
    Bus --> Vfx
    Bus --> Canvas
    Canvas --> World
    Canvas --> Render
    Canvas --> Overlay
    Render --> Theme
    Demo --> Render
    Frame --> Menu
    Frame --> Setup
    Frame --> Manual
    Frame --> Leaderboard
    Frame --> Canvas
    Frame --> MapLoader
    Frame --> Repo
    Canvas --> Repo
    Domain --> Config
```

### 4.2 关键跨模块契约（与 `AGENTS.md` 对齐）

1. **`ui` → `controller` 输入解耦**：`ui` 层负责将 Swing `KeyEvent` / 键位绑定翻译为纯 Java 的 `InputState` DTO（例如移动方向布尔标志与开火标志）后交给 `PlayerController`，`controller` 包绝不 `import java.awt.*` 或 `javax.swing.*`。
2. **双阶段地图加载（Dual-Stage Map Loading）**：`TextMapLoader` 优先查找工作目录下的外部 `resources/maps/*.txt`，若不存在则自动回退至 classpath / JAR 内部打包的默认地图，为从任意工作目录启动 `out/tactical-tank-arena.jar` 提供内置地图。
3. **无冲突分模块测试组织**：单元测试按模块拆分为 `EngineTests`（成员 A）、`AiMapTests`（成员 B）、`UiStorageTests`（成员 C），`TestRunner` 仅负责依次调用这三个入口，最大限度减少并行合并冲突。

### 4.3 标准包目录与 3 人权属划分

```text
Java-Course-Project/
├── AGENTS.md                           # AI 协作规范
├── README.md                           # 团队与项目说明
├── docs/
│   └── ARCHITECTURE.md                 # 本架构设计书
├── resources/
│   └── maps/                           # 纯文本战术地图 (01_crossfire.txt 等)
├── scripts/
│   ├── build.sh / build.ps1            # 跨平台一键编译
│   ├── run.sh / run.ps1                # 跨平台一键启动游戏
│   └── package.sh / package.ps1        # 打包可执行 JAR
└── src/
    ├── main/java/com/tankarena/
    │   ├── TankArenaApplication.java   # 程序入口 (公共)
    │   ├── config/                     # [公共契约] GameConfig、Team、GameState、Direction
    │   ├── math/                       # [公共契约] Vector2D、RectBounds
    │   ├── event/                      # [公共契约] GameEvent、GameEventListener、GameEventBus
    │   ├── controller/                 # [公共契约/A] TankController、ControlCommand、InputState、PlayerController
    │   ├── model/                      # [成员 A] GameEntity、Tank、Bullet、Wall、PowerUp 及 3 种子类
    │   ├── engine/                     # [成员 A] GameWorld、PhysicsEngine、CollisionResolver、GameLoop
    │   ├── ai/                         # [成员 B] AiController、AiStrategy 及 Easy/Normal/Hard 策略
    │   ├── map/                        # [成员 B] ArenaMap、MapLoader、TextMapLoader、MapParseException
    │   ├── match/                      # [成员 B] MatchSession、MatchRule、PowerUpSpawner
    │   ├── storage/                    # [成员 C] ScoreRecord、ScoreRepository、FileScoreRepository
    │   └── ui/                         # [成员 C] MainFrame、ArenaCanvas、KeyboardInput、BattleNavigationListener
    │       ├── theme/                  # ArenaTheme 色板与绘制工具
    │       ├── vfx/                    # VisualEffectManager、EffectBurst、SpringValue
    │       ├── render/                 # ArenaRenderSnapshot、ArenaSceneRenderer、HudRenderer 等
    │       ├── menu/                   # PersonaMenuPanel 主菜单与美术组件
    │       ├── overlay/                # PauseOverlayRenderer、ResultOverlayRenderer
    │       ├── leaderboard/            # LeaderboardPanel 战绩排行榜
    │       ├── manual/                 # ControlsManualPanel 操作手册
    │       ├── setup/                  # BattleSetupPanel 战前部署与地图预览
    │       └── demo/                   # 美术和菜单演示、UiScreensPreviewExporter
    └── test/java/com/tankarena/        # TestRunner + EngineTests / AiMapTests / UiStorageTests
```

因机房无扬声器，`audio/` 合成音效模块已按用户确认跳过，当前源码目录中没有该包。

---

## 5. 核心面向对象设计（UML 类图与答辩考点）

### 5.1 核心领域 UML 类图

```mermaid
classDiagram
    class GameEntity {
        <<abstract>>
        #String id
        #Vector2D position
        #double radius
        #boolean active
        +update(double dt)*
        +isActive() boolean
        +destroy() void
    }

    class Tank {
        -Team team
        -int health
        -int maxHealth
        -double hullAngle
        -double turretAngle
        -double baseMoveSpeed
        -double fireCooldownSeconds
        -int shieldCharges
        -double speedBoostTimerSeconds
        -int tripleShotAmmo
        -double recoilOffset
        -double hitFlashProgress
        -double treadPhase
        -TankController controller
        +applyCommand(ControlCommand cmd, double dt) void
        +updateOrientation(ControlCommand cmd, double dt) void
        +computeDesiredDisplacement(ControlCommand cmd, double dt) Vector2D
        +advanceTreadPhase(double movedPixels) void
        +takeDamage(int amount) boolean
        +fire() List~Bullet~
        +addShieldCharge() void
        +activateSpeedBoost(double durationSeconds) void
        +addTripleShotAmmo(int ammoCount) void
        +destroy() void
    }

    class Bullet {
        -String ownerId
        -Team team
        -Vector2D velocity
        -int remainingBounces
        -int bounceCount
        -double remainingLifeSeconds
        -Deque~Vector2D~ trailPoints
        +bounceX() boolean
        +bounceY() boolean
        +bounceCorner() boolean
        +resetSpawnPosition(Vector2D safePosition) void
        +recordTrailPoint() void
        +recordTrailPoint(Vector2D point) void
    }

    class PowerUp {
        <<abstract>>
        #PowerUpType type
        -double pulsePhase
        +applyTo(Tank tank)* void
        +getType() PowerUpType
        +getPulsePhase() double
    }

    class ShieldPowerUp {
        +applyTo(Tank tank)
    }

    class SpeedBoostPowerUp {
        +applyTo(Tank tank)
    }

    class TripleShotPowerUp {
        +applyTo(Tank tank)
    }

    class TankController {
        <<interface>>
        +decide(Tank self, GameWorld world, double dt) ControlCommand
    }

    class PlayerController {
        -InputState inputState
        +decide(Tank self, GameWorld world, double dt) ControlCommand
    }

    class AiController {
        -AiStrategy strategy
        +decide(Tank self, GameWorld world, double dt) ControlCommand
    }

    class AiStrategy {
        <<interface>>
        +computeCommand(Tank self, GameWorld world, double dt) ControlCommand
    }

    class ScoreRepository {
        <<interface>>
        +save(ScoreRecord record) void
        +findTopRecords(int limit) List~ScoreRecord~
    }

    GameEntity <|-- Wall
    GameEntity <|-- Tank
    GameEntity <|-- Bullet
    GameEntity <|-- PowerUp
    PowerUp <|-- ShieldPowerUp
    PowerUp <|-- SpeedBoostPowerUp
    PowerUp <|-- TripleShotPowerUp

    Tank --> TankController : uses
    TankController <|.. PlayerController
    TankController <|.. AiController
    AiController --> AiStrategy : delegates
    ScoreRepository <|.. FileScoreRepository
```

### 5.2 面向对象特性与课设答辩亮点映射

| Java 核心考点 | 本项目中的真实落地 | 答辩讲什么 |
| :--- | :--- | :--- |
| **封装（Encapsulation）** | `Vector2D` 不可变值对象、`Tank` 私有血量/护盾字段仅通过 `takeDamage()` 修改 | 防止外部随意改血量导致负数或绕过护盾校验 |
| **抽象类与继承** | `GameEntity` 抽取坦克、炮弹、道具共有位置/存活状态与生命周期 | 消除重复代码，方便 `GameWorld` 统一管理所有实体 |
| **多态（Polymorphism）** | 3 种道具继承 `PowerUp`，拾取时直接调用 `powerUp.applyTo(tank)`，无需 `if-else` 判断类型 | 新增第 4 种道具只需加一个子类，满足开闭原则（OCP） |
| **接口与策略模式** | `TankController` 统一真人与人机操控；`AiStrategy` 运行时切换简单/普通/困难 AI | 同一辆 `Tank` 既能给 P1、P2 玩也能给 AI 操控，代码复用度极高 |
| **观察者 / 事件回调** | `PhysicsEngine` 发布跳弹和击毁等领域事件，`VisualEffectManager` 通过 `GameEventBus` 订阅 | 物理引擎与 UI 特效解耦 |
| **集合框架与遍历安全** | `ArrayList` 管理实体、`ArrayDeque` 维护炮弹历史拖尾点，采用安全清理避免并发修改异常 | 讲清 `ConcurrentModificationException` 避坑方案 |
| **文件 I/O 与自定义异常** | `TextMapLoader` 双阶段解析 `.txt` 地图抛出 `MapParseException`；`FileScoreRepository` 持久化排行 | 展示 `Files` / `BufferedReader` 与规范异常捕获 |

---

## 6. 核心物理与算法方案

### 6.1 8 方向平滑移动与炮塔插值转向
- 读取 `InputState` 方向输入，合成单位方向向量 `(dx, dy)`（斜向移动归一化防止对角线超速）。
- 当移动向量非零时，计算目标角度 `Math.atan2(dy, dx)`，每帧按最短角差向目标角度平滑插值。

### 6.2 炮弹碰撞检测与跳弹反射（防穿墙 / 防卡角）
- 障碍墙体表示为轴对齐矩形 `RectBounds(x, y, w, h)`，炮弹表示为圆 `(cx, cy, r)`。
- 每帧推进采用**子步进（Sub-stepping）**（高速炮弹分 2 步移动），杜绝高速子弹穿透薄墙。
- 撞墙判定通过「圆心到矩形最近点 `(nearestX, nearestY)`」计算碰撞法线：
  - 若水平穿透更浅（撞到左右竖面）→ 翻转 `vx = -vx` 并推回墙外；
  - 若垂直穿透更浅（撞到上下横面）→ 翻转 `vy = -vy` 并推回墙外；
  - 每次反射往 `trailPoints` 队尾追加折点，并广播 `BulletBouncedEvent`。

### 6.3 三档 AI 决策设计（成员 B）
- **简单（Easy）**：随机游走 + 遇墙转向 + 玩家进入近似 8 方向直线视野时延迟开火。
- **普通（Normal）**：追踪玩家大致方位 + 贴墙沿切线绕障 + 稳定冷却射击，会躲避正面来袭炮弹。
- **困难（Hard）**：引入**射线试探（1 次反弹路径预判）**，当直接视线被墙挡住时尝试朝墙面打跳弹，并主动争夺附近刷新的护盾/散射道具。

---

## 7. 三人平行分工与 Git 协作规范

### 7.1 三人职责与交付边界

| 成员 | 负责包 | 核心交付内容 |
| :--- | :--- | :--- |
| **成员 A（组长）** | `config`、`math`、`event`、`model`、`engine`、`controller` | 公共契约、实体继承体系、60FPS 主循环、玩家 8 方向控制、墙体防卡死滑动、炮弹跳弹物理与道具生效 |
| **成员 B** | `ai`、`map`、`match`、`resources/maps/` | 4+ 张 `.txt` 战术地图与双阶段加载器、三档 `AiStrategy`、三局两胜 `MatchSession` 状态机与定时道具刷新 |
| **成员 C** | `ui`、`storage` | Swing 窗口与菜单/结算/排行榜、Java2D 暗色网格与发光跳弹渲染、本地战绩读写 |

### 7.2 Git 分支协作流

```mermaid
flowchart LR
    M0["main (随时可演示稳定版)"] --> DEV["dev (集成联调分支)"]
    DEV --> FA["feat/a-engine (成员 A)"]
    DEV --> FB["feat/b-ai-map (成员 B)"]
    DEV --> FC["feat/c-ui-audio (成员 C)"]
    FA -->|"阶段完成合并"| DEV
    FB -->|"阶段完成合并"| DEV
    FC -->|"阶段完成合并"| DEV
    DEV -->|"验收测试通过"| REL["main (里程碑演示版)"]
```

- 严禁直接向 `main` 提交未验证代码；
- 修改公共契约前先组内同步，由成员 A 合入 `dev` 后全员 `git pull`。

---

## 8. 三周敏捷里程碑与「边做边学 Java」路线图

| 阶段 | 时间周期 | 工程交付目标 | 同步精讲的 Java 知识点 |
| :--- | :--- | :--- | :--- |
| **M0：工程启航与接口契约** | 第 1 周 Day 1 | 完成双平台脚本、架构文档与公共接口契约（三人可立即并行开工） | JDK 编译/运行原理、`package`/`import`、类与接口、不可变对象 |
| **M1：最小可玩跳弹原型** | 第 1 周 Day 2~4 | 网格战场上线！蓝红坦克 8 方向移动 + `J` 发射带霓虹拖尾的反弹炮弹 | 封装、`abstract` 抽象类与继承、`ArrayList`/`ArrayDeque`、Swing 定时循环与键盘监听 |
| **M2：完整战斗与多态扩展** | 第 1 周 Day 5 ~ 第 2 周 Day 9 | 3 点血量/击毁、三局两胜、双人同屏（2P）、3 种多态道具、双阶段 `.txt` 多地图加载 | 多态与开闭原则、枚举 `enum`、文件 I/O、自定义异常与 `try-catch` |
| **M3：人机 AI 与视听质感** | 第 2 周 Day 10 ~ 第 2 周 Day 14 | 简单/普通/困难 3 档 AI、主菜单/选图/结算/排行榜界面、本地战绩读写（合成音效已按用户确认跳过） | 策略模式、有限状态机、观察者回调解耦、CSV/文本序列化 |
| **M4：联调验收、规范审计与答辩** | 第 3 周 Day 15~21 | 压力测试与手感微调；全仓库检查无拼音命名 + 100% Javadoc；打 JAR 包；写报告与模拟答辩 | 重构规范、单元测试思维、JAR 打包与 JVM 启动原理 |
