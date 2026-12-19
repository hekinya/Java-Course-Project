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
import com.tankarena.match.MatchRule;
import com.tankarena.match.MatchSession;
import com.tankarena.match.PowerUpSpawnRequest;
import com.tankarena.match.PowerUpSpawner;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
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
import com.tankarena.ui.theme.ArenaTheme;
import com.tankarena.ui.vfx.VisualEffectManager;

import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Swing 战斗画布，在事件分发线程上协调对局更新、键盘输入和 Java2D 渲染。
 * 负责显示暂停与结算菜单，并调度道具刷新和保存战绩。
 */
public final class ArenaCanvas extends JPanel {

    /** 序列化版本号。 */
    private static final long serialVersionUID = 1L;

    /** 界面刷新定时器间隔（毫秒），由固定步长调度器决定真正执行的逻辑步数。 */
    private static final int FRAME_TIMER_DELAY_MS = 16;

    /** 动画与特效单帧允许推进的最大真实时间（秒），避免窗口卡顿后动画跳变。 */
    private static final double MAX_FRAME_SECONDS = 0.1;

    /** 写入本地排行榜的默认玩家名称。 */
    private static final String PLAYER_NAME = "玩家";

    /** 战绩记录时间的显示格式。 */
    private static final DateTimeFormatter RECORD_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 本场对局规则配置。 */
    private final MatchRule rule;

    /** 本场对战使用的战术地图。 */
    private final ArenaMap map;

    /** 本地战绩仓库，用于整场结束时持久化战绩。 */
    private final ScoreRepository scoreRepository;

    /** 本场对局共享的领域事件总线。 */
    private final GameEventBus eventBus;

    /** 事件驱动的矢量特效管理器。 */
    private final VisualEffectManager effects;

    /** 战场分层 Java2D 场景渲染器。 */
    private final ArenaSceneRenderer sceneRenderer;

    /** 暂停覆盖层渲染器。 */
    private final PauseOverlayRenderer pauseOverlayRenderer;

    /** 结算覆盖层渲染器。 */
    private final ResultOverlayRenderer resultOverlayRenderer;

    /** 三局两胜对局流程状态机。 */
    private final MatchSession session;

    /** 道具定时刷新调度器。 */
    private final PowerUpSpawner powerUpSpawner;

    /** 固定步长主循环调度器。 */
    private final GameLoop gameLoop;

    /** 驱动逻辑更新与界面重绘的 Swing 定时器。 */
    private final Timer frameTimer;

    /** 键盘事件到 PlayerController 输入快照的翻译器。 */
    private final KeyboardInput keyboardInput;

    /** 当前尚未松开的暂停和确认键，用于过滤系统重复派发的按键事件。 */
    private final Set<Integer> heldActionKeys = new HashSet<>();

    /** 主窗口导航监听器，可为 {@code null}。 */
    private BattleNavigationListener navigationListener;

    /** 当前战场世界容器。 */
    private GameWorld world;

    /** 当前战场物理引擎。 */
    private PhysicsEngine physics;

    /** 玩家 1 控制器。 */
    private PlayerController playerOneController;

    /** 玩家 2 控制器，仅本地双人模式创建，其余模式为 {@code null}。 */
    private PlayerController playerTwoController;

    /** 上一帧观察到的对局状态，用于检测回合/整场结束迁移。 */
    private GameState previousState;

    /** 暂停菜单当前选项索引。 */
    private int pauseSelectionIndex;

    /** 结算菜单当前选项索引。 */
    private int resultSelectionIndex;

    /** 道具编号自增序号。 */
    private int powerUpSequence;

    /** 本场蓝方被命中次数。 */
    private int blueHits;

    /** 本场红方被命中次数。 */
    private int redHits;

    /** 本场战绩是否已经保存，避免重复写入。 */
    private boolean scoreSaved;

    /** 是否已开始过对局，用于面板重新加入窗口时恢复刷新定时器。 */
    private boolean started;

    /** 连续动画时间（秒），用于道具悬浮相位与覆盖层动画。 */
    private double animationTimeSeconds;

    /** 上一帧系统纳秒时间戳，首帧为 0。 */
    private long lastFrameNanos;

