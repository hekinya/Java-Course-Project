package com.tankarena;

import com.tankarena.ai.AiController;
import com.tankarena.ai.EasyAiStrategy;
import com.tankarena.ai.HardAiStrategy;
import com.tankarena.ai.NormalAiStrategy;
import com.tankarena.config.AiDifficulty;
import com.tankarena.config.GameConfig;
import com.tankarena.config.GameMode;
import com.tankarena.config.GameState;
import com.tankarena.config.PowerUpType;
import com.tankarena.config.Team;
import com.tankarena.controller.ControlCommand;
import com.tankarena.engine.GameWorld;
import com.tankarena.event.GameEvent;
import com.tankarena.event.GameEventBus;
import com.tankarena.event.GameEventType;
import com.tankarena.map.ArenaMap;
import com.tankarena.map.MapLoader;
import com.tankarena.map.MapParseException;
import com.tankarena.map.TextMapLoader;
import com.tankarena.match.MatchRule;
import com.tankarena.match.MatchSession;
import com.tankarena.match.PowerUpSpawnRequest;
import com.tankarena.match.PowerUpSpawner;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Tank;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 成员 B 负责的 AI、地图加载与对局流程模块单元测试套件。
 * 覆盖公共配置契约、4 张外部文本战术地图解析、双阶段外部+类路径加载与容错回退、
 * 非法格式与非法路径字符校验、三局两胜状态机防重入、道具刷新调度、三档 AI 绕障无振荡与精确跳弹几何校验。
 */
public final class AiMapTests {

    /**
     * 私有构造方法，禁止外部实例化测试工具类。
     */
    private AiMapTests() {
    }

    /**
     * 执行成员 B 模块的全部断言测试用例。
     */
    public static void runAll() {
        testAiAndMatchConfigContracts();
        testLoadAllOfficialMaps();
        testDualStageClasspathAndCustomMapLoading();
        testMapFormatAndWindowsPathValidationErrors();
        testMatchSessionBestOfThreeAndReentrancy();
        testPowerUpSpawnerScheduling();
        testAiStrategiesTurretAlignmentAndRicochetGeometry();
        testAiNavigationAntiOscillationAndSupplyCooldown();
        System.out.println("[PASS] AiMapTests 全部断言通过");
    }

    /**
     * 验证 AI 难度、对战模式、道具种类以及地图网格与三局两胜基础契约。
     */
    private static void testAiAndMatchConfigContracts() {
        assert AiDifficulty.values().length == 3 : "人机难度应包含简单、普通、困难 3 档";
        assert !GameMode.PVE_ONE_VS_ONE.isTwoPlayerLocal() : "1v1 人机模式不应为本地双人模式";
        assert !GameMode.PVE_ONE_VS_MANY.isTwoPlayerLocal() : "1v多 人机模式不应为本地双人模式";
        assert GameMode.PVP_LOCAL.isTwoPlayerLocal() : "双人同屏模式应标记为本地双人";
        assert PowerUpType.values().length == 3 : "战场道具应包含护盾、加速、散射 3 种";
        assert GameConfig.GRID_COLUMNS == 24 && GameConfig.GRID_ROWS == 15 : "标准文本地图尺寸应为 24x15";
        assert GameConfig.ROUNDS_TO_WIN == 2 : "三局两胜所需胜场应为 2";
    }

    /**
     * 验证 4 张标准外部战术地图均可正确解析，且尺寸、墙体查询与出生点准确无误。
     */
    private static void testLoadAllOfficialMaps() {
        Path externalDir = resolveProjectMapsDirectory();
        MapLoader loader = new TextMapLoader(externalDir);
        List<String> expectedIds = List.of(
                "01_crossfire", "02_ricochet_hall", "03_fortress_core", "04_twin_pillars"
        );

        List<String> availableIds = loader.listAvailableMapIds();
        for (String expectedId : expectedIds) {
            assert availableIds.contains(expectedId) : "可用地图列表应包含 " + expectedId;
            ArenaMap map;
            try {
                map = loader.loadById(expectedId);
            } catch (MapParseException ex) {
                throw new AssertionError("加载官方地图失败: " + expectedId + " -> " + ex.getMessage(), ex);
            }

            assert map.getColumns() == GameConfig.GRID_COLUMNS : "地图列数应为 24";
            assert map.getRows() == GameConfig.GRID_ROWS : "地图行数应为 15";
            assert map.getPixelWidth() == GameConfig.ARENA_WIDTH : "地图像素宽度应为 960";
            assert map.getPixelHeight() == GameConfig.ARENA_HEIGHT : "地图像素高度应为 600";
            assert map.isWallAtTile(0, 0) : "左上角外圈必须是墙体";
            assert map.isWallAtTile(23, 14) : "右下角外圈必须是墙体";
            assert map.isWallAtTile(-1, 5) : "越界网格应视为墙体";
            assert map.isWallAtPosition(Vector2D.of(10.0, 10.0)) : "外圈墙体像素位置应判定为墙体";
            assert !map.isWallAtPosition(map.getPlayerOneSpawn()) : "玩家 1 出生点不能位于墙体内";
            assert !map.isWallAtPosition(map.getPlayerTwoSpawn()) : "玩家 2 出生点不能位于墙体内";
            assert map.getExtraEnemySpawns().size() == 2 : expectedId + " 应包含 2 个额外敌方出生点 E";
            assert map.getPowerUpSpawns().size() == 2 : expectedId + " 应包含 2 个道具推荐刷新点 P";
            assert map.getWallBounds().size() >= 74 : "地图至少应包含外圈 74 块封边墙体";
            assert map.toString().contains("tileSize=" + map.getTileSize()) : "toString 应输出实例字段 tileSize";
        }
    }

