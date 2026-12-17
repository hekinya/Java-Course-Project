package com.tankarena.ui;

import com.tankarena.ai.AiController;
import com.tankarena.config.AiDifficulty;
import com.tankarena.config.GameConfig;
import com.tankarena.config.GameMode;
import com.tankarena.config.GameState;
import com.tankarena.config.Team;
import com.tankarena.controller.PlayerController;
import com.tankarena.engine.GameLoop;
import com.tankarena.engine.GameWorld;
import com.tankarena.engine.PhysicsEngine;
import com.tankarena.event.GameEvent;
import com.tankarena.event.GameEventBus;
import com.tankarena.event.GameEventType;
import com.tankarena.map.ArenaMap;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
import com.tankarena.match.MatchRule;
import com.tankarena.match.MatchSession;
import com.tankarena.match.PowerUpSpawnRequest;
import com.tankarena.match.PowerUpSpawner;
import com.tankarena.model.Bullet;
import com.tankarena.model.PowerUp;
import com.tankarena.model.Tank;
import com.tankarena.storage.ScoreRecord;
import com.tankarena.storage.ScoreRepository;
import com.tankarena.ui.overlay.PauseOverlayAction;
import com.tankarena.ui.overlay.PauseOverlayRenderer;
import com.tankarena.ui.overlay.PauseOverlayState;
import com.tankarena.ui.overlay.ResultOverlayAction;
import com.tankarena.ui.overlay.ResultOverlayRenderer;
import com.tankarena.ui.overlay.ResultOverlayState;
import com.tankarena.ui.render.ArenaRenderSnapshot;
import com.tankarena.ui.render.ArenaSceneRenderer;
import com.tankarena.ui.render.BulletVisualState;
import com.tankarena.ui.render.HudVisualState;
import com.tankarena.ui.render.PowerUpVisualState;
import com.tankarena.ui.render.TankVisualState;
import com.tankarena.ui.vfx.VisualEffectManager;

import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 实战战场画布组件，负责在 Swing EDT 上统筹 60FPS 固定步长主循环、键盘输入桥接、
 * 物理模拟、道具刷新、三局两胜对局状态机、粒子特效渲染、暂停/结算浮层交互与战绩存档。
 */
public final class ArenaCanvas extends JPanel {

    /**
     * 战场画布对外发出的界面导航回调接口。
     */
    public interface ArenaNavigationListener {

        /**
         * 请求返回主菜单界面。
         */
        void onReturnToMenu();

        /**
         * 请求从暂停界面临时打开操作与规则手册。
         */
        void onOpenControlsFromPause();

        /**
         * 请求跳转到战绩排行榜界面。
         */
        void onOpenLeaderboard();
    }

    /** 序列化版本号。 */
    private static final long serialVersionUID = 1L;

    /** 画布底色。 */
    private static final Color BACKGROUND_COLOR = new Color(0x0D131A);

    /** Swing 定时器周期（毫秒，约 60FPS）。 */
    private static final int TIMER_DELAY_MILLIS = 16;

    /** 纳秒转秒除数。 */
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    /** 战绩记录时间戳格式。 */
    private static final DateTimeFormatter SCORE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 暂停覆盖层操作项数组。 */
    private static final PauseOverlayAction[] PAUSE_ACTIONS = PauseOverlayAction.values();

    /** 结算覆盖层操作项数组。 */
    private static final ResultOverlayAction[] RESULT_ACTIONS = ResultOverlayAction.values();

    /** 本地战绩仓库。 */
    private final ScoreRepository scoreRepository;

    /** 导航回调监听器。 */
    private final ArenaNavigationListener navigationListener;

    /** 物理引擎实例。 */
    private final PhysicsEngine physicsEngine = new PhysicsEngine();

    /** 场景分层渲染器。 */
    private final ArenaSceneRenderer sceneRenderer = new ArenaSceneRenderer();

    /** 暂停覆盖层渲染器。 */
    private final PauseOverlayRenderer pauseOverlayRenderer = new PauseOverlayRenderer();