    /**
     * 创建战斗画面并完成事件总线、渲染器与定时器初始化。
     *
     * @param rule 对局规则，不能为空
     * @param map 战术地图，不能为空
     * @param scoreRepository 战绩仓库，不能为空
     * @throws NullPointerException 如果任一参数为 {@code null}
     */
    public ArenaCanvas(MatchRule rule, ArenaMap map, ScoreRepository scoreRepository) {
        this.rule = Objects.requireNonNull(rule, "对局规则不能为空");
        this.map = Objects.requireNonNull(map, "战术地图不能为空");
        this.scoreRepository = Objects.requireNonNull(scoreRepository, "战绩仓库不能为空");

        setPreferredSize(new Dimension(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT));
        setFocusable(true);
        setBackground(ArenaTheme.ARENA_BACKGROUND);

        this.eventBus = new GameEventBus();
        this.effects = new VisualEffectManager();
        this.eventBus.subscribe(effects);
        this.eventBus.subscribe(GameEventType.TANK_HIT, this::recordHit);

        this.sceneRenderer = new ArenaSceneRenderer();
        this.pauseOverlayRenderer = new PauseOverlayRenderer();
        this.resultOverlayRenderer = new ResultOverlayRenderer();
        this.session = new MatchSession(rule, map, eventBus);
        this.powerUpSpawner = new PowerUpSpawner(
                map, rule.getPowerUpSpawnIntervalSeconds(), rule.getMaxActivePowerUps());
        this.gameLoop = new GameLoop();
        this.keyboardInput = new KeyboardInput();

        this.frameTimer = new Timer(FRAME_TIMER_DELAY_MS, event -> onFrame());
        this.frameTimer.setCoalesce(true);

        addKeyListener(new CanvasKeyHandler());
        addMouseListener(new CanvasMouseHandler());
        addFocusListener(new FocusAdapter() {
            /**
             * 失去键盘焦点时清空输入，防止按住方向键切出窗口后按键粘连。
             *
             * @param event 焦点事件
             */
            @Override
            public void focusLost(FocusEvent event) {
                keyboardInput.reset();
                heldActionKeys.clear();
            }
        });
    }

    /**
     * 设置导航监听器，接收返回主菜单、打开排行榜或操作说明的请求。
     *
     * @param listener 导航监听器，可为 {@code null}
     */
    public void setNavigationListener(BattleNavigationListener listener) {
        this.navigationListener = listener;
    }

    /**
     * 开启一场全新的对局并启动逻辑循环与界面刷新定时器。
     */
    public void startMatch() {
        blueHits = 0;
        redHits = 0;
        scoreSaved = false;
        pauseSelectionIndex = 0;
        resultSelectionIndex = 0;
        animationTimeSeconds = 0.0;
        session.startMatch();
        resetRoundEntities();
        started = true;
        gameLoop.reset();
        gameLoop.start();
        if (!frameTimer.isRunning()) {
            frameTimer.start();
        }
        requestFocusInWindow();
    }

    /**
     * 停止战斗画面的定时器与逻辑循环，离开战斗画面时由主窗口调用。
     */
    public void shutdown() {
        started = false;
        frameTimer.stop();
        gameLoop.pause();
        keyboardInput.reset();
        heldActionKeys.clear();
    }

    /**
     * 面板加入 Swing 窗口层级后，如果对局仍在进行则恢复界面刷新与逻辑循环。
     */
    @Override
    public void addNotify() {
        super.addNotify();
        if (started && !frameTimer.isRunning()) {
            if (session.getState() == GameState.PLAYING) {
                gameLoop.start();
            }
            lastFrameNanos = 0L;
            frameTimer.start();
        }
    }

    /**
     * 面板从 Swing 窗口层级移除时停止界面刷新并暂停逻辑循环。
     */
    @Override
    public void removeNotify() {
        frameTimer.stop();
        gameLoop.pause();
        keyboardInput.reset();
        heldActionKeys.clear();
        super.removeNotify();
    }

    /**
     * 重建战场实体、控制器和物理引擎，并复位道具刷新、输入和画布的帧计时。
     */
    private void resetRoundEntities() {
        effects.clear();
        world = new GameWorld(eventBus);
        world.loadMap(map);
        physics = new PhysicsEngine(world);

        playerOneController = new PlayerController();
        playerTwoController = rule.getGameMode().isTwoPlayerLocal() ? new PlayerController() : null;

        world.addTank(new Tank("player-one", Team.BLUE, map.getPlayerOneSpawn(), playerOneController));
        if (rule.getGameMode().isTwoPlayerLocal()) {
            world.addTank(new Tank("player-two", Team.RED, map.getPlayerTwoSpawn(), playerTwoController));
        } else {
            AiDifficulty difficulty = rule.getAiDifficulty();
            world.addTank(new Tank(
                    "enemy-primary", Team.RED, map.getPlayerTwoSpawn(),
                    AiController.forDifficulty(difficulty, map)));
            if (rule.getGameMode() == GameMode.PVE_ONE_VS_MANY) {
                int extraCount = Math.min(rule.getExtraEnemyCount(), map.getExtraEnemySpawns().size());
                for (int index = 0; index < extraCount; index++) {
                    world.addTank(new Tank(
                            "enemy-extra-" + (index + 1), Team.RED, map.getExtraEnemySpawns().get(index),
                            AiController.forDifficulty(difficulty, map)));
                }
            }
        }

        keyboardInput.reset();
        powerUpSpawner.reset();
        pauseSelectionIndex = 0;
        resultSelectionIndex = 0;
        previousState = session.getState();
        lastFrameNanos = 0L;
    }

