# Tactical Tank Arena（战术坦克大战）开发进度追踪

> 本文档随每个开发节点实时更新，方便核对里程碑完成度与课设答辩知识点复盘。架构总览见 [ARCHITECTURE.md](./ARCHITECTURE.md)。

---

## 一、里程碑总览

| 阶段 | 目标 | 当前状态 |
| :--- | :--- | :--- |
| **M0：工程启航与接口契约** | `config` / `math` / `event` / `controller` 公共契约 + 占位类 + 首批单元测试 | **已完成 ✅** |
| **M1：最小可玩跳弹原型** | `model` / `engine` / `PlayerController` + 简易战场渲染与跳弹 | **成员 A 实体体系、物理引擎与 60FPS 主循环已完成 ✅**（分支 `cloud`，三方已合流） |
| **M2：完整战斗与多态扩展** | 血量/三局两胜、2P 同屏、3 种多态道具、双阶段 `.txt` 地图 | **成员 B 地图/对局/道具调度与成员 A 多态道具/血量均已完成 ✅** |
| **M3：人机 AI 与视听质感** | 3 档 `AiStrategy`、菜单/结算/排行榜 UI、合成音效、战绩读写 | **成员 B（AI）与成员 C（UI/存储）均已完成 ✅**（机房无扬声器跳过音效） |
| **M4：联调验收与答辩交付** | 压力测试、全仓库规范审计、JAR 打包、课设报告与答辩演示 | **系统总装、三方联调、全量门禁与可执行 JAR 打包已完成 ✅**（分支 `cloud`） |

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
- [Tank.java](../src/main/java/com/tankarena/model/Tank.java) — M0 阶段坦克占位契约类（编号、阵营、坐标、炮塔角、存活状态），将在 M1 扩展为继承 `GameEntity` 的完整实体
- [GameWorld.java](../src/main/java/com/tankarena/engine/GameWorld.java) — M0 阶段战场世界占位契约类（持有 `GameEventBus` 与只读坦克列表视图），将在 M1 扩展完整实体管理

### 5. `com.tankarena.controller`（已完成 ✅）
- [InputState.java](../src/main/java/com/tankarena/controller/InputState.java) — 框架无关的不可变按键快照 DTO，内置对向按键抵消与八方向合成 `toDirection()`
- [ControlCommand.java](../src/main/java/com/tankarena/controller/ControlCommand.java) — 不可变控制指令（移动方向、单位向量、开火意图及可选显式瞄准角）
- [TankController.java](../src/main/java/com/tankarena/controller/TankController.java) — 策略接口，统一真人操控与人机 AI 决策
- [PlayerController.java](../src/main/java/com/tankarena/controller/PlayerController.java) — 零 Swing/AWT 依赖的玩家控制器，`volatile` 快照保障跨线程可见性，支持 `resetInput()` 防止按键粘连

### 6. `src/test/java/com/tankarena/`（已完成 ✅）
- [EngineTests.java](../src/test/java/com/tankarena/EngineTests.java) — 成员 A 公共契约与引擎断言测试（覆盖 `config`、`math`、`event`、`controller` 及 `GameWorld` 只读视图）
- [AiMapTests.java](../src/test/java/com/tankarena/AiMapTests.java) — 成员 B AI、地图网格与三局两胜契约测试入口
- [UiStorageTests.java](../src/test/java/com/tankarena/UiStorageTests.java) — 成员 C 窗口布局、游戏状态与事件展示元数据测试入口
- [TestRunner.java](../src/test/java/com/tankarena/TestRunner.java) — 纯 `java -ea` 统一测试入口，强制校验 `-ea` 断言已开启并依次委托三个模块套件

> 🎉 **M0 里程碑已全部封板！** 三位成员可基于公共契约无阻塞并行进入 **M1：最小可玩跳弹原型**。

---

## 二之一、成员 A：实体继承体系、物理引擎与 60FPS 主循环（分支 `cloud` 已完成 ✅）