    /** 结算覆盖层渲染器。 */
    private final ResultOverlayRenderer resultOverlayRenderer = new ResultOverlayRenderer();

    /** 固定步长累积器主循环。 */
    private final GameLoop gameLoop;

    /** 驱动主循环的 Swing 定时器。 */
    private final Timer frameTimer;

    /** 键盘输入桥接器。 */
    private final KeyboardInputBridge inputBridge = new KeyboardInputBridge();

    /** AI 坦克编号到难度的映射表（供渲染层绘制 AI 难度环）。 */
    private final Map<String, AiDifficulty> aiDifficultyByTankId = new HashMap<>();

    /** 当前对局的领域事件总线。 */
    private GameEventBus eventBus;

    /** 当前战场世界容器。 */
    private GameWorld world;

    /** 当前对局状态机。 */
    private MatchSession matchSession;

    /** 当前道具刷新调度器。 */
    private PowerUpSpawner powerUpSpawner;

    /** 当前矢量视觉特效管理器。 */
    private VisualEffectManager visualEffects = new VisualEffectManager();

    /** 玩家一控制器。 */
    private PlayerController playerOneController;

    /** 玩家二控制器（仅双人同屏模式非空）。 */
    private PlayerController playerTwoController;

    /** 蓝方累计命中敌方次数。 */
    private int blueHits;

    /** 红方累计命中敌方次数。 */
    private int redHits;

    /** 本场对局战绩是否已持久化。 */
    private boolean scoreSaved;

    /** 暂停菜单当前选中索引。 */
    private int pauseSelectedIndex;

    /** 结算菜单当前选中索引。 */
    private int resultSelectedIndex;

    /** 累计动画时间（秒）。 */
    private double animationTime;

    /** 上一次定时器触发时间戳（纳秒）。 */
    private long lastTickNanos;

    /** 上一次观察到的对局状态，用于检测状态跳转并重置浮层选中项。 */
    private GameState observedState = GameState.MENU;

    /**
     * 创建战场实战画布并初始化键鼠监听、失焦保护与 60FPS 定时器。
     *
     * @param scoreRepository 战绩持久化仓库，不能为空
     * @param navigationListener 导航回调监听器，不能为空
     * @throws NullPointerException 如果任一参数为 {@code null}
     */
    public ArenaCanvas(ScoreRepository scoreRepository, ArenaNavigationListener navigationListener) {
        this.scoreRepository = Objects.requireNonNull(scoreRepository, "战绩仓库不能为空");
        this.navigationListener = Objects.requireNonNull(navigationListener, "导航监听器不能为空");
        this.gameLoop = new GameLoop(this::stepFixedSimulation, this::repaint);

        setPreferredSize(new Dimension(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT));
        setBackground(BACKGROUND_COLOR);
        setOpaque(true);
        setFocusable(true);
        setDoubleBuffered(true);
        setFocusTraversalKeysEnabled(false);

        installInputListeners();
        this.frameTimer = new Timer(TIMER_DELAY_MILLIS, this::onFrameTimerTick);
        this.frameTimer.setCoalesce(true);
    }

    /**
     * 启动一场全新的三局两胜对局，重置实体、计分、特效并启动 60FPS 循环。
     *
     * @param rule 对局规则配置，不能为空
     * @param map 本场使用的战术地图，不能为空
     * @throws NullPointerException 如果规则或地图为 {@code null}
     */
    public void startMatch(MatchRule rule, ArenaMap map) {
        Objects.requireNonNull(rule, "对局规则不能为空");
        Objects.requireNonNull(map, "战术地图不能为空");
        frameTimer.stop();

        this.eventBus = new GameEventBus();
        this.world = new GameWorld(eventBus);
        this.world.addWallsFromBounds(map.getWallBounds());
        this.matchSession = new MatchSession(rule, map, eventBus);
        this.powerUpSpawner = new PowerUpSpawner(
                map,
                rule.getPowerUpSpawnIntervalSeconds(),
                rule.getMaxActivePowerUps()
        );

        this.blueHits = 0;
        this.redHits = 0;
        this.scoreSaved = false;
        this.pauseSelectedIndex = 0;
        this.resultSelectedIndex = 0;
        this.animationTime = 0.0;
        this.observedState = GameState.MENU;

        this.eventBus.subscribe(GameEventType.TANK_HIT, this::onTankHitEvent);
        this.matchSession.startMatch();
        spawnRoundEntities();
        this.gameLoop.resume();
        this.gameLoop.resetAccumulator();
        this.lastTickNanos = System.nanoTime();
        this.observedState = matchSession.getState();

        frameTimer.start();
        requestFocusInWindow();
        repaint();
    }