    /**
     * 界面刷新定时器每拍回调：推进动画、固定步逻辑与状态迁移检测并请求重绘。
     */
    private void onFrame() {
        if (world == null || physics == null) {
            return;
        }
        long nowNanos = System.nanoTime();
        double realDeltaSeconds = lastFrameNanos == 0L
                ? 0.0
                : Math.min(MAX_FRAME_SECONDS, Math.max(0.0, (nowNanos - lastFrameNanos) / 1_000_000_000.0));
        lastFrameNanos = nowNanos;
        animationTimeSeconds += realDeltaSeconds;
        if (session.getState() == GameState.PLAYING) {
            effects.update(realDeltaSeconds);
        }
        gameLoop.advance(nowNanos, this::stepGameFixed);

        GameState currentState = session.getState();
        if (currentState != previousState) {
            if (currentState == GameState.ROUND_OVER || currentState == GameState.MATCH_OVER) {
                resultSelectionIndex = 0;
                gameLoop.pause();
            }
            if (currentState == GameState.MATCH_OVER) {
                saveScoreIfNeeded();
            }
            previousState = currentState;
        }
        repaint();
    }

    /**
     * 单个固定时间步的游戏逻辑更新：读取玩家输入、累计计时、推进物理、刷新道具并判定回合胜负。
     *
     * @param deltaSeconds 固定时间步长（秒）
     */
    private void stepGameFixed(double deltaSeconds) {
        if (session.getState() != GameState.PLAYING || world == null || physics == null) {
            return;
        }
        playerOneController.updateInput(keyboardInput.getPlayerOneInput());
        if (playerTwoController != null) {
            playerTwoController.updateInput(keyboardInput.getPlayerTwoInput());
        }
        session.tick(deltaSeconds);
        physics.step(deltaSeconds);
        updatePowerUpSpawning(deltaSeconds);
        session.evaluateRoundOutcome(world.getTanks());
    }

    /**
     * 推进道具刷新调度器，在触发刷新时创建多态道具实体并发布道具刷新事件。
     *
     * @param deltaSeconds 固定时间步长（秒）
     */
    private void updatePowerUpSpawning(double deltaSeconds) {
        List<Vector2D> occupiedPositions = new ArrayList<>();
        for (Tank tank : world.getTanks()) {
            if (tank.isActive()) {
                occupiedPositions.add(tank.getPosition());
            }
        }
        int activePowerUpCount = 0;
        for (PowerUp powerUp : world.getPowerUps()) {
            if (powerUp.isActive()) {
                occupiedPositions.add(powerUp.getPosition());
                activePowerUpCount++;
            }
        }
        Optional<PowerUpSpawnRequest> request =
                powerUpSpawner.update(deltaSeconds, activePowerUpCount, occupiedPositions);
        if (request.isEmpty()) {
            return;
        }
        PowerUpSpawnRequest spawn = request.get();
        powerUpSequence++;
        PowerUp powerUp = PowerUp.create(
                "power-up-" + powerUpSequence, spawn.getType(), spawn.getPosition());
        world.addPowerUp(powerUp);
        eventBus.publish(GameEvent.powerUpSpawned(spawn.getPosition(), spawn.getType()));
    }

    /**
     * 统计炮击命中事件：按受击坦克所属阵营累计本场命中次数。
     *
     * @param event 领域事件
     */
    private void recordHit(GameEvent event) {
        if (event.getTeam() == Team.BLUE) {
            blueHits++;
        } else if (event.getTeam() == Team.RED) {
            redHits++;
        }
    }