    /**
     * 验证双阶段地图加载：第一阶段外部自定义目录、第二阶段空外部目录真正回退类路径加载非默认地图、
     * 以及损坏文件与非法路径字符的安全兜底。
     */
    private static void testDualStageClasspathAndCustomMapLoading() {
        Path tempDir = null;
        Path emptyExternalDir = null;
        try {
            tempDir = Files.createTempDirectory("tankarena-map-test-");
            emptyExternalDir = Files.createTempDirectory("tankarena-empty-maps-");

            List<String> customLines = new ArrayList<>();
            customLines.add("\uFEFF########################");
            for (int row = 1; row < 14; row++) {
                if (row == 7) {
                    customLines.add("# 1                  2 #");
                } else {
                    customLines.add("#                      #");
                }
            }
            customLines.add("########################");

            Path customFile = tempDir.resolve("99_custom_arena.txt");
            Files.write(customFile, customLines, StandardCharsets.UTF_8);

            Path brokenFile = tempDir.resolve("98_broken.txt");
            Files.writeString(brokenFile, "INVALID_MAP_DATA", StandardCharsets.UTF_8);

            TextMapLoader loader = new TextMapLoader(tempDir);
            assert loader.listAvailableMapIds().contains("99_custom_arena") : "应扫描到外部新增自定义地图";

            ArenaMap customMap = loader.loadById("99_custom_arena");
            assert customMap.getPowerUpSpawns().isEmpty() : "未配置 P 时显式道具点列表应为空";
            assert !customMap.getEffectivePowerUpSpawns().isEmpty() : "未配置 P 时应回退为可通行空地列表";
            assert customMap.getPlayerOneSpawn().equals(ArenaMap.tileCenter(2, 7, GameConfig.TILE_SIZE))
                    : "玩家 1 出生点坐标计算错误";

            // 真正验证第二阶段类路径回退：外部目录为空，使用挂载 resources 目录的 ClassLoader 加载非默认地图 02_ricochet_hall。
            Path resourcesRoot = resolveProjectMapsDirectory().getParent();
            try (URLClassLoader classpathLoader = new URLClassLoader(
                    new URL[]{resourcesRoot.toUri().toURL()},
                    TextMapLoader.class.getClassLoader()
            )) {
                TextMapLoader stageTwoLoader = new TextMapLoader(emptyExternalDir, classpathLoader);
                ArenaMap classpathMap = stageTwoLoader.loadById("02_ricochet_hall");
                assert "02_ricochet_hall".equals(classpathMap.getMapId())
                        : "空外部目录应通过第二阶段类路径回退加载 02_ricochet_hall";
                assert classpathMap.getDisplayName().contains("跳弹回廊")
                        : "类路径加载的非默认地图应保留正确的中文展示名";
            }

            // 损坏地图通过 loadOrDefault 应安全回退至默认地图 01_crossfire 而不抛异常。
            ArenaMap fallbackMap = loader.loadOrDefault("98_broken");
            assert "01_crossfire".equals(fallbackMap.getMapId()) : "损坏地图应回退至 01_crossfire";

            // Windows 非法路径字符通过 loadOrDefault 绝不能抛出 InvalidPathException，应安全回退。
            for (String illegalId : List.of("bad?map", "bad*map", "a:b", "bad<map>", "a|b")) {
                ArenaMap safeFallback = loader.loadOrDefault(illegalId);
                assert "01_crossfire".equals(safeFallback.getMapId())
                        : "非法路径字符 '" + illegalId + "' 经 loadOrDefault 应安全回退默认地图";
            }

            // 不存在的地图通过 loadById 应抛出 MapParseException。
            boolean caughtMissing = false;
            try {
                loader.loadById("non_existent_map");
            } catch (MapParseException expected) {
                caughtMissing = true;
            }
            assert caughtMissing : "加载不存在的地图应抛出 MapParseException";
        } catch (IOException | MapParseException ex) {
            throw new AssertionError("双阶段与自定义地图测试出现意外异常: " + ex.getMessage(), ex);
        } finally {
            if (tempDir != null) {
                deleteDirectoryQuietly(tempDir);
            }
            if (emptyExternalDir != null) {
                deleteDirectoryQuietly(emptyExternalDir);
            }
        }
    }