### 1. `com.tankarena.model`（已完成 ✅）
- [GameEntity.java](../src/main/java/com/tankarena/model/GameEntity.java) — 抽象实体基类，封装编号、有限坐标校验、碰撞半径、存活生命周期与圆形重叠检测
- [Wall.java](../src/main/java/com/tankarena/model/Wall.java) — 静态轴对齐障碍墙体实体，封装 `RectBounds`
- [Bullet.java](../src/main/java/com/tankarena/model/Bullet.java) — 跳弹炮弹实体（默认最多 4 次反弹 / 5 秒 TTL、`ArrayDeque` 历史折线尾迹、`bounceX`/`bounceY`/`bounceCorner` 与贴墙出膛起点修正）
- [Tank.java](../src/main/java/com/tankarena/model/Tank.java) — 完整战斗坦克实体（3 HP、护盾抵挡、加速 1.45×、三连发 ±15° 散射、跨 ±π 最短弧炮塔平滑插值、开火冷却与渲染遥测字段，完整兼容 M0 三参构造）
- [PowerUp.java](../src/main/java/com/tankarena/model/PowerUp.java)、[ShieldPowerUp.java](../src/main/java/com/tankarena/model/ShieldPowerUp.java)、[SpeedBoostPowerUp.java](../src/main/java/com/tankarena/model/SpeedBoostPowerUp.java)、[TripleShotPowerUp.java](../src/main/java/com/tankarena/model/TripleShotPowerUp.java) — 多态道具抽象类与 3 种子类，拾取直接 `applyTo(tank)` 满足开闭原则

