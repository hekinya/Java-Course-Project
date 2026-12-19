# Tactical Tank Arena（战术坦克大战）开发进度追踪

> 本文档随每个开发节点实时更新，方便核对里程碑完成度与课设答辩知识点复盘。架构总览见 [ARCHITECTURE.md](./ARCHITECTURE.md)。

---

## 一、里程碑总览

| 阶段 | 目标 | 当前状态 |
| :--- | :--- | :--- |
| **M0：工程启航与接口契约** | `config` / `math` / `event` / `controller` 公共契约 + 占位类 + 首批单元测试 | **已完成 ✅** |
| **M1：最小可玩跳弹原型** | `model` / `engine` / `PlayerController` + 简易战场渲染与跳弹 | **已完成 ✅**（引擎、多态道具、主窗口与入口已补齐） |
| **M2：完整战斗与多态扩展** | 血量/三局两胜、2P 同屏、3 种多态道具、双阶段 `.txt` 地图 | **已完成 ✅**（成员 B 与引擎联调均已完成） |
| **M3：人机 AI 与视听质感** | 3 档 `AiStrategy`、菜单/结算/排行榜 UI、合成音效、战绩读写 | **已完成 ✅**（AI/UI/存储已接入 `MainFrame`；音效按确认跳过） |
| **M4：联调验收与答辩交付** | 压力测试、全仓库规范审计、修复与回归验证、JAR 打包、课设报告与答辩演示 | **部分完成（仓库内规范与缺陷修复已收尾）**。已完成全仓只读审计、双 Codex 四批修复与回归验证，并生成可执行 JAR；仍待 60 FPS 多 AI 压力测试、外部实机验收（含 JAR 双击试玩）、课设报告与答辩交付、合并至 `main`。 |

---

## 二、M0 公共契约包详细进度

### 1. `com.tankarena.config`（已完成 ✅）
- [Team.java](../src/main/java/com/tankarena/config/Team.java) — 蓝方 / 红方阵营枚举与 `opposite()`
- [GameConfig.java](../src/main/java/com/tankarena/config/GameConfig.java) — 全局战场尺寸（`960×600` + `48` HUD）、帧率步长、坦克/炮弹/道具数值及 `selfDamageEnabled` 开关
- [GameState.java](../src/main/java/com/tankarena/config/GameState.java) — `MENU` / `PLAYING` / `PAUSED` / `ROUND_OVER` / `MATCH_OVER` 状态枚举
- [Direction.java](../src/main/java/com/tankarena/config/Direction.java) — 8 方向与静止枚举、斜向归一化单位分量、`fromAxes()`
- [GameMode.java](../src/main/java/com/tankarena/config/GameMode.java) — 1v1 / 1v多 人机与双人同屏模式枚举
- [AiDifficulty.java](../src/main/java/com/tankarena/config/AiDifficulty.java) — 简单 / 普通 / 困难三档 AI 难度枚举
- [PowerUpType.java](../src/main/java/com/tankarena/config/PowerUpType.java) — 护盾 / 加速 / 散射三种道具枚举

### 2. `com.tankarena.math`（已完成 ✅）
- [Vector2D.java](../src/main/java/com/tankarena/math/Vector2D.java) — 不可变二维向量（加减、数乘、模长、安全归一化、点积、距离、角度、旋转、`equals`/`hashCode`）
- [RectBounds.java](../src/main/java/com/tankarena/math/RectBounds.java) — 不可变 AABB 矩形边界（点包含、矩形相交、钳制最近点 `closestPointTo`、圆-矩形碰撞 `intersectsCircle`）

### 3. `com.tankarena.event`（已完成 ✅）
- [GameEventType.java](../src/main/java/com/tankarena/event/GameEventType.java) — 领域事件类型枚举（发射、反弹、受击、击毁、道具刷新/拾取、回合/对局结束）及中文显示名
- [GameEvent.java](../src/main/java/com/tankarena/event/GameEvent.java) — 不可变领域事件值对象，承载事件类型与可选坐标、阵营、来源/目标编号、道具类型、描述文本，并提供语义化静态工厂方法
- [GameEventListener.java](../src/main/java/com/tankarena/event/GameEventListener.java) — `@FunctionalInterface` 事件监听器接口，支持 Lambda 与实现类订阅
- [GameEventBus.java](../src/main/java/com/tankarena/event/GameEventBus.java) — 同步观察者事件总线，支持全局与按类型订阅/退订、防重复注册及快照遍历防并发修改