    /**
     * 在整场对局结束时把战绩写入本地仓库；保存失败只记录错误，不中断游戏流程。
     */
    private void saveScoreIfNeeded() {
        if (scoreSaved) {
            return;
        }
        scoreSaved = true;
        Team winner = session.getMatchWinner();
        if (winner == null) {
            return;
        }
        GameMode mode = rule.getGameMode();
        AiDifficulty difficulty = mode.isTwoPlayerLocal() ? null : rule.getAiDifficulty();
        ScoreRecord record = new ScoreRecord(
                PLAYER_NAME,
                mode,
                difficulty,
                map.getDisplayName(),
                winner,
                session.getBlueWins(),
                session.getRedWins(),
                session.getMatchElapsedSeconds(),
                LocalDateTime.now().format(RECORD_TIME_FORMATTER)
        );
        try {
            scoreRepository.save(record);
        } catch (RuntimeException exception) {
            System.err.println("[ArenaCanvas] 战绩保存失败: " + exception.getMessage());
        }
    }

    /**
     * 切换暂停与继续：仅在 PLAYING 与 PAUSED 状态间生效，并同步暂停或重启固定步循环。
     */
    private void togglePause() {
        GameState state = session.getState();
        if (state == GameState.PLAYING) {
            if (session.pause()) {
                pauseSelectionIndex = 0;
                keyboardInput.reset();
                gameLoop.pause();
                previousState = session.getState();
                repaint();
            }
        } else if (state == GameState.PAUSED) {
            if (session.resume()) {
                keyboardInput.reset();
                gameLoop.start();
                previousState = session.getState();
                repaint();
            }
        }
    }

    /**
     * 判断按键是否用于暂停切换或菜单确认，每次按住只触发一次。
     *
     * @param keyCode 按键编码
     * @return 用于切换暂停或确认菜单的按键返回 {@code true}
     */
    private static boolean isNonRepeatingActionKey(int keyCode) {
        return keyCode == KeyEvent.VK_P || keyCode == KeyEvent.VK_ESCAPE
                || keyCode == KeyEvent.VK_ENTER || keyCode == KeyEvent.VK_SPACE;
    }

    /**
     * 处理战斗中按下的系统与覆盖层导航按键。
     *
     * @param keyCode 按键编码
     */
    private void handleActionKey(int keyCode) {
        GameState state = session.getState();
        if (keyCode == KeyEvent.VK_P || keyCode == KeyEvent.VK_ESCAPE) {
            if (state == GameState.PLAYING || state == GameState.PAUSED) {
                togglePause();
            }
            return;
        }
        if (state == GameState.PAUSED) {
            handlePauseOverlayKey(keyCode);
        } else if (state == GameState.ROUND_OVER || state == GameState.MATCH_OVER) {
            handleResultOverlayKey(keyCode);
        }
    }

    /**
     * 处理暂停覆盖层的上下选择与确认按键。
     *
     * @param keyCode 按键编码
     */
    private void handlePauseOverlayKey(int keyCode) {
        PauseOverlayAction[] actions = PauseOverlayAction.values();
        if (keyCode == KeyEvent.VK_W || keyCode == KeyEvent.VK_UP) {
            pauseSelectionIndex = Math.floorMod(pauseSelectionIndex - 1, actions.length);
            repaint();
        } else if (keyCode == KeyEvent.VK_S || keyCode == KeyEvent.VK_DOWN) {
            pauseSelectionIndex = Math.floorMod(pauseSelectionIndex + 1, actions.length);
            repaint();
        } else if (keyCode == KeyEvent.VK_ENTER || keyCode == KeyEvent.VK_SPACE) {
            executePauseAction(actions[pauseSelectionIndex]);
        }
    }

    /**
     * 处理结算覆盖层的左右选择与确认按键。
     *
     * @param keyCode 按键编码
     */
    private void handleResultOverlayKey(int keyCode) {
        ResultOverlayAction[] actions = ResultOverlayAction.values();
        if (keyCode == KeyEvent.VK_A || keyCode == KeyEvent.VK_LEFT) {
            resultSelectionIndex = Math.floorMod(resultSelectionIndex - 1, actions.length);
            repaint();
        } else if (keyCode == KeyEvent.VK_D || keyCode == KeyEvent.VK_RIGHT) {
            resultSelectionIndex = Math.floorMod(resultSelectionIndex + 1, actions.length);
            repaint();
        } else if (keyCode == KeyEvent.VK_ENTER || keyCode == KeyEvent.VK_SPACE) {
            executeResultAction(actions[resultSelectionIndex]);
        }
    }