    /**
     * 验证非法行数、列数、非法字符、末行为 null、外圈缺口、出生点错误以及 Windows 非法路径字符均抛出 {@link MapParseException}。
     */
    private static void testMapFormatAndWindowsPathValidationErrors() {
        List<String> validBase = createValidBaseLines();

        assertParseFails("short_rows", validBase.subList(0, 14), "行数不足 15 行应抛出异常");

        List<String> badWidth = new ArrayList<>(validBase);
        badWidth.set(3, "#....#");
        assertParseFails("bad_width", badWidth, "列数不足 24 列应抛出异常");

        List<String> badChar = new ArrayList<>(validBase);
        badChar.set(2, "#..X...................#");
        assertParseFails("bad_char", badChar, "包含非法字符 X 应抛出异常");

        // 末行为 null 时必须走统一的 MapParseException，不得在清理尾空行阶段提前抛出 NPE。
        List<String> trailingNull = new ArrayList<>(validBase);
        trailingNull.set(14, null);
        assertParseFails("trailing_null", trailingNull, "末行为 null 应抛出 MapParseException 而非 NPE");

        List<String> openBorder = new ArrayList<>(validBase);
        openBorder.set(0, "###########.############");
        assertParseFails("open_border", openBorder, "外圈存在非墙体字符应抛出异常");

        List<String> missingP1 = new ArrayList<>(validBase);
        missingP1.set(7, "#....................2.#");
        assertParseFails("missing_p1", missingP1, "缺少玩家 1 出生点应抛出异常");

        List<String> duplicateP2 = new ArrayList<>(validBase);
        duplicateP2.set(6, "#...................2..#");
        assertParseFails("duplicate_p2", duplicateP2, "存在多个玩家 2 出生点应抛出异常");

        // 路径穿越与 Windows 非法路径字符统一拦截为 MapParseException。
        TextMapLoader loader = new TextMapLoader(resolveProjectMapsDirectory());
        for (String badId : List.of("../secret", "bad?map", "bad*map", "c:map", "a|b")) {
            boolean caughtBadId = false;
            try {
                loader.loadById(badId);
            } catch (MapParseException expected) {
                caughtBadId = true;
            }
            assert caughtBadId : "非法地图标识 '" + badId + "' 应抛出 MapParseException";
        }
    }