### 4. `com.tankarena.model` & `com.tankarena.engine`（M0 占位类已完成 ✅）
- [Tank.java](../src/main/java/com/tankarena/model/Tank.java) — M0 阶段坦克占位契约类（编号、阵营、坐标、炮塔角、存活状态）；M1 阶段已重构为继承 `GameEntity` 的完整战斗实体
- [GameWorld.java](../src/main/java/com/tankarena/engine/GameWorld.java) — M0 阶段战场世界占位契约类（持有 `GameEventBus` 与只读坦克列表视图）；M1 阶段已扩展墙体/炮弹/道具管理与地图装载

### 5. `com.tankarena.controller`（已完成 ✅）
- [InputState.java](../src/main/java/com/tankarena/controller/InputState.java) — 框架无关的不可变按键快照 DTO，内置对向按键抵消与八方向合成 `toDirection()`
- [ControlCommand.java](../src/main/java/com/tankarena/controller/ControlCommand.java) — 不可变控制指令（移动方向、单位向量、开火意图及可选显式瞄准角）
- [TankController.java](../src/main/java/com/tankarena/controller/TankController.java) — 策略接口，统一真人操控与人机 AI 决策
- [PlayerController.java](../src/main/java/com/tankarena/controller/PlayerController.java) — 零 Swing/AWT 依赖的玩家控制器，`volatile` 快照保障跨线程可见性，支持 `resetInput()` 防止按键粘连

### 6. `src/test/java/com/tankarena/`（已完成 ✅）
- [EngineTests.java](../src/test/java/com/tankarena/EngineTests.java) — 成员 A 公共契约、领域实体与引擎断言测试（覆盖 `config`、`math`、`event`、`controller` 以及 `Wall`/`Bullet`/`Tank`/`PowerUp` 与 `GameWorld` 只读视图）
- [AiMapTests.java](../src/test/java/com/tankarena/AiMapTests.java) — 成员 B AI、地图网格与三局两胜契约测试入口
- [UiStorageTests.java](../src/test/java/com/tankarena/UiStorageTests.java) — 成员 C 窗口布局、游戏状态与事件展示元数据测试入口
- [TestRunner.java](../src/test/java/com/tankarena/TestRunner.java) — 纯 `java -ea` 统一测试入口，强制校验 `-ea` 断言已开启并依次委托三个模块套件

> 🎉 **M0 里程碑已全部封板！** 三位成员可基于公共契约无阻塞并行进入 **M1：最小可玩跳弹原型**。

---

## 二之一、M1 引擎、多态道具与主界面联调（已完成 ✅）

### 1. `com.tankarena.model` 多态道具
- [PowerUp.java](../src/main/java/com/tankarena/model/PowerUp.java) — 抽象道具基类（类型、悬浮相位 `pulsePhase`/`getPulsePhase()`、销毁后惰性不变量，并保留按类型创建子类的 `create(...)` 工厂）
- [ShieldPowerUp.java](../src/main/java/com/tankarena/model/ShieldPowerUp.java)、[SpeedBoostPowerUp.java](../src/main/java/com/tankarena/model/SpeedBoostPowerUp.java)、[TripleShotPowerUp.java](../src/main/java/com/tankarena/model/TripleShotPowerUp.java) — 护盾 / 加速 / 散射三种多态道具子类

### 2. `com.tankarena.engine`（已完成 ✅）
- [CollisionResolver.java](../src/main/java/com/tankarena/engine/CollisionResolver.java) — 圆形与 AABB 墙体碰撞、法线、穿透推出、坦克分轴贴墙滑动
- [PhysicsEngine.java](../src/main/java/com/tankarena/engine/PhysicsEngine.java) — 坦克控制与开火、炮弹子步进与镜面跳弹、命中/击毁、道具拾取与相位推进、领域事件发布
- [GameLoop.java](../src/main/java/com/tankarena/engine/GameLoop.java) — 与 Swing 无关的 60Hz 固定步长主循环调度器
- [GameWorld.java](../src/main/java/com/tankarena/engine/GameWorld.java) — 在 M0 契约上追加墙体/炮弹/道具容器与 `loadMap()`、`getWallBounds()`、`removeInactiveEntities()` 等管理方法