    /**
     * 停止当前对局的渲染定时器并清空按键缓存。
     */
    public void stopMatch() {
        frameTimer.stop();
        inputBridge.clearAll();
        if (playerOneController != null) {
            playerOneController.resetInput();
        }
        if (playerTwoController != null) {
            playerTwoController.resetInput();
        }
    }

    /**
     * 从操作手册返回暂停中的战场时恢复焦点并保持暂停覆盖层可见。
     */
    public void resumeFromManual() {
        inputBridge.clearAll();
        lastTickNanos = System.nanoTime();
        if (matchSession != null && !frameTimer.isRunning()) {
            frameTimer.start();
        }
        requestFocusInWindow();
        repaint();
    }

    /**
     * 获取当前对局状态机的状态；尚未开局时返回 {@link GameState#MENU}。
     *
     * @return 当前游戏状态
     */
    public GameState getCurrentState() {
        return matchSession == null ? GameState.MENU : matchSession.getState();
    }

    /**
     * 获取当前战场使用的键盘输入桥接器（便于集成测试验证键位映射）。
     *
     * @return 键盘输入桥接器
     */
    public KeyboardInputBridge getInputBridge() {
        return inputBridge;
    }

    /**
     * 推进一段流逝时间的模拟（供 Swing 定时器与无头单元测试共同调用）。
     *
     * @param elapsedSeconds 流逝时间（秒），非正数或非有限值将被忽略
     */
    public void stepSimulation(double elapsedSeconds) {
        if (!Double.isFinite(elapsedSeconds) || elapsedSeconds <= 0.0) {
            return;
        }
        gameLoop.advance(elapsedSeconds);
    }