    /**
     * 验证三局两胜对局状态机流转、事件发布时状态已更新、监听器防重入重复计分以及允许回调内推进下一回合。
     */
    private static void testMatchSessionBestOfThreeAndReentrancy() {
        ArenaMap map = new TextMapLoader(resolveProjectMapsDirectory()).loadOrDefault("01_crossfire");
        GameEventBus bus = new GameEventBus();
        List<GameEvent> roundEvents = new ArrayList<>();
        List<GameEvent> matchEvents = new ArrayList<>();

        MatchRule rule = MatchRule.oneVsOne(AiDifficulty.NORMAL);
        MatchSession session = new MatchSession(rule, map, bus);
        assert session.getState() == GameState.MENU : "新会话初始状态应为 MENU";

        Tank blueTank = new Tank("blue-1", Team.BLUE, map.getPlayerOneSpawn());
        Tank redTank = new Tank("red-1", Team.RED, map.getPlayerTwoSpawn());

        AtomicBoolean reentrantAttempted = new AtomicBoolean(false);
        AtomicInteger observedStateChecks = new AtomicInteger(0);
        bus.subscribe(GameEventType.ROUND_ENDED, event -> {
            roundEvents.add(event);
            GameState current = session.getState();
            assert current == GameState.ROUND_OVER || current == GameState.MATCH_OVER
                    : "发布 ROUND_ENDED 时状态应已切换，不能停留在 PLAYING";
            observedStateChecks.incrementAndGet();

            // 模拟监听器回调中重入 evaluateRoundOutcome，必须被忽略且不能重复计分。
            boolean reentrantEnded = session.evaluateRoundOutcome(List.of(blueTank, redTank));
            assert !reentrantEnded : "回调重入 evaluateRoundOutcome 不应触发重复结算";
            reentrantAttempted.set(true);

            if (current == GameState.MATCH_OVER) {
                assert session.getMatchWinner() == Team.BLUE : "终局 ROUND_ENDED 回调时 matchWinner 应已就绪";
            }
        });
        bus.subscribe(GameEventType.MATCH_ENDED, event -> {
            matchEvents.add(event);
            assert session.getState() == GameState.MATCH_OVER : "发布 MATCH_ENDED 时状态应已为 MATCH_OVER";
        });

        session.startMatch();
        assert session.getState() == GameState.PLAYING && session.getRoundNumber() == 1 : "开赛后应进入第 1 回合";

        session.tick(1.5);
        assert session.pause() && session.getState() == GameState.PAUSED : "战斗中应可切换为 PAUSED";
        session.tick(5.0);
        assert Math.abs(session.getRoundElapsedSeconds() - 1.5) < 1e-6 : "暂停期间不应累加回合计时";
        assert session.resume() && session.getState() == GameState.PLAYING : "暂停后应可恢复 PLAYING";

        // 第 1 回合：红方被击毁，蓝方 1:0 领先。
        assert !session.evaluateRoundOutcome(List.of(blueTank, redTank)) : "双方均存活时不应结束回合";
        redTank.destroy();
        assert session.evaluateRoundOutcome(List.of(blueTank, redTank)) : "仅剩蓝方存活时应结束回合";
        assert reentrantAttempted.get() : "应实际执行了回调重入防卫检查";
        assert session.getState() == GameState.ROUND_OVER : "未达 2 胜时应进入 ROUND_OVER";
        assert session.getBlueWins() == 1 && session.getRedWins() == 0 : "比分应严格为 1:0，不能被重入重复计分";
        assert roundEvents.size() == 1 && matchEvents.isEmpty() : "第 1 回合结束应发布 ROUND_ENDED 而非 MATCH_ENDED";

        // 验证在 ROUND_ENDED 监听器中直接调用 startNextRound 不会抛出 IllegalStateException。
        GameEventBus autoAdvanceBus = new GameEventBus();
        MatchSession autoAdvanceSession = new MatchSession(rule, map, autoAdvanceBus);
        autoAdvanceBus.subscribe(GameEventType.ROUND_ENDED, event -> {
            if (autoAdvanceSession.getState() == GameState.ROUND_OVER) {
                autoAdvanceSession.startNextRound();
            }
        });
        autoAdvanceSession.startMatch();
        autoAdvanceSession.finishRound(Team.RED);
        assert autoAdvanceSession.getState() == GameState.PLAYING && autoAdvanceSession.getRoundNumber() == 2
                : "监听器内调用 startNextRound 应顺利进入第 2 回合";

        // 第 2 回合：平局，比分保持 1:0，进入第 3 回合。
        session.startNextRound();
        assert session.getRoundNumber() == 2 && session.getRoundElapsedSeconds() == 0.0 : "新回合应重置回合计时";
        session.finishRound(null);
        assert session.getState() == GameState.ROUND_OVER : "平局不应结束整场对局";
        assert session.getBlueWins() == 1 && session.getRedWins() == 0 : "平局不应增加任何一方胜场";

        // 第 3 回合：蓝方再胜，达到 2:0，进入 MATCH_OVER 并广播 MATCH_ENDED。
        session.startNextRound();
        session.tick(65.25);
        session.finishRound(Team.BLUE);
        assert session.getState() == GameState.MATCH_OVER : "先达 2 胜应进入 MATCH_OVER";
        assert session.getMatchWinner() == Team.BLUE : "最终胜者应为蓝方";
        assert observedStateChecks.get() == 3 : "三次回合结算的监听器状态检查应全部执行";
        assert matchEvents.size() == 1 && matchEvents.get(0).getTeam() == Team.BLUE : "应广播蓝方获胜的 MATCH_ENDED";
        assert "01:05.25".equals(MatchSession.formatElapsedTime(65.25)) : "HUD 计时格式化不正确";
    }

    /**
     * 验证道具刷新调度器的冷却计时、上限暂停、占据点避让与重置行为。
     */
    private static void testPowerUpSpawnerScheduling() {
        ArenaMap map = new TextMapLoader(resolveProjectMapsDirectory()).loadOrDefault("01_crossfire");
        PowerUpSpawner spawner = new PowerUpSpawner(map, 4.0, 2, new Random(42L));

        assert spawner.update(2.0, 0, List.of()).isEmpty() : "冷却未满时不应刷新道具";
        assert Math.abs(spawner.getRemainingCooldownSeconds() - 2.0) < 1e-6 : "剩余冷却时间应为 2.0 秒";

        assert spawner.update(5.0, 2, List.of()).isEmpty() : "场上道具已达上限时不应刷新";

        List<Vector2D> allOccupied = map.getPowerUpSpawns();
        assert spawner.update(2.0, 0, allOccupied).isEmpty() : "全部刷新点被占据时不应重叠刷新";

        Optional<PowerUpSpawnRequest> spawned = spawner.update(0.1, 0, List.of(allOccupied.get(0)));
        assert spawned.isPresent() : "存在空闲刷新点时应成功生成刷新请求";
        assert spawned.get().getPosition().equals(allOccupied.get(1)) : "应避开被占据点并选择另一个空闲刷新点";
        assert Math.abs(spawner.getRemainingCooldownSeconds() - 4.0) < 1e-6 : "刷新成功后冷却应重置为完整间隔";
    }