### 3. `com.tankarena.ui` 与程序入口（已完成 ✅）
- [KeyboardInput.java](../src/main/java/com/tankarena/ui/KeyboardInput.java) — 将 Swing 键盘事件翻译为框架无关的 `InputState`（P1：WASD + J；P2：方向键 + Enter/小键盘 0/`/`/右 Shift）
- [ArenaCanvas.java](../src/main/java/com/tankarena/ui/ArenaCanvas.java) — 战斗主画面：主循环、Java2D 渲染、暂停/结算覆盖层、道具刷新调度与战绩保存
- [BattleNavigationListener.java](../src/main/java/com/tankarena/ui/BattleNavigationListener.java) — 战斗画面向主窗口发起导航请求的回调接口
- [MainFrame.java](../src/main/java/com/tankarena/ui/MainFrame.java) — 主窗口与界面导航（主菜单 / 战前部署 / 战斗 / 排行榜 / 操作说明），支持窗口缩放、最大化与 `F11` 全屏切换
- [TankArenaApplication.java](../src/main/java/com/tankarena/TankArenaApplication.java) — 程序入口 `main`

---

## 二之二、成员 C：Java2D 美术、界面体系与本地战绩存储（`feat/c-ui-audio` 已完成 ✅）

> 注：因机房设备无扬声器，`com.tankarena.audio` 合成音效模块按用户确认跳过。所有界面均采用 **P5 高张力剪纸风 + `ArenaTheme` 暗色战术网格**，并将全部装饰星形统一替换为 **Google Gemini 四角星徽彩蛋**。

### 1. `com.tankarena.ui.theme` & `com.tankarena.ui.vfx`（已完成 ✅）
- [ArenaTheme.java](../src/main/java/com/tankarena/ui/theme/ArenaTheme.java) — 暗色战术网格、阵营/道具/粒子色板、高质量抗锯齿提示与 `createGeminiSparkle()` 四角星徽几何工具
- [SpringValue.java](../src/main/java/com/tankarena/ui/vfx/SpringValue.java)、[EffectBurst.java](../src/main/java/com/tankarena/ui/vfx/EffectBurst.java)、[VisualEffectManager.java](../src/main/java/com/tankarena/ui/vfx/VisualEffectManager.java) — 弹簧物理插值、全屏白闪/震屏、炮口闪光/跳弹波纹/击毁碎片等矢量特效管理（通过 `GameEventBus` 零耦合驱动）

### 2. `com.tankarena.ui.render`（已完成 ✅）
- [ArenaRenderSnapshot.java](../src/main/java/com/tankarena/ui/render/ArenaRenderSnapshot.java)、[TankVisualState.java](../src/main/java/com/tankarena/ui/render/TankVisualState.java)、[BulletVisualState.java](../src/main/java/com/tankarena/ui/render/BulletVisualState.java)、[PowerUpVisualState.java](../src/main/java/com/tankarena/ui/render/PowerUpVisualState.java)、[HudVisualState.java](../src/main/java/com/tankarena/ui/render/HudVisualState.java) — 与领域实体解耦的不可变渲染快照
- [ArenaSceneRenderer.java](../src/main/java/com/tankarena/ui/render/ArenaSceneRenderer.java) — 统筹 [BackgroundRenderer.java](../src/main/java/com/tankarena/ui/render/BackgroundRenderer.java)、[WallRenderer.java](../src/main/java/com/tankarena/ui/render/WallRenderer.java)、[TankRenderer.java](../src/main/java/com/tankarena/ui/render/TankRenderer.java)、[BulletRenderer.java](../src/main/java/com/tankarena/ui/render/BulletRenderer.java)、[PowerUpRenderer.java](../src/main/java/com/tankarena/ui/render/PowerUpRenderer.java)、[HudRenderer.java](../src/main/java/com/tankarena/ui/render/HudRenderer.java) 与 [RenderShapes.java](../src/main/java/com/tankarena/ui/render/RenderShapes.java) 的分层矢量渲染器