    /**
     * 根据当前战场世界与对局会话构建不可变的视觉渲染快照。
     *
     * @return 本帧渲染快照
     */
    public ArenaRenderSnapshot buildRenderSnapshot() {
        List<RectBounds> walls = world == null ? List.of() : world.getWallBounds();
        List<TankVisualState> tankStates = new ArrayList<>();
        List<BulletVisualState> bulletStates = new ArrayList<>();
        List<PowerUpVisualState> powerUpStates = new ArrayList<>();

        int blueHealth = 0;
        int blueMaxHealth = 0;
        int blueShield = 0;
        int redHealth = 0;
        int redMaxHealth = 0;
        int redShield = 0;

        if (world != null) {
            for (Tank tank : world.getTanks()) {
                if (tank.getTeam() == Team.BLUE) {
                    blueHealth += tank.getHealth();
                    blueMaxHealth += tank.getMaxHealth();
                    blueShield += tank.getShieldCharges();
                } else {
                    redHealth += tank.getHealth();
                    redMaxHealth += tank.getMaxHealth();
                    redShield += tank.getShieldCharges();
                }
                tankStates.add(new TankVisualState(
                        tank.getId(),
                        tank.getTeam(),
                        tank.getPosition(),
                        tank.getHullAngle(),
                        tank.getTurretAngle(),
                        tank.getHealth(),
                        tank.getMaxHealth(),
                        tank.getShieldCharges(),
                        tank.hasSpeedBoost(),
                        tank.getTripleShotAmmo(),
                        tank.getRecoilOffset(),
                        tank.getHitFlashProgress(),
                        tank.getTreadPhase(),
                        aiDifficultyByTankId.get(tank.getId()),
                        tank.isActive()
                ));
            }
            for (Bullet bullet : world.getBullets()) {
                if (!bullet.isActive()) {
                    continue;
                }
                bulletStates.add(new BulletVisualState(
                        bullet.getId(),
                        bullet.getTeam(),
                        bullet.getPosition(),
                        bullet.getVelocity(),
                        bullet.getTrailPoints(),
                        bullet.getRemainingBounces()
                ));
            }
            for (PowerUp powerUp : world.getPowerUps()) {
                if (!powerUp.isActive()) {
                    continue;
                }
                powerUpStates.add(new PowerUpVisualState(
                        powerUp.getId(),
                        powerUp.getType(),
                        powerUp.getPosition(),
                        powerUp.getPulsePhase()
                ));
            }
        }

        String modeName = matchSession == null ? "准备就绪" : matchSession.getRule().getGameMode().getDisplayName();
        String roundLabel = matchSession == null ? "R1" : "ROUND " + matchSession.getRoundNumber();
        int blueWins = matchSession == null ? 0 : matchSession.getBlueWins();
        int redWins = matchSession == null ? 0 : matchSession.getRedWins();
        double elapsed = matchSession == null ? 0.0 : matchSession.getRoundElapsedSeconds();
        GameState state = getCurrentState();
        String statusBanner = buildStatusBanner(state);

        HudVisualState hud = new HudVisualState(
                modeName,
                roundLabel,
                blueHealth,
                Math.max(1, blueMaxHealth),
                blueShield,
                blueWins,
                redHealth,
                Math.max(1, redMaxHealth),
                redShield,
                redWins,
                elapsed,
                statusBanner,
                state == GameState.PAUSED
        );

        return new ArenaRenderSnapshot(walls, tankStates, bulletStates, powerUpStates, hud, animationTime);
    }

    /**
     * 将当前战场画面与覆盖层直接绘制到逻辑尺寸 {@code 960 × 648} 的图形上下文中（支持离屏测试）。
     *
     * @param graphics 目标图形上下文，不能为空
     * @throws NullPointerException 如果图形上下文为 {@code null}
     */
    public void renderScene(Graphics2D graphics) {
        Objects.requireNonNull(graphics, "图形上下文不能为空");
        ArenaRenderSnapshot snapshot = buildRenderSnapshot();
        sceneRenderer.render(graphics, snapshot, visualEffects);

        GameState state = getCurrentState();
        if (state == GameState.PAUSED && matchSession != null) {
            PauseOverlayState pauseState = new PauseOverlayState(
                    matchSession.getRule().getGameMode().getDisplayName(),
                    matchSession.getMap().getDisplayName(),
                    "ROUND " + matchSession.getRoundNumber(),
                    matchSession.getBlueWins(),
                    matchSession.getRedWins(),
                    matchSession.getMatchElapsedSeconds(),
                    pauseSelectedIndex
            );
            pauseOverlayRenderer.render(graphics, pauseState, animationTime);
        } else if ((state == GameState.ROUND_OVER || state == GameState.MATCH_OVER) && matchSession != null) {
            boolean matchOver = state == GameState.MATCH_OVER;
            Team winner = matchOver ? matchSession.getMatchWinner() : matchSession.getLastRoundWinner();
            String headline = buildResultHeadline(matchOver, winner);
            String subtitle = matchOver
                    ? "三局两胜终局战报 · 战绩已自动存档"
                    : "按 ENTER 进入下一回合 · 比分 " + matchSession.getBlueWins() + " : " + matchSession.getRedWins();
            ResultOverlayState resultState = new ResultOverlayState(
                    matchOver,
                    winner,
                    matchSession.getBlueWins(),
                    matchSession.getRedWins(),
                    matchSession.getRule().getGameMode().getDisplayName(),
                    matchSession.getMap().getDisplayName(),
                    matchOver ? matchSession.getMatchElapsedSeconds() : matchSession.getRoundElapsedSeconds(),
                    blueHits,
                    redHits,
                    headline,
                    subtitle,
                    resultSelectedIndex
            );
            resultOverlayRenderer.render(graphics, resultState, animationTime);
        }
    }