    /**
     * 验证三档 AI 炮塔对准门控、统一炮弹半径 LOS、精确跳弹独立几何校验（含反例）以及无跳弹路径负向用例。
     */
    private static void testAiStrategiesTurretAlignmentAndRicochetGeometry() {
        List<String> lines = new ArrayList<>(15);
        lines.add("########################");
        for (int row = 1; row < 14; row++) {
            if (row >= 5 && row <= 9) {
                lines.add("#...........#..........#");
            } else if (row == 2) {
                lines.add("#.1..................2.#");
            } else {
                lines.add("#......................#");
            }
        }
        lines.add("########################");

        ArenaMap map;
        try {
            map = TextMapLoader.parseLines("ai_test_map", "AI 测试地图", lines);
        } catch (MapParseException ex) {
            throw new AssertionError("构造 AI 测试地图失败: " + ex.getMessage(), ex);
        }

        // 1. 清晰直线视野：炮塔背向目标（0 rad）时先转向不开火；对准目标（π rad）后正常开火。
        GameWorld openWorld = new GameWorld();
        Tank blueOpen = new Tank("p1", Team.BLUE, Vector2D.of(120.0, 100.0));
        Tank redOpen = new Tank("ai-1", Team.RED, Vector2D.of(480.0, 100.0));
        redOpen.setTurretAngle(0.0);
        openWorld.addTank(blueOpen);
        openWorld.addTank(redOpen);

        AiController controller = new AiController(new EasyAiStrategy(map, new Random(7L)));
        ControlCommand easyNotAligned = controller.decide(redOpen, openWorld, GameConfig.FIXED_TIME_STEP);
        assert !easyNotAligned.isFiring() && easyNotAligned.hasExplicitAimAngle()
                : "炮塔尚未对准敌人时简单 AI 应先转向而不提前开火";

        redOpen.setTurretAngle(Math.PI);
        ControlCommand easyAligned = controller.decide(redOpen, openWorld, GameConfig.FIXED_TIME_STEP);
        assert easyAligned.isFiring() : "炮塔对准且直线无遮挡时简单 AI 应开火";

        controller.setStrategy(new NormalAiStrategy(map));
        ControlCommand normalCmd = controller.decide(redOpen, openWorld, GameConfig.FIXED_TIME_STEP);
        assert normalCmd.isFiring() && normalCmd.hasExplicitAimAngle() : "普通 AI 在清晰视线且对准时应精准开火";

        // 2. 贴墙 3px 擦边测试：炮弹半径 5px 无法穿过，普通 AI 不得误判为可直射。
        // 中央墙位于 col=12 (x in [480, 520]), row=5..9 (y in [200, 400])；在 y=197 处距墙顶仅 3px (< BULLET_RADIUS=5)。
        GameWorld grazeWorld = new GameWorld();
        Tank blueGraze = new Tank("p1", Team.BLUE, Vector2D.of(340.0, 197.0));
        Tank redGraze = new Tank("ai-graze", Team.RED, Vector2D.of(640.0, 197.0));
        redGraze.setTurretAngle(Math.PI);
        grazeWorld.addTank(blueGraze);
        grazeWorld.addTank(redGraze);
        ControlCommand normalGraze = new NormalAiStrategy(map).computeCommand(
                redGraze, grazeWorld, GameConfig.FIXED_TIME_STEP
        );
        assert !normalGraze.isFiring() : "贴墙 3px 小于炮弹半径 5px，普通 AI 不应误判存在清晰直线视野";

        // 3. 中央竖墙阻挡直线视野：困难 AI 给出跳弹角，并用独立几何解析器校验反射弹道真实命中（<= 20px）。
        GameWorld blockedWorld = new GameWorld();
        Tank blueBehindWall = new Tank("p1", Team.BLUE, Vector2D.of(340.0, 260.0));
        Tank redBehindWall = new Tank("ai-hard", Team.RED, Vector2D.of(640.0, 260.0));
        blockedWorld.addTank(blueBehindWall);
        blockedWorld.addTank(redBehindWall);

        AiController hardController = AiController.forDifficulty(AiDifficulty.HARD, map);
        assert hardController.getStrategy() instanceof HardAiStrategy : "工厂方法应为 HARD 创建 HardAiStrategy";
        ControlCommand aimTurnCmd = hardController.decide(redBehindWall, blockedWorld, GameConfig.FIXED_TIME_STEP);
        assert aimTurnCmd.hasExplicitAimAngle() : "困难 AI 应输出有效跳弹瞄准角";
        double chosenAngle = aimTurnCmd.getAimAngleRadians();
        assert verifyAnalyticalOneBounceHit(map, redBehindWall.getPosition(), blueBehindWall.getPosition(), chosenAngle)
                : "独立解析几何验证失败：困难 AI 给出的跳弹角 " + Math.toDegrees(chosenAngle) + "° 无法真实命中目标";

        redBehindWall.setTurretAngle(chosenAngle);
        ControlCommand hardFireCmd = hardController.decide(redBehindWall, blockedWorld, GameConfig.FIXED_TIME_STEP);
        assert hardFireCmd.isFiring() : "炮塔对准有效跳弹角后困难 AI 应开火";

        // 4. Review 精确反例验证：(640, 260) vs (310, 230)，120° 按真实反射面 y=555 距目标 24.21px 实际打空，绝不能被误判命中。
        GameWorld counterexampleWorld = new GameWorld();
        Tank blueCounter = new Tank("p1", Team.BLUE, Vector2D.of(310.0, 230.0));
        Tank redCounter = new Tank("ai-ce", Team.RED, Vector2D.of(640.0, 260.0));
        counterexampleWorld.addTank(blueCounter);
        counterexampleWorld.addTank(redCounter);
        HardAiStrategy counterHard = new HardAiStrategy(map);
        ControlCommand ceAim = counterHard.computeCommand(redCounter, counterexampleWorld, GameConfig.FIXED_TIME_STEP);
        if (ceAim.hasExplicitAimAngle()) {
            double angle = ceAim.getAimAngleRadians();
            redCounter.setTurretAngle(angle);
            ControlCommand ceFire = counterHard.computeCommand(redCounter, counterexampleWorld, GameConfig.FIXED_TIME_STEP);
            if (ceFire.isFiring()) {
                assert Math.abs(Math.toDegrees(angle) - 120.0) > 1.0 : "反例中 120° 实际打空，不得被选为命中跳弹角";
                assert verifyAnalyticalOneBounceHit(map, redCounter.getPosition(), blueCounter.getPosition(), angle)
                        : "反例若开火则其跳弹角必须经独立解析几何确认真实命中（<= 20px）";
            }
        }

        // 5. 负向用例：用贯穿全场的隔墙将双方完全隔离，确认无任何 1 次反弹路径时困难 AI 绝不开火。
        List<String> sealedLines = new ArrayList<>(15);
        sealedLines.add("########################");
        for (int row = 1; row < 14; row++) {
            if (row == 7) {
                sealedLines.add("#.1........#.........2.#");
            } else {
                sealedLines.add("#..........#...........#");
            }
        }
        sealedLines.add("########################");
        ArenaMap sealedMap;
        try {
            sealedMap = TextMapLoader.parseLines("sealed_test", "完全隔断地图", sealedLines);
        } catch (MapParseException ex) {
            throw new AssertionError("构造隔断地图失败: " + ex.getMessage(), ex);
        }
        GameWorld sealedWorld = new GameWorld();
        Tank sealedBlue = new Tank("p1", Team.BLUE, sealedMap.getPlayerOneSpawn());
        Tank sealedRed = new Tank("ai-sealed", Team.RED, sealedMap.getPlayerTwoSpawn());
        sealedRed.setTurretAngle(Math.PI);
        sealedWorld.addTank(sealedBlue);
        sealedWorld.addTank(sealedRed);
        ControlCommand noBounceCmd = new HardAiStrategy(sealedMap).computeCommand(
                sealedRed, sealedWorld, GameConfig.FIXED_TIME_STEP
        );
        assert !noBounceCmd.isFiring() : "无有效 1 次反弹路径时困难 AI 不得开火";

        // 6. 校验 AiController 拦截非法时间步长。
        for (double invalidDt : new double[]{-0.1, Double.NaN, Double.POSITIVE_INFINITY}) {
            boolean caught = false;
            try {
                hardController.decide(redBehindWall, blockedWorld, invalidDt);
            } catch (IllegalArgumentException expected) {
                caught = true;
            }
            assert caught : "AiController 应拦截非法时间步长: " + invalidDt;
        }
    }