### 3. `com.tankarena.ui.menu`（已完成 ✅）
- [PersonaMenuPanel.java](../src/main/java/com/tankarena/ui/menu/PersonaMenuPanel.java)、[MenuAction.java](../src/main/java/com/tankarena/ui/menu/MenuAction.java)、[MenuListener.java](../src/main/java/com/tankarena/ui/menu/MenuListener.java) — 6 入口 P5 风格主菜单面板（键盘 `WASD`/方向键 + 鼠标交互 + 状态弹条）
- [MenuArt.java](../src/main/java/com/tankarena/ui/menu/MenuArt.java)、[MenuArtwork.java](../src/main/java/com/tankarena/ui/menu/MenuArtwork.java)、[TankKeyVisual.java](../src/main/java/com/tankarena/ui/menu/TankKeyVisual.java)、[CallingCardArtwork.java](../src/main/java/com/tankarena/ui/menu/CallingCardArtwork.java) — 剪纸斜切色块、网点底纹、坦克主视觉与 `[E]` 战术预告信隐藏彩蛋

### 4. `com.tankarena.ui.overlay`（已完成 ✅）
- [PauseOverlayRenderer.java](../src/main/java/com/tankarena/ui/overlay/PauseOverlayRenderer.java)、[PauseOverlayState.java](../src/main/java/com/tankarena/ui/overlay/PauseOverlayState.java)、[PauseOverlayAction.java](../src/main/java/com/tankarena/ui/overlay/PauseOverlayAction.java) — 战场半透明战术暂停覆盖层（含局况卡片与共形鼠标 `hitTest` 判定）
- [ResultOverlayRenderer.java](../src/main/java/com/tankarena/ui/overlay/ResultOverlayRenderer.java)、[ResultOverlayState.java](../src/main/java/com/tankarena/ui/overlay/ResultOverlayState.java)、[ResultOverlayAction.java](../src/main/java/com/tankarena/ui/overlay/ResultOverlayAction.java)、[OverlayArt.java](../src/main/java/com/tankarena/ui/overlay/OverlayArt.java) — 回合胜利（`ROUND CLEAR`）与三局两胜终局（`VICTORY / MATCH OVER`）结算覆盖层

### 5. `com.tankarena.storage` & `com.tankarena.ui.leaderboard`（已完成 ✅）
- [ScoreRepository.java](../src/main/java/com/tankarena/storage/ScoreRepository.java)、[ScoreRecord.java](../src/main/java/com/tankarena/storage/ScoreRecord.java)、[FileScoreRepository.java](../src/main/java/com/tankarena/storage/FileScoreRepository.java) — 零 Swing/AWT 依赖的纯 Java UTF-8 CSV 战绩仓库，自动建目录、按净胜局与耗时排序并容错跳过损坏行
- [LeaderboardPanel.java](../src/main/java/com/tankarena/ui/leaderboard/LeaderboardPanel.java)、[LeaderboardListener.java](../src/main/java/com/tankarena/ui/leaderboard/LeaderboardListener.java) — 支持 4 模式筛选、Top-3 金银铜徽章与空状态展示的战绩排行榜界面

### 6. `com.tankarena.ui.manual` & `com.tankarena.ui.setup`（已完成 ✅）
- [ControlsManualPanel.java](../src/main/java/com/tankarena/ui/manual/ControlsManualPanel.java)、[ManualListener.java](../src/main/java/com/tankarena/ui/manual/ManualListener.java) — 双人键位图解、Java2D 动态跳弹路径示意图与三种道具说明书
- [BattleSetupPanel.java](../src/main/java/com/tankarena/ui/setup/BattleSetupPanel.java)、[BattleSetupSelection.java](../src/main/java/com/tankarena/ui/setup/BattleSetupSelection.java)、[BattleSetupListener.java](../src/main/java/com/tankarena/ui/setup/BattleSetupListener.java)、[MapPreviewItem.java](../src/main/java/com/tankarena/ui/setup/MapPreviewItem.java) — 模式/AI 难度选择与 `24×15` 实时战术小地图预览面板