    /**
     * 执行暂停菜单选项：继续、重开回合、查看操作说明或返回主菜单。
     *
     * @param action 选中的暂停操作
     */
    private void executePauseAction(PauseOverlayAction action) {
        switch (action) {
            case RESUME -> togglePause();
            case RESTART_ROUND -> {
                session.restartCurrentRound();
                resetRoundEntities();
                gameLoop.reset();
                gameLoop.start();
                repaint();
            }
            case CONTROLS -> {
                if (navigationListener != null) {
                    navigationListener.onControlsRequested();
                }
            }
            case RETURN_TO_MENU -> {
                if (navigationListener != null) {
                    navigationListener.onReturnToMenuRequested();
                }
            }
        }
    }

    /**
     * 执行结算菜单选项：进入下一回合或再战一场、查看排行榜或返回主菜单。
     *
     * @param action 选中的结算操作
     */
    private void executeResultAction(ResultOverlayAction action) {
        switch (action) {
            case PRIMARY_CONTINUE -> {
                if (session.getState() == GameState.MATCH_OVER) {
                    startMatch();
                } else if (session.getState() == GameState.ROUND_OVER) {
                    session.startNextRound();
                    resetRoundEntities();
                    gameLoop.reset();
                    gameLoop.start();
                    repaint();
                }
            }
            case LEADERBOARD -> {
                if (navigationListener != null) {
                    navigationListener.onLeaderboardRequested();
                }
            }
            case RETURN_TO_MENU -> {
                if (navigationListener != null) {
                    navigationListener.onReturnToMenuRequested();
                }
            }
        }
    }