    /**
     * 复现并验证 Review 中提出的两类确定性死循环振荡反例已彻底根治：
     * 1. 04_twin_pillars 中 AI 在 (396, 176)、敌人在 (100, 300) 时稳定绕过柱体无两帧振荡；
     * 2. 03_fortress_core 中困难 AI 在 (485, 300)、敌人在 (100, 300) 时离开相邻 P 点净距区，不阻塞道具刷新。
     */
    private static void testAiNavigationAntiOscillationAndSupplyCooldown() {
        TextMapLoader loader = new TextMapLoader(resolveProjectMapsDirectory());

        // 反例 1：04_twin_pillars 柱体绕障测试（180px/s @ 60FPS 连续模拟 300 帧）。
        ArenaMap twinPillars = loader.loadOrDefault("04_twin_pillars");
        GameWorld pillarWorld = new GameWorld();
        Tank bluePillar = new Tank("p1", Team.BLUE, Vector2D.of(100.0, 300.0));
        Tank redPillar = new Tank("ai-pillar", Team.RED, Vector2D.of(396.0, 176.0));
        pillarWorld.addTank(bluePillar);
        pillarWorld.addTank(redPillar);

        NormalAiStrategy normalAi = new NormalAiStrategy(twinPillars);
        double dt = GameConfig.FIXED_TIME_STEP;
        for (int frame = 0; frame < 300; frame++) {
            ControlCommand cmd = normalAi.computeCommand(redPillar, pillarWorld, dt);
            Vector2D step = cmd.getMoveVector().scale(GameConfig.TANK_MOVE_SPEED * dt);
            redPillar.setPosition(redPillar.getPosition().add(step));
        }
        assert redPillar.getPosition().getX() < 300.0
                : "普通 AI 应通过网格 BFS 绕过左柱体并大幅接近敌方，当前位置: " + redPillar.getPosition();

        // 反例 2：03_fortress_core 困难 AI 位于两 P 点中间 (485, 300)，不得永久往返并堵死 PowerUpSpawner。
        ArenaMap fortress = loader.loadOrDefault("03_fortress_core");
        GameWorld fortressWorld = new GameWorld();
        Tank blueFortress = new Tank("p1", Team.BLUE, Vector2D.of(100.0, 300.0));
        Tank redFortress = new Tank("ai-hard-p", Team.RED, Vector2D.of(485.0, 300.0));
        fortressWorld.addTank(blueFortress);
        fortressWorld.addTank(redFortress);

        HardAiStrategy hardAi = new HardAiStrategy(fortress);
        PowerUpSpawner spawner = new PowerUpSpawner(fortress, 1.0, 2, new Random(1L));
        boolean spawnedAtLeastOnce = false;
        for (int frame = 0; frame < 180; frame++) {
            ControlCommand cmd = hardAi.computeCommand(redFortress, fortressWorld, dt);
            Vector2D step = cmd.getMoveVector().scale(GameConfig.TANK_MOVE_SPEED * dt);
            redFortress.setPosition(redFortress.getPosition().add(step));

            Optional<PowerUpSpawnRequest> req = spawner.update(
                    dt, 0, List.of(blueFortress.getPosition(), redFortress.getPosition())
            );
            if (req.isPresent()) {
                spawnedAtLeastOnce = true;
            }
        }
        assert redFortress.getPosition().getX() < 400.0
                : "困难 AI 巡查 P 点进入冷却后应立即转向敌方，而非在 (460,300)-(500,300) 往返，当前位置: "
                + redFortress.getPosition();
        assert spawnedAtLeastOnce : "困难 AI 离开 P 点净距区后，PowerUpSpawner 应能正常刷出道具";
    }