### 7. `com.tankarena.ui.demo` & 单元测试（已完成 ✅）
- [ArtShowcaseDemo.java](../src/main/java/com/tankarena/ui/demo/ArtShowcaseDemo.java)、[MenuShowcaseDemo.java](../src/main/java/com/tankarena/ui/demo/MenuShowcaseDemo.java)、[ShowcaseTimeline.java](../src/main/java/com/tankarena/ui/demo/ShowcaseTimeline.java)、[ShowcaseTank.java](../src/main/java/com/tankarena/ui/demo/ShowcaseTank.java)、[ShowcaseBullet.java](../src/main/java/com/tankarena/ui/demo/ShowcaseBullet.java) — 60FPS 交互式美术与主菜单演示入口
- [UiScreensPreviewExporter.java](../src/main/java/com/tankarena/ui/demo/UiScreensPreviewExporter.java) — 支持无头模式一键离屏导出 7 张 `960×648` 界面预览图
- [UiStorageTests.java](../src/test/java/com/tankarena/UiStorageTests.java) — 覆盖弹簧物理、事件特效、离屏战场绘制、主菜单与预告信动画、CSV 战绩存储排序/容错、暂停/结算 `hitTest` 及排行榜/手册/部署面板离屏渲染

---

## 二之三、成员 B：文本地图、对局状态机与人机 AI（已完成 ✅）

### 1. `com.tankarena.map` & `resources/maps/`（已完成 ✅）
- [01_crossfire.txt](../resources/maps/01_crossfire.txt)、[02_ricochet_hall.txt](../resources/maps/02_ricochet_hall.txt)、[03_fortress_core.txt](../resources/maps/03_fortress_core.txt)、[04_twin_pillars.txt](../resources/maps/04_twin_pillars.txt) — 4 张标准 `24×15` 纯文本战术地图，与成员 C `MapPreviewItem` 网格布局逐格一致
- [MapParseException.java](../src/main/java/com/tankarena/map/MapParseException.java) — 自定义受检异常，精准报告缺失、尺寸不符、非法符号、外圈缺口与出生点错误
- [ArenaMap.java](../src/main/java/com/tankarena/map/ArenaMap.java) — 不可变战场地图领域模型（墙体 AABB、P1/P2/额外 AI 出生点、道具刷新点及无 `P` 点空地回退、网格/像素墙体查询）
- [MapLoader.java](../src/main/java/com/tankarena/map/MapLoader.java) & [TextMapLoader.java](../src/main/java/com/tankarena/map/TextMapLoader.java) — 双阶段地图加载器（外部 `resources/maps/*.txt` 优先 → 类路径 `/maps/*.txt` 回退 → `loadOrDefault()` 内置默认兜底，兼容 UTF-8 BOM、空格空地与路径穿越拦截）

### 2. `com.tankarena.match`（已完成 ✅）
- [MatchRule.java](../src/main/java/com/tankarena/match/MatchRule.java) — 不可变对局规则配置（1v1 / 1v多 / 双人同屏工厂方法、三局两胜、道具刷新参数校验）
- [MatchSession.java](../src/main/java/com/tankarena/match/MatchSession.java) — 三局两胜有限状态机（`MENU`/`PLAYING`/`PAUSED`/`ROUND_OVER`/`MATCH_OVER`、暂停不计时、`evaluateRoundOutcome()` 自动胜负判定、`MM:SS.ms` 计时格式化、经 `GameEventBus` 发布 `ROUND_ENDED`/`MATCH_ENDED`）
- [PowerUpSpawnRequest.java](../src/main/java/com/tankarena/match/PowerUpSpawnRequest.java) & [PowerUpSpawner.java](../src/main/java/com/tankarena/match/PowerUpSpawner.java) — 定时道具刷新调度器（支持场上上限暂停、已占据位置净距避让与固定种子确定性测试）

### 3. `com.tankarena.ai`（已完成 ✅）
- [AiStrategy.java](../src/main/java/com/tankarena/ai/AiStrategy.java) & [AiController.java](../src/main/java/com/tankarena/ai/AiController.java) — 策略接口与人机控制器实现（实现 `TankController`，支持按 `AiDifficulty` 工厂创建与运行时动态切换策略）
- [AiTactics.java](../src/main/java/com/tankarena/ai/AiTactics.java) — 战术几何工具（最近敌方检索、直线视野 LOS 射线、24×15 网格四方向 BFS 寻路与基于真实碰撞半径和软余量的防振荡导航、每 4° 采样 1 次墙面镜像反弹跳弹路径试探）
- [EasyAiStrategy.java](../src/main/java/com/tankarena/ai/EasyAiStrategy.java)、[NormalAiStrategy.java](../src/main/java/com/tankarena/ai/NormalAiStrategy.java)、[HardAiStrategy.java](../src/main/java/com/tankarena/ai/HardAiStrategy.java) — 简单（随机游走+八方向延迟射击）、普通（追踪绕障+近距切线拉扯+直线瞄准）、困难（精准射击+隔墙 1 次反弹跳弹+附近道具点争夺）
- [AiMapTests.java](../src/test/java/com/tankarena/AiMapTests.java) — 完整覆盖 4 张官方地图、双阶段加载/兜底、7 类非法格式异常、三局两胜状态机、道具调度以及三档 AI 与隔墙跳弹预判断言