    /**
     * Swing 面板重绘入口：将逻辑画布按当前面板尺寸等比绘制。
     *
     * @param graphics Swing 绘图上下文
     */
    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g2d = (Graphics2D) graphics.create();
        try {
            double scaleX = getWidth() / (double) GameConfig.WINDOW_WIDTH;
            double scaleY = getHeight() / (double) GameConfig.WINDOW_HEIGHT;
            g2d.scale(scaleX, scaleY);
            renderScene(g2d);
        } finally {
            g2d.dispose();
        }
    }

    /**
     * 注册键盘、鼠标与焦点事件监听器。
     */
    private void installInputListeners() {
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent event) {
                handleKeyPressed(event);
            }

            @Override
            public void keyReleased(KeyEvent event) {
                inputBridge.handleKeyReleased(event);
            }
        });

        MouseAdapter mouseAdapter = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                handleMouseMove(event.getX(), event.getY());
            }

            @Override
            public void mousePressed(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1) {
                    handleMouseClick(event.getX(), event.getY());
                }
            }
        };
        addMouseListener(mouseAdapter);
        addMouseMotionListener(mouseAdapter);

        addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent event) {
                inputBridge.clearAll();
                if (playerOneController != null) {
                    playerOneController.resetInput();
                }
                if (playerTwoController != null) {
                    playerTwoController.resetInput();
                }
                if (matchSession != null && matchSession.getState() == GameState.PLAYING) {
                    matchSession.pause();
                    pauseSelectedIndex = 0;
                    observedState = GameState.PAUSED;
                    repaint();
                }
            }
        });
    }

    /**
     * 定时回调：计算真实帧间隔并注入固定步长主循环。
     *
     * @param event Swing 定时器事件
     */
    private void onFrameTimerTick(ActionEvent event) {
        long now = System.nanoTime();
        double elapsed = Math.max(0.0, (now - lastTickNanos) / NANOS_PER_SECOND);
        lastTickNanos = now;
        stepSimulation(elapsed);
    }

    /**
     * 固定步长逻辑更新回调（每步严格为 {@link GameConfig#FIXED_TIME_STEP}）。
     *
     * @param dt 固定时间步长（秒）
     */
    private void stepFixedSimulation(double dt) {
        animationTime += dt;
        visualEffects.update(dt);

        if (matchSession == null || world == null) {
            return;
        }

        GameState state = matchSession.getState();
        if (state == GameState.PLAYING) {
            inputBridge.syncControllers(playerOneController, playerTwoController);
            physicsEngine.step(world, dt);
            updatePowerUpSpawner(dt);
            matchSession.tick(dt);
            matchSession.evaluateRoundOutcome(world.getTanks());
        }

        GameState updatedState = matchSession.getState();
        if (updatedState == GameState.MATCH_OVER) {
            saveScoreIfNeeded();
        }
        if (updatedState != observedState) {
            if (updatedState == GameState.PAUSED) {
                pauseSelectedIndex = 0;
            } else if (updatedState == GameState.ROUND_OVER || updatedState == GameState.MATCH_OVER) {
                resultSelectedIndex = 0;
            }
            observedState = updatedState;
        }
    }

    /**
     * 为当前回合重新生成双方坦克、重置道具调度器与视觉特效管理器。
     */
    private void spawnRoundEntities() {
        MatchRule rule = matchSession.getRule();
        ArenaMap map = matchSession.getMap();

        world.clearDynamicEntities();
        if (world.getWallBounds().isEmpty()) {
            world.addWallsFromBounds(map.getWallBounds());
        }
        powerUpSpawner.reset();
        if (visualEffects != null) {
            eventBus.unsubscribe(visualEffects);
        }
        visualEffects = new VisualEffectManager();
        eventBus.subscribe(visualEffects);

        inputBridge.clearAll();
        aiDifficultyByTankId.clear();

        playerOneController = new PlayerController();
        world.addTank(new Tank("P1", Team.BLUE, map.getPlayerOneSpawn(), playerOneController));

        if (rule.getGameMode() == GameMode.PVP_LOCAL) {
            playerTwoController = new PlayerController();
            world.addTank(new Tank("P2", Team.RED, map.getPlayerTwoSpawn(), playerTwoController));
        } else {
            playerTwoController = null;
            AiDifficulty difficulty = rule.getAiDifficulty();
            Tank primaryAi = new Tank(
                    "AI-1",
                    Team.RED,
                    map.getPlayerTwoSpawn(),
                    AiController.forDifficulty(difficulty, map)
            );
            aiDifficultyByTankId.put(primaryAi.getId(), difficulty);
            world.addTank(primaryAi);

            if (rule.getGameMode() == GameMode.PVE_ONE_VS_MANY) {
                List<Vector2D> extraSpawns = map.getExtraEnemySpawns();
                int count = Math.min(rule.getExtraEnemyCount(), extraSpawns.size());
                for (int i = 0; i < count; i++) {
                    Tank extraAi = new Tank(
                            "AI-" + (i + 2),
                            Team.RED,
                            extraSpawns.get(i),
                            AiController.forDifficulty(difficulty, map)
                    );
                    aiDifficultyByTankId.put(extraAi.getId(), difficulty);
                    world.addTank(extraAi);
                }
            }
        }
    }

    /**
     * 推进道具刷新计时并在满足条件时向战场投放多态道具。
     *
     * @param dt 固定步长（秒）
     */
    private void updatePowerUpSpawner(double dt) {
        int activePowerUpCount = 0;
        List<Vector2D> occupiedPositions = new ArrayList<>();
        for (PowerUp powerUp : world.getPowerUps()) {
            if (powerUp.isActive()) {
                activePowerUpCount++;
                occupiedPositions.add(powerUp.getPosition());
            }
        }
        for (Tank tank : world.getTanks()) {
            if (tank.isActive()) {
                occupiedPositions.add(tank.getPosition());
            }
        }
        Optional<PowerUpSpawnRequest> request = powerUpSpawner.update(dt, activePowerUpCount, occupiedPositions);
        if (request.isPresent()) {
            PowerUpSpawnRequest spawn = request.get();
            world.spawnPowerUp(spawn.getType(), spawn.getPosition());
        }
    }

    /**
     * 监听受击事件并累计双方命中敌方次数（事件中阵营为受击方，故归功于对立阵营）。
     *
     * @param event 坦克受击领域事件
     */
    private void onTankHitEvent(GameEvent event) {
        if (event == null || event.getTeam() == null) {
            return;
        }
        if (event.getTeam() == Team.RED) {
            blueHits++;
        } else {
            redHits++;
        }
    }

    /**
     * 在整场三局两胜结束后自动保存一次战绩至本地仓库。
     */
    private void saveScoreIfNeeded() {
        if (scoreSaved || matchSession == null || matchSession.getMatchWinner() == null) {
            return;
        }
        MatchRule rule = matchSession.getRule();
        boolean isLocalPvp = rule.getGameMode() == GameMode.PVP_LOCAL;
        String playerName = isLocalPvp ? "P1 vs P2" : "P1";
        AiDifficulty difficulty = isLocalPvp ? null : rule.getAiDifficulty();
        String recordedAt = LocalDateTime.now().format(SCORE_TIME_FORMATTER);

        ScoreRecord record = new ScoreRecord(
                playerName,
                rule.getGameMode(),
                difficulty,
                matchSession.getMap().getDisplayName(),
                matchSession.getMatchWinner(),
                matchSession.getBlueWins(),
                matchSession.getRedWins(),
                matchSession.getMatchElapsedSeconds(),
                recordedAt
        );
        scoreRepository.save(record);
        scoreSaved = true;
    }

    /**
     * 处理键盘按下事件：战斗态转发至输入桥接器，暂停与结算态驱动覆盖层导航。
     *
     * @param event Swing 键盘事件
     */
    private void handleKeyPressed(KeyEvent event) {
        int keyCode = event.getKeyCode();
        GameState state = getCurrentState();

        if (keyCode == KeyEvent.VK_P || keyCode == KeyEvent.VK_ESCAPE) {
            if (state == GameState.PLAYING && matchSession != null) {
                inputBridge.clearAll();
                matchSession.pause();
                pauseSelectedIndex = 0;
                observedState = GameState.PAUSED;
                repaint();
                return;
            }
            if (state == GameState.PAUSED && matchSession != null) {
                matchSession.resume();
                observedState = GameState.PLAYING;
                lastTickNanos = System.nanoTime();
                repaint();
                return;
            }
        }

        if (state == GameState.PAUSED) {
            if (keyCode == KeyEvent.VK_W || keyCode == KeyEvent.VK_UP) {
                pauseSelectedIndex = (pauseSelectedIndex - 1 + PAUSE_ACTIONS.length) % PAUSE_ACTIONS.length;
                repaint();
            } else if (keyCode == KeyEvent.VK_S || keyCode == KeyEvent.VK_DOWN) {
                pauseSelectedIndex = (pauseSelectedIndex + 1) % PAUSE_ACTIONS.length;
                repaint();
            } else if (keyCode == KeyEvent.VK_ENTER || keyCode == KeyEvent.VK_SPACE) {
                executePauseAction(PAUSE_ACTIONS[pauseSelectedIndex]);
            }
            return;
        }

        if (state == GameState.ROUND_OVER || state == GameState.MATCH_OVER) {
            if (keyCode == KeyEvent.VK_A || keyCode == KeyEvent.VK_LEFT
                    || keyCode == KeyEvent.VK_W || keyCode == KeyEvent.VK_UP) {
                resultSelectedIndex = (resultSelectedIndex - 1 + RESULT_ACTIONS.length) % RESULT_ACTIONS.length;
                repaint();
            } else if (keyCode == KeyEvent.VK_D || keyCode == KeyEvent.VK_RIGHT
                    || keyCode == KeyEvent.VK_S || keyCode == KeyEvent.VK_DOWN) {
                resultSelectedIndex = (resultSelectedIndex + 1) % RESULT_ACTIONS.length;
                repaint();
            } else if (keyCode == KeyEvent.VK_ENTER || keyCode == KeyEvent.VK_SPACE) {
                executeResultAction(RESULT_ACTIONS[resultSelectedIndex]);
            }
            return;
        }

        if (state == GameState.PLAYING) {
            inputBridge.handleKeyPressed(event);
        }
    }

    /**
     * 处理鼠标悬停事件，同步高亮暂停或结算覆盖层中的对应选项。
     *
     * @param panelX 面板像素横坐标
     * @param panelY 面板像素纵坐标
     */
    private void handleMouseMove(int panelX, int panelY) {
        int logicalX = toLogicalX(panelX);
        int logicalY = toLogicalY(panelY);
        GameState state = getCurrentState();

        if (state == GameState.PAUSED) {
            PauseOverlayAction hovered = pauseOverlayRenderer.hitTest(logicalX, logicalY);
            if (hovered != null && hovered.ordinal() != pauseSelectedIndex) {
                pauseSelectedIndex = hovered.ordinal();
                repaint();
            }
        } else if (state == GameState.ROUND_OVER || state == GameState.MATCH_OVER) {
            ResultOverlayAction hovered = resultOverlayRenderer.hitTest(logicalX, logicalY);
            if (hovered != null && hovered.ordinal() != resultSelectedIndex) {
                resultSelectedIndex = hovered.ordinal();
                repaint();
            }
        }
    }

    /**
     * 处理鼠标左键点击事件，触发命中的暂停或结算覆盖层操作。
     *
     * @param panelX 面板像素横坐标
     * @param panelY 面板像素纵坐标
     */
    private void handleMouseClick(int panelX, int panelY) {
        int logicalX = toLogicalX(panelX);
        int logicalY = toLogicalY(panelY);
        GameState state = getCurrentState();

        if (state == GameState.PAUSED) {
            PauseOverlayAction action = pauseOverlayRenderer.hitTest(logicalX, logicalY);
            if (action != null) {
                executePauseAction(action);
            }
        } else if (state == GameState.ROUND_OVER || state == GameState.MATCH_OVER) {
            ResultOverlayAction action = resultOverlayRenderer.hitTest(logicalX, logicalY);
            if (action != null) {
                executeResultAction(action);
            }
        }
    }

    /**
     * 执行暂停菜单选中的操作。
     *
     * @param action 暂停操作枚举
     */
    private void executePauseAction(PauseOverlayAction action) {
        if (matchSession == null) {
            return;
        }
        switch (action) {
            case RESUME -> {
                matchSession.resume();
                observedState = GameState.PLAYING;
                lastTickNanos = System.nanoTime();
                repaint();
            }
            case RESTART_ROUND -> {
                spawnRoundEntities();
                matchSession.resume();
                observedState = GameState.PLAYING;
                lastTickNanos = System.nanoTime();
                repaint();
            }
            case CONTROLS -> navigationListener.onOpenControlsFromPause();
            case RETURN_TO_MENU -> {
                stopMatch();
                matchSession.returnToMenu();
                navigationListener.onReturnToMenu();
            }
        }
    }

    /**
     * 执行回合结算或整场结算覆盖层中的操作。
     *
     * @param action 结算操作枚举
     */
    private void executeResultAction(ResultOverlayAction action) {
        if (matchSession == null) {
            return;
        }
        switch (action) {
            case PRIMARY_CONTINUE -> {
                if (matchSession.getState() == GameState.ROUND_OVER) {
                    matchSession.startNextRound();
                    spawnRoundEntities();
                    observedState = GameState.PLAYING;
                    lastTickNanos = System.nanoTime();
                    repaint();
                } else {
                    startMatch(matchSession.getRule(), matchSession.getMap());
                }
            }
            case LEADERBOARD -> {
                stopMatch();
                matchSession.returnToMenu();
                navigationListener.onOpenLeaderboard();
            }
            case RETURN_TO_MENU -> {
                stopMatch();
                matchSession.returnToMenu();
                navigationListener.onReturnToMenu();
            }
        }
    }

    /**
     * 生成底部 HUD 状态提示横幅文案。
     *
     * @param state 当前游戏状态
     * @return 状态提示文案
     */
    private String buildStatusBanner(GameState state) {
        return switch (state) {
            case PLAYING -> "P / ESC 暂停";
            case PAUSED -> "已暂停";
            case ROUND_OVER -> "回合结束";
            case MATCH_OVER -> "终局结算";
            case MENU -> "";
        };
    }

    /**
     * 生成回合或终局结算主标题。
     *
     * @param matchOver 是否整场结束
     * @param winner 胜方阵营（平局时为 {@code null}）
     * @return 结算主标题
     */
    private String buildResultHeadline(boolean matchOver, Team winner) {
        if (winner == null) {
            return matchOver ? "势均力敌" : "本回合平局";
        }
        if (matchOver) {
            return winner == Team.BLUE ? "蓝方夺得总胜利" : "红方夺得总胜利";
        }
        return winner == Team.BLUE ? "蓝方赢下本回合" : "红方赢下本回合";
    }

    /**
     * 将面板横坐标映射至逻辑画布横坐标（0 到 960）。
     *
     * @param panelX 面板横坐标
     * @return 逻辑画布横坐标
     */
    private int toLogicalX(int panelX) {
        int width = Math.max(1, getWidth());
        return (int) Math.round(panelX * (double) GameConfig.WINDOW_WIDTH / width);
    }

    /**
     * 将面板纵坐标映射至逻辑画布纵坐标（0 到 648）。
     *
     * @param panelY 面板纵坐标
     * @return 逻辑画布纵坐标
     */
    private int toLogicalY(int panelY) {
        int height = Math.max(1, getHeight());
        return (int) Math.round(panelY * (double) GameConfig.WINDOW_HEIGHT / height);
    }
}