    /**
     * 独立于 AiTactics 的解析几何 1 次反弹验证器（基于精确射线-扩张 AABB 平面求交），
     * 验证给定发射角在真实反射面反射后，弹道距目标最小距离确实不超过 {@code TANK_RADIUS + BULLET_RADIUS}（20px）。
     *
     * @param map 战术地图
     * @param origin 发射起点
     * @param target 敌方目标坐标
     * @param angleRadians 待验证发射角（弧度）
     * @return 经真实 1 次墙面反射后命中目标返回 {@code true}
     */
    private static boolean verifyAnalyticalOneBounceHit(
            ArenaMap map,
            Vector2D origin,
            Vector2D target,
            double angleRadians
    ) {
        double r = GameConfig.BULLET_RADIUS;
        double hitRadius = GameConfig.TANK_RADIUS + GameConfig.BULLET_RADIUS;
        double dx = Math.cos(angleRadians);
        double dy = Math.sin(angleRadians);

        double[] firstHit = findNearestExpandedWallHit(map.getWallBounds(), origin.getX(), origin.getY(), dx, dy, r);
        if (firstHit == null) {
            return false;
        }
        double t1 = firstHit[0];
        int axis = (int) firstHit[1];
        double cx = origin.getX() + dx * t1;
        double cy = origin.getY() + dy * t1;

        double rdx = axis == 1 ? -dx : dx;
        double rdy = axis == 2 ? -dy : dy;

        // 计算反射后到第二次撞墙的最大自由飞行距离。
        double[] secondHit = findNearestExpandedWallHit(
                map.getWallBounds(), cx + rdx * 1e-4, cy + rdy * 1e-4, rdx, rdy, r
        );
        double maxSecondLeg = secondHit == null ? 920.0 - t1 : Math.min(secondHit[0], 920.0 - t1);
        if (maxSecondLeg <= 0.0) {
            return false;
        }

        double toTargetX = target.getX() - cx;
        double toTargetY = target.getY() - cy;
        double proj = Math.max(0.0, Math.min(maxSecondLeg, toTargetX * rdx + toTargetY * rdy));
        double closestX = cx + rdx * proj;
        double closestY = cy + rdy * proj;
        double missDistance = Math.hypot(target.getX() - closestX, target.getY() - closestY);
        return missDistance <= hitRadius;
    }