---

## 三、已沉淀的 Java 课设答辩知识点索引

| 所属模块 | 核心考点 | 代码落地点 |
| :--- | :--- | :--- |
| `config` | 枚举（`enum`）封装字段与行为、防止魔法数字、`volatile` 跨线程可见性、`1.0 / 60` 避免整数截断 | [GameConfig.java](../src/main/java/com/tankarena/config/GameConfig.java)、[Direction.java](../src/main/java/com/tankarena/config/Direction.java) |
| `math` | 不可变值对象（`final` 类 + `private final` 字段 + 运算返回新对象）、`Objects.requireNonNull` 快速失败、`Double.compare` 与模式匹配 `instanceof`、AABB 钳制求最近点与平方距离免开方优化 | [Vector2D.java](../src/main/java/com/tankarena/math/Vector2D.java)、[RectBounds.java](../src/main/java/com/tankarena/math/RectBounds.java) |
| `event` | 观察者模式解耦逻辑层与表现层、`@FunctionalInterface` 函数式接口与 Lambda 订阅、`EnumMap` 按枚举高效分组、快照拷贝遍历规避 `ConcurrentModificationException`、静态工厂方法封装语义化事件创建 | [GameEvent.java](../src/main/java/com/tankarena/event/GameEvent.java)、[GameEventBus.java](../src/main/java/com/tankarena/event/GameEventBus.java) |
| `controller` | 策略模式统一玩家与 AI 操控、DTO 解耦 Swing `KeyEvent` 与领域逻辑、`Collections.unmodifiableList` 只读视图防护、`volatile` 不可变快照保障界面线程与主循环线程可见性 | [InputState.java](../src/main/java/com/tankarena/controller/InputState.java)、[TankController.java](../src/main/java/com/tankarena/controller/TankController.java)、[PlayerController.java](../src/main/java/com/tankarena/controller/PlayerController.java) |
| `ui` | Java2D `Graphics2D` 抗锯齿矢量自绘与离屏快照解耦、二阶阻尼弹簧数值动画、多边形轮廓绘制与鼠标 `hitTest` 共用几何体 | [ArenaSceneRenderer.java](../src/main/java/com/tankarena/ui/render/ArenaSceneRenderer.java)、[SpringValue.java](../src/main/java/com/tankarena/ui/vfx/SpringValue.java)、[PauseOverlayRenderer.java](../src/main/java/com/tankarena/ui/overlay/PauseOverlayRenderer.java) |
| `storage` | `ScoreRepository` 接口与文件实现解耦（依赖倒置）、Java NIO `Files` / `SeekableByteChannel` UTF-8 读写、损坏行跳过与 `Comparator` 多级链式排序 | [ScoreRepository.java](../src/main/java/com/tankarena/storage/ScoreRepository.java)、[FileScoreRepository.java](../src/main/java/com/tankarena/storage/FileScoreRepository.java)、[ScoreRecord.java](../src/main/java/com/tankarena/storage/ScoreRecord.java) |
| `map` | 自定义受检异常 `MapParseException`、双阶段资源加载（外部 `Files` 优先 + `getResourceAsStream` 类路径回退 + 兜底默认地图）、`List.copyOf` 不可变领域对象与路径穿越防御 | [MapParseException.java](../src/main/java/com/tankarena/map/MapParseException.java)、[ArenaMap.java](../src/main/java/com/tankarena/map/ArenaMap.java)、[TextMapLoader.java](../src/main/java/com/tankarena/map/TextMapLoader.java) |
| `match` | 有限状态机（`GameState` 五态流转与非法状态守卫）、`Optional` 表达可选刷新指令、固定随机种子实现确定性单元测试、观察者事件发布 | [MatchSession.java](../src/main/java/com/tankarena/match/MatchSession.java)、[PowerUpSpawner.java](../src/main/java/com/tankarena/match/PowerUpSpawner.java) |
| `ai` | 策略模式运行时切换三档 AI、射线步进检测直线视野（LOS）、24×15 网格四方向 BFS + 真实半径软余量防振荡导航、近距切线滞回、基于 AABB 最近点法线的 1 次反弹跳弹节流缓存与开火前单束复核 | [AiController.java](../src/main/java/com/tankarena/ai/AiController.java)、[AiTactics.java](../src/main/java/com/tankarena/ai/AiTactics.java)、[NormalAiStrategy.java](../src/main/java/com/tankarena/ai/NormalAiStrategy.java)、[HardAiStrategy.java](../src/main/java/com/tankarena/ai/HardAiStrategy.java) |
| `test` | 纯 JDK `assert` 与 `-ea` 启用校验、`try-finally` 恢复全局静态开关状态、离屏 `BufferedImage` 像素断言、分模块无冲突测试组织 | [TestRunner.java](../src/test/java/com/tankarena/TestRunner.java)、[EngineTests.java](../src/test/java/com/tankarena/EngineTests.java)、[UiStorageTests.java](../src/test/java/com/tankarena/UiStorageTests.java) |