### 2. `com.tankarena.engine`（已完成 ✅）
- [GameWorld.java](../src/main/java/com/tankarena/engine/GameWorld.java) — 完整战场世界容器（墙体/坦克/炮弹/道具只读视图、`spawnPowerUp()` 工厂与 `cleanupInactiveEntities()` 安全清理）
- [CollisionResolver.java](../src/main/java/com/tankarena/engine/CollisionResolver.java) — 分轴贴墙平滑滑动、坦克间对称推离、贴墙炮口防穿墙修正、自适应子步进 + 12 次二分首次接触点镜像反射 + 连续扫掠坦克命中与跳弹自伤判定
- [PhysicsEngine.java](../src/main/java/com/tankarena/engine/PhysicsEngine.java) — 单帧物理推进统筹，严格遵循「先完成全部状态更新，再同步发布领域事件」的防重入原则
- [GameLoop.java](../src/main/java/com/tankarena/engine/GameLoop.java) — 零 Swing/AWT 依赖的 60FPS 固定步长累积器主循环（支持确定性 `advance()`、暂停无锁清零累积器、卡顿死亡螺旋钳制与守护线程安全启停）
- [EngineTests.java](../src/test/java/com/tankarena/EngineTests.java) — 覆盖多态道具、护盾与三连发、斜向贴墙滑动、解析公式跳弹点误差校验、4 次反弹上限、5 秒 TTL、高速防穿薄墙、贴墙开火防穿墙、状态先行事件顺序、自伤开关与主循环累积器测试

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
- [AiTactics.java](../src/main/java/com/tankarena/ai/AiTactics.java) — 战术几何工具（最近敌方检索、直线视野 LOS 射线、八方向递增偏转绕障、每 4° 采样 1 次墙面镜像反弹跳弹路径试探）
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
| `model` | 抽象基类 `GameEntity` 与继承体系、`PowerUp` 多态分派满足开闭原则（OCP）、`ArrayDeque` 维护有界尾迹队列、跨 `±π` 最短弧角差插值 | [GameEntity.java](../src/main/java/com/tankarena/model/GameEntity.java)、[Tank.java](../src/main/java/com/tankarena/model/Tank.java)、[Bullet.java](../src/main/java/com/tankarena/model/Bullet.java)、[PowerUp.java](../src/main/java/com/tankarena/model/PowerUp.java) |
| `engine` | 分轴滑动碰撞防卡死、自适应子步进 + 二分首次接触点防穿墙、连续扫掠线段-圆命中、固定步长累积器防死亡螺旋与「状态先行再发事件」防重入 | [CollisionResolver.java](../src/main/java/com/tankarena/engine/CollisionResolver.java)、[PhysicsEngine.java](../src/main/java/com/tankarena/engine/PhysicsEngine.java)、[GameLoop.java](../src/main/java/com/tankarena/engine/GameLoop.java) |
| `ui` | Java2D `Graphics2D` 抗锯齿矢量自绘与离屏快照解耦、二阶阻尼弹簧数值动画、多边形轮廓绘制与鼠标 `hitTest` 共用几何体 | [ArenaSceneRenderer.java](../src/main/java/com/tankarena/ui/render/ArenaSceneRenderer.java)、[SpringValue.java](../src/main/java/com/tankarena/ui/vfx/SpringValue.java)、[PauseOverlayRenderer.java](../src/main/java/com/tankarena/ui/overlay/PauseOverlayRenderer.java) |
| `storage` | `ScoreRepository` 接口与文件实现解耦（依赖倒置）、Java NIO `Files` / `SeekableByteChannel` UTF-8 读写、损坏行跳过与 `Comparator` 多级链式排序 | [ScoreRepository.java](../src/main/java/com/tankarena/storage/ScoreRepository.java)、[FileScoreRepository.java](../src/main/java/com/tankarena/storage/FileScoreRepository.java)、[ScoreRecord.java](../src/main/java/com/tankarena/storage/ScoreRecord.java) |
| `map` | 自定义受检异常 `MapParseException`、双阶段资源加载（外部 `Files` 优先 + `getResourceAsStream` 类路径回退 + 兜底默认地图）、`List.copyOf` 不可变领域对象与路径穿越防御 | [MapParseException.java](../src/main/java/com/tankarena/map/MapParseException.java)、[ArenaMap.java](../src/main/java/com/tankarena/map/ArenaMap.java)、[TextMapLoader.java](../src/main/java/com/tankarena/map/TextMapLoader.java) |
| `match` | 有限状态机（`GameState` 五态流转与非法状态守卫）、`Optional` 表达可选刷新指令、固定随机种子实现确定性单元测试、观察者事件发布 | [MatchSession.java](../src/main/java/com/tankarena/match/MatchSession.java)、[PowerUpSpawner.java](../src/main/java/com/tankarena/match/PowerUpSpawner.java) |
| `ai` | 策略模式运行时切换三档 AI、射线步进检测直线视野（LOS）、八方向递增偏转绕障、基于 AABB 最近点法线的 1 次墙面镜像反弹跳弹预判 | [AiController.java](../src/main/java/com/tankarena/ai/AiController.java)、[AiTactics.java](../src/main/java/com/tankarena/ai/AiTactics.java)、[HardAiStrategy.java](../src/main/java/com/tankarena/ai/HardAiStrategy.java) |
| `test` | 纯 JDK `assert` 与 `-ea` 启用校验、`try-finally` 恢复全局静态开关状态、离屏 `BufferedImage` 像素断言、分模块无冲突测试组织 | [TestRunner.java](../src/test/java/com/tankarena/TestRunner.java)、[EngineTests.java](../src/test/java/com/tankarena/EngineTests.java)、[UiStorageTests.java](../src/test/java/com/tankarena/UiStorageTests.java) |

---

## 四、最近一次验证记录
- **编译命令**：`.\scripts\build.ps1`（JDK 17，UTF-8）与 `javac -encoding UTF-8 -Xdoclint:all/private`（成员 A/B 与总装全包零告警）
- **编译结果**：95 个主源码文件 + 4 个测试源码文件全部编译通过，退出码 `0`，零错误零警告。
- **打包命令**：`.\scripts\package.ps1` 成功生成可执行 JAR `out/tactical-tank-arena.jar`（内置 4 张 `/maps/*.txt` 兜底地图，无重复条目）。
- **测试命令**：`java -ea -cp "out/main;out/test" com.tankarena.TestRunner`
- **测试结果**：`EngineTests`、`AiMapTests`、`UiStorageTests` 全部断言通过，退出码 `0`。
- **离屏预览导出**：`java "-Djava.awt.headless=true" -cp out/main com.tankarena.ui.demo.UiScreensPreviewExporter <output-dir>` 成功导出 7 张 `960×648` PNG 验收图（含主菜单彩蛋与全部新增界面）。