    /**
     * 使用解析 Slab 算法求射线与按炮弹半径扩张后的所有墙体 AABB 的最近交点。
     *
     * @param walls 地图墙体列表
     * @param ox 射线起点横坐标
     * @param oy 射线起点纵坐标
     * @param dx 射线单位方向 X
     * @param dy 射线单位方向 Y
     * @param radius 炮弹半径
     * @return {@code [tHit, axis]}（axis: 1=竖面, 2=横面），无交点返回 {@code null}
     */
    private static double[] findNearestExpandedWallHit(
            List<RectBounds> walls,
            double ox,
            double oy,
            double dx,
            double dy,
            double radius
    ) {
        double bestT = Double.POSITIVE_INFINITY;
        int bestAxis = 0;

        for (RectBounds wall : walls) {
            double minX = wall.getMinX() - radius;
            double maxX = wall.getMaxX() + radius;
            double minY = wall.getMinY() - radius;
            double maxY = wall.getMaxY() + radius;

            double tMinX;
            double tMaxX;
            if (Math.abs(dx) < 1e-12) {
                if (ox < minX || ox > maxX) {
                    continue;
                }
                tMinX = Double.NEGATIVE_INFINITY;
                tMaxX = Double.POSITIVE_INFINITY;
            } else {
                double tx1 = (minX - ox) / dx;
                double tx2 = (maxX - ox) / dx;
                tMinX = Math.min(tx1, tx2);
                tMaxX = Math.max(tx1, tx2);
            }

            double tMinY;
            double tMaxY;
            if (Math.abs(dy) < 1e-12) {
                if (oy < minY || oy > maxY) {
                    continue;
                }
                tMinY = Double.NEGATIVE_INFINITY;
                tMaxY = Double.POSITIVE_INFINITY;
            } else {
                double ty1 = (minY - oy) / dy;
                double ty2 = (maxY - oy) / dy;
                tMinY = Math.min(ty1, ty2);
                tMaxY = Math.max(ty1, ty2);
            }

            double tEnter = Math.max(tMinX, tMinY);
            double tExit = Math.min(tMaxX, tMaxY);
            if (tExit < 0.0 || tEnter > tExit || tEnter < 1e-6) {
                continue;
            }
            if (tEnter < bestT) {
                bestT = tEnter;
                bestAxis = tMinX > tMinY ? 1 : 2;
            }
        }
        return bestAxis == 0 ? null : new double[]{bestT, bestAxis};
    }

    /**
     * 构造一份最小合法的 24×15 基准地图行列表供异常用例篡改测试。
     *
     * @return 合法的 15 行地图文本
     */
    private static List<String> createValidBaseLines() {
        List<String> lines = new ArrayList<>(15);
        lines.add("########################");
        for (int row = 1; row < 14; row++) {
            if (row == 7) {
                lines.add("#.1..................2.#");
            } else {
                lines.add("#......................#");
            }
        }
        lines.add("########################");
        return lines;
    }

    /**
     * 断言解析给定非法地图行时必须抛出 {@link MapParseException}。
     *
     * @param mapId 测试地图标识
     * @param lines 待解析的非法地图行
     * @param failureMessage 断言失败时的提示信息
     */
    private static void assertParseFails(String mapId, List<String> lines, String failureMessage) {
        boolean thrown = false;
        try {
            TextMapLoader.parseLines(mapId, mapId, lines);
        } catch (MapParseException expected) {
            thrown = true;
        }
        assert thrown : failureMessage;
    }

    /**
     * 定位当前项目的 {@code resources/maps} 目录，兼容从仓库根目录或父目录启动测试。
     *
     * @return 解析得到的外部地图目录路径
     */
    private static Path resolveProjectMapsDirectory() {
        Path direct = TextMapLoader.DEFAULT_EXTERNAL_DIR;
        if (Files.isDirectory(direct)) {
            return direct;
        }
        Path nested = Path.of("Java-Course-Project", "resources", "maps");
        if (Files.isDirectory(nested)) {
            return nested;
        }
        return direct;
    }

    /**
     * 静默清理测试过程中创建的临时目录及文件。
     *
     * @param directory 待清理的临时目录
     */
    private static void deleteDirectoryQuietly(Path directory) {
        try (var stream = Files.walk(directory)) {
            List<Path> paths = stream.sorted((a, b) -> b.compareTo(a)).toList();
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        } catch (IOException ignored) {
            // 临时目录清理失败不影响测试断言结论。
        }
    }
}