    /**
     * 构建当前帧的不可变渲染快照，供场景渲染器绘制。
     *
     * @return 当前帧渲染快照
     */
    private ArenaRenderSnapshot buildSnapshot() {
        List<RectBounds> wallBounds = world == null ? List.of() : world.getWallBounds();
        List<TankVisualState> tankStates = new ArrayList<>();
        List<BulletVisualState> bulletStates = new ArrayList<>();
        List<PowerUpVisualState> powerUpStates = new ArrayList<>();
        if (world != null) {
            for (Tank tank : world.getTanks()) {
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
                        difficultyFor(tank),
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
        return new ArenaRenderSnapshot(
                wallBounds, tankStates, bulletStates, powerUpStates, buildHudState(), animationTimeSeconds);
    }

    /**
     * 查询坦克在人机模式下的 AI 难度标识；人类玩家返回 {@code null}。
     *
     * @param tank 坦克实体
     * @return 人机难度或 {@code null}
     */
    private AiDifficulty difficultyFor(Tank tank) {
        if (rule.getGameMode().isTwoPlayerLocal()) {
            return null;
        }
        return tank.getTeam() == Team.RED ? rule.getAiDifficulty() : null;
    }

    /**
     * 汇总指定阵营全部坦克的当前生命值。
     *
     * @param team 阵营
     * @return 当前总生命值
     */
    private int totalHealth(Team team) {
        int total = 0;
        for (Tank tank : world.getTanks()) {
            if (tank.getTeam() == team) {
                total += tank.getHealth();
            }
        }
        return total;
    }

    /**
     * 汇总指定阵营全部坦克的最大生命值。
     *
     * @param team 阵营
     * @return 最大总生命值
     */
    private int totalMaxHealth(Team team) {
        int total = 0;
        for (Tank tank : world.getTanks()) {
            if (tank.getTeam() == team) {
                total += tank.getMaxHealth();
            }
        }
        return total;
    }

    /**
     * 汇总指定阵营全部坦克的护盾层数。
     *
     * @param team 阵营
     * @return 当前护盾层数总和
     */
    private int totalShield(Team team) {
        int total = 0;
        for (Tank tank : world.getTanks()) {
            if (tank.getTeam() == team) {
                total += tank.getShieldCharges();
            }
        }
        return total;
    }

    /**
     * 构建底部战况栏快照。
     *
     * @return 战况栏快照
     */
    private HudVisualState buildHudState() {
        String modeName = rule.getGameMode().getDisplayName();
        if (!rule.getGameMode().isTwoPlayerLocal()) {
            modeName = modeName + " · " + rule.getAiDifficulty().getDisplayName();
        }
        String roundLabel = "第 " + session.getRoundNumber() + " 回合";
        return new HudVisualState(
                modeName,
                roundLabel,
                totalHealth(Team.BLUE),
                totalMaxHealth(Team.BLUE),
                totalShield(Team.BLUE),
                session.getBlueWins(),
                totalHealth(Team.RED),
                totalMaxHealth(Team.RED),
                totalShield(Team.RED),
                session.getRedWins(),
                session.getRoundElapsedSeconds(),
                "",
                session.getState() == GameState.PAUSED
        );
    }

    /**
     * 构建暂停覆盖层快照。
     *
     * @return 暂停覆盖层快照
     */
    private PauseOverlayState buildPauseState() {
        return new PauseOverlayState(
                rule.getGameMode().getDisplayName(),
                map.getDisplayName(),
                "第 " + session.getRoundNumber() + " 回合",
                session.getBlueWins(),
                session.getRedWins(),
                session.getRoundElapsedSeconds(),
                pauseSelectionIndex
        );
    }

    /**
     * 构建回合结束或整场结束的结算覆盖层快照。
     *
     * @return 结算覆盖层快照
     */
    private ResultOverlayState buildResultState() {
        boolean matchOver = session.getState() == GameState.MATCH_OVER;
        Team winner = matchOver ? session.getMatchWinner() : session.getLastRoundWinner();
        String headline;
        if (winner == null) {
            headline = matchOver ? "整场平局" : "本回合平局";
        } else {
            headline = winner.getDisplayName() + (matchOver ? "赢得整场比赛" : "赢得本回合");
        }
        String subtitle = "比分 " + session.getBlueWins() + " : " + session.getRedWins();
        double durationSeconds = matchOver
                ? session.getMatchElapsedSeconds()
                : session.getRoundElapsedSeconds();
        return new ResultOverlayState(
                matchOver,
                winner,
                session.getBlueWins(),
                session.getRedWins(),
                rule.getGameMode().getDisplayName(),
                map.getDisplayName(),
                durationSeconds,
                blueHits,
                redHits,
                headline,
                subtitle,
                resultSelectionIndex
        );
    }

    /**
     * 绘制当前帧：战场场景、特效以及暂停或结算覆盖层。
     *
     * @param graphics 目标绘图上下文
     */
    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (world == null) {
            return;
        }
        Graphics2D canvas = (Graphics2D) graphics.create();
        try {
            if (getWidth() > 0 && getHeight() > 0) {
                canvas.scale(getWidth() / (double) GameConfig.WINDOW_WIDTH,
                        getHeight() / (double) GameConfig.WINDOW_HEIGHT);
            }
            sceneRenderer.render(canvas, buildSnapshot(), effects);
            GameState state = session.getState();
            if (state == GameState.PAUSED) {
                pauseOverlayRenderer.render(canvas, buildPauseState(), animationTimeSeconds);
            } else if (state == GameState.ROUND_OVER || state == GameState.MATCH_OVER) {
                resultOverlayRenderer.render(canvas, buildResultState(), animationTimeSeconds);
            }
        } finally {
            canvas.dispose();
        }
    }

    /**
     * 键盘事件处理器，持续更新战斗输入，过滤重复的暂停和确认按键事件。
     */
    private final class CanvasKeyHandler extends KeyAdapter {

        /**
         * 处理按键按下事件。
         *
         * @param event 键盘事件
         */
        @Override
        public void keyPressed(KeyEvent event) {
            keyboardInput.keyPressed(event);
            int keyCode = event.getKeyCode();
            if (!isNonRepeatingActionKey(keyCode) || heldActionKeys.add(keyCode)) {
                handleActionKey(keyCode);
            }
        }

        /**
         * 处理按键松开事件。
         *
         * @param event 键盘事件
         */
        @Override
        public void keyReleased(KeyEvent event) {
            keyboardInput.keyReleased(event);
            heldActionKeys.remove(event.getKeyCode());
        }
    }

    /**
     * 鼠标事件处理器：把点击坐标换算到逻辑画布坐标并分发到暂停或结算覆盖层按钮。
     */
    private final class CanvasMouseHandler extends MouseAdapter {

        /**
         * 处理鼠标左键按下事件。
         *
         * @param event 鼠标事件
         */
        @Override
        public void mousePressed(MouseEvent event) {
            if (event.getButton() != MouseEvent.BUTTON1 || getWidth() <= 0 || getHeight() <= 0) {
                return;
            }
            requestFocusInWindow();
            int logicalX = (int) Math.round(
                    event.getX() * (double) GameConfig.WINDOW_WIDTH / getWidth());
            int logicalY = (int) Math.round(
                    event.getY() * (double) GameConfig.WINDOW_HEIGHT / getHeight());
            GameState state = session.getState();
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
    }
}