---

## 四、最近一次验证记录

M4 全仓只读审计后，双 Codex 分四批完成修复与回归验证。

1. 修复墙缝推出、同一步双反弹、反弹耗尽仍发事件和主循环暂停重入问题，补齐引擎测试与 Javadoc。
2. 修复重开回合时计时未复位和按键连发误触，补齐对局与输入回归测试。
3. 接入困难 AI 真实道具追踪，校准跳弹预判与引擎碰撞的一致性，加固地图和战绩校验。
4. 规定 Shell 脚本使用 LF、PowerShell 脚本使用 CRLF，同步架构和进度文档，清理 7 处类或接口头部的开发备注。

| 验证项 | Windows PowerShell 5.1 命令 | 结果 |
| :--- | :--- | :--- |
| 编译 | `.\scripts\build.ps1` | 使用 JDK 17 和 UTF-8 编译 96 个主源码文件、4 个测试源码文件，零错误、零警告 |
| 单测 | `java -ea -cp "out/main;out/test" com.tankarena.TestRunner` | `EngineTests`、`AiMapTests`、`UiStorageTests` 全部通过 |
| JAR 打包 | `.\scripts\package.ps1` | 生成 `out/tactical-tank-arena.jar`，已核对入口 `com.tankarena.TankArenaApplication` 和 4 张内置地图 |

三项命令退出码均为 `0`。外部实机验收及 JAR 双击试玩待完成。

### 历史验证记录

- **离屏预览导出**：`java "-Djava.awt.headless=true" -cp out/main com.tankarena.ui.demo.UiScreensPreviewExporter <output-dir>` 成功导出 7 张 `960×648` PNG 验收图（含主菜单彩蛋与全部新增界面）。
- **M1 联调验证（补充）**：`javac --release 17 -encoding UTF-8` 全量主源码编译通过；临时校验脚本验证直接命中/墙体跳弹/道具拾取/坦克贴墙滑动/固定步长调度/无头画布渲染；真实窗口冒烟验证主菜单进入 1v1 人机战斗与 `F11` 全屏↔还原均正常。

---

## 五、PR #14 留给 M4 联调的历史记录

第三批已接入困难 AI 道具追踪，并校准跳弹预判与引擎碰撞的一致性。以下保留 PR #14 当时记录的联调议题。

- **4px 离散采样擦角漏检**：M4 与成员 A `PhysicsEngine` / `CollisionResolver` 合流后，统一共享连续碰撞几何与法线口径；
- **测试解析验证器的精确圆角模型**：M4 联调阶段可进一步对齐真实物理引擎圆角反弹精度；
- **`HardAiStrategy` 真实道具追踪与性能压测**：接入 `GameWorld.getPowerUps()` 真实道具实体追踪、BFS 队列/访问数组缓冲复用以及 60 FPS 多 AI 压力测试。
