package com.tankarena.ui;

import com.tankarena.config.AiDifficulty;
import com.tankarena.config.GameConfig;
import com.tankarena.config.GameMode;
import com.tankarena.map.ArenaMap;
import com.tankarena.map.MapParseException;
import com.tankarena.map.TextMapLoader;
import com.tankarena.match.MatchRule;
import com.tankarena.storage.FileScoreRepository;
import com.tankarena.storage.ScoreRepository;
import com.tankarena.ui.leaderboard.LeaderboardPanel;
import com.tankarena.ui.manual.ControlsManualPanel;
import com.tankarena.ui.menu.MenuAction;
import com.tankarena.ui.menu.PersonaMenuPanel;
import com.tankarena.ui.setup.BattleSetupListener;
import com.tankarena.ui.setup.BattleSetupPanel;
import com.tankarena.ui.setup.BattleSetupSelection;
import com.tankarena.ui.setup.MapPreviewItem;
import com.tankarena.ui.theme.ArenaTheme;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;

/**
 * Swing 应用的主窗口与界面导航中心，
 * 负责在主菜单、战前部署、战术手册、战绩排行榜和战斗画面之间切换，
 * 并根据玩家选择创建对应对局规则、加载地图与启动 {@link ArenaCanvas}。
 */
public final class MainFrame extends JFrame {

    /** 序列化版本号（【补齐说明】与既有 Swing 面板保持一致的序列化约定）。 */
    private static final long serialVersionUID = 1L;

    /** 菜单与手册等界面动画刷新间隔（毫秒）。 */
    private static final int SCREEN_ANIMATION_DELAY_MS = 33;

    /** 单帧动画最大推进时间（秒）。 */
    private static final double MAX_ANIMATION_SECONDS = 0.1;

    /** 承载当前唯一可见界面的容器；同一时间只挂载一个面板，避免隐藏面板的窗口级键位冲突。 */
    private final JPanel screenHost = new JPanel(new BorderLayout());

    /** 主菜单面板。 */
    private final PersonaMenuPanel menuPanel = new PersonaMenuPanel();

    /** 战前部署面板。 */
    private final BattleSetupPanel setupPanel = new BattleSetupPanel(MapPreviewItem.defaultSamples());

    /** 战绩排行榜面板。 */
    private final LeaderboardPanel leaderboardPanel = new LeaderboardPanel();

    /** 操作说明面板。 */
    private final ControlsManualPanel manualPanel = new ControlsManualPanel();

    /** 本地战绩仓库。 */
    private final ScoreRepository scoreRepository = new FileScoreRepository();

    /** 双阶段文本地图加载器。 */
    private final TextMapLoader mapLoader = new TextMapLoader();

    /** 驱动主菜单与操作说明面板动画的 Swing 定时器。 */
    private final Timer screenAnimationTimer;

    /** 当前挂载在窗口中的界面。 */
    private Component currentScreen;

    /** 当前战斗画面，未在战斗中时为 {@code null}。 */
    private ArenaCanvas battleCanvas;

    /** 从排行榜或操作说明返回时是否回到战斗画面而不是主菜单。 */
    private boolean returnToBattle;

    /** 上一次界面动画刷新时的单调时钟纳秒值。 */
    private long lastAnimationNanos;

    /** 【补齐说明】当前是否处于独占全屏模式。 */
    private boolean fullScreen;

    /** 【补齐说明】进入全屏前保存的窗口位置与尺寸，退出全屏时用于还原。 */
    private Rectangle windowedBounds;

    /**
     * 创建主窗口、挂载全部界面面板并绑定导航事件。
     */
    public MainFrame() {
        super("Tactical Tank Arena · 战术跳弹坦克大战");
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        // 【补齐说明】原固定尺寸禁止缩放；各面板均按比例自绘，这里允许拖动缩放与最大化。
        setResizable(true);

        screenHost.setPreferredSize(new Dimension(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT));
        screenHost.setBackground(ArenaTheme.ARENA_BACKGROUND);
        setContentPane(screenHost);
        configureNavigationListeners();
        // 【补齐说明】注册 F11 全屏/还原快捷键。
        installFullScreenBinding();

        screenAnimationTimer = new Timer(SCREEN_ANIMATION_DELAY_MS, event -> stepScreenAnimation());
        addWindowListener(new WindowAdapter() {
            /**
             * 窗口关闭时停止界面动画与战斗循环，防止后台定时器继续运行。
             *
             * @param event 窗口事件
             */
            @Override
            public void windowClosing(WindowEvent event) {
                screenAnimationTimer.stop();
                shutdownBattle();
            }
        });

        pack();
        setLocationRelativeTo(null);
        showMenu();
        screenAnimationTimer.start();
    }

    /**
     * 绑定主菜单、部署、排行榜与操作说明面板的导航回调。
     */
    private void configureNavigationListeners() {
        menuPanel.setMenuListener((action, mode, difficulty, mapName) ->
                handleMenuAction(action, mode, difficulty, mapName));
        setupPanel.setListener(new BattleSetupListener() {
            /**
             * 确认战前部署配置并开始对战。
             *
             * @param selection 确认时的配置快照
             */
            @Override
            public void onConfirm(BattleSetupSelection selection) {
                startBattle(selection);
            }

            /**
             * 返回主菜单。
             */
            @Override
            public void onBack() {
                showMenu();
            }
        });
        leaderboardPanel.setListener(this::returnFromOverlayScreen);
        manualPanel.setListener(this::returnFromOverlayScreen);
    }

    /**
     * 处理主菜单确认事件。
     *
     * @param action 菜单动作
     * @param mode 当前选择的对战模式
     * @param difficulty 当前选择的人机难度
     * @param mapName 当前选择的地图显示名称
     */
    private void handleMenuAction(MenuAction action, GameMode mode, AiDifficulty difficulty, String mapName) {
        switch (action) {
            case START_BATTLE -> startBattle(
                    new BattleSetupSelection(mode, difficulty, findMapByName(mapName)));
            case SELECT_MODE, SELECT_MAP -> openSetup(mode, difficulty, mapName);
            case LEADERBOARD -> {
                returnToBattle = false;
                showLeaderboard();
            }
            case CONTROLS -> {
                returnToBattle = false;
                showManual();
            }
            case EXIT -> exitApplication();
        }
    }

    /**
     * 打开战前部署界面并同步主菜单当前选择。
     *
     * @param mode 当前对战模式
     * @param difficulty 当前人机难度
     * @param mapName 当前地图显示名称
     */
    private void openSetup(GameMode mode, AiDifficulty difficulty, String mapName) {
        setupPanel.setMode(mode);
        setupPanel.setDifficulty(difficulty);
        setupPanel.setSelectedMapIndex(findMapIndex(mapName));
        showScreen(setupPanel);
        setupPanel.requestFocusInWindow();
    }

    /**
     * 返回主菜单界面。
     */
    private void showMenu() {
        returnToBattle = false;
        showScreen(menuPanel);
        menuPanel.requestFocusInWindow();
    }

    /**
     * 刷新战绩数据并显示排行榜界面。
     */
    private void showLeaderboard() {
        leaderboardPanel.setRecords(scoreRepository.findAll());
        showScreen(leaderboardPanel);
        leaderboardPanel.requestFocusInWindow();
    }

    /**
     * 显示操作说明界面。
     */
    private void showManual() {
        showScreen(manualPanel);
        manualPanel.requestFocusInWindow();
    }

    /**
     * 从排行榜或操作说明返回：若由战斗画面进入则回到战斗画面，否则回到主菜单。
     */
    private void returnFromOverlayScreen() {
        if (returnToBattle && battleCanvas != null) {
            showScreen(battleCanvas);
            battleCanvas.requestFocusInWindow();
        } else {
            showMenu();
        }
    }

    /**
     * 将唯一可见面板挂载到窗口容器并请求键盘焦点。
     *
     * @param screen 待显示的面板
     */
    private void showScreen(JComponent screen) {
        if (currentScreen != screen) {
            screenHost.removeAll();
            screenHost.add(screen, BorderLayout.CENTER);
            currentScreen = screen;
            screenHost.revalidate();
            screenHost.repaint();
        }
        screen.requestFocusInWindow();
    }

    /**
     * 根据战前部署选择创建规则、加载地图并进入战斗画面。
     *
     * @param selection 确认的对战配置
     */
    private void startBattle(BattleSetupSelection selection) {
        shutdownBattle();
        ArenaMap map = loadMap(selection.getMap().getMapId());
        MatchRule rule = createRule(selection.getMode(), selection.getDifficulty());
        ArenaCanvas canvas = new ArenaCanvas(rule, map, scoreRepository);
        canvas.setNavigationListener(new BattleNavigationListener() {
            /**
             * 结束当前对局并返回主菜单。
             */
            @Override
            public void onReturnToMenuRequested() {
                shutdownBattle();
                showMenu();
            }

            /**
             * 打开排行榜，返回后回到战斗结算画面。
             */
            @Override
            public void onLeaderboardRequested() {
                returnToBattle = true;
                showLeaderboard();
            }

            /**
             * 打开操作说明，返回后回到战斗暂停画面。
             */
            @Override
            public void onControlsRequested() {
                returnToBattle = true;
                showManual();
            }
        });
        battleCanvas = canvas;
        showScreen(canvas);
        canvas.startMatch();
        canvas.requestFocusInWindow();
    }

    /**
     * 依据对战模式与难度创建标准三局两胜规则。
     *
     * @param mode 对战模式
     * @param difficulty 人机难度
     * @return 对局规则配置
     */
    private static MatchRule createRule(GameMode mode, AiDifficulty difficulty) {
        return switch (mode) {
            case PVE_ONE_VS_ONE -> MatchRule.oneVsOne(difficulty);
            case PVE_ONE_VS_MANY -> MatchRule.oneVsMany(difficulty, MatchRule.DEFAULT_EXTRA_ENEMY_COUNT);
            case PVP_LOCAL -> MatchRule.localTwoPlayer();
        };
    }

    /**
     * 加载指定地图；失败时记录错误并回退至默认兜底地图。
     *
     * @param mapId 地图标识
     * @return 解析后的战术地图
     */
    private ArenaMap loadMap(String mapId) {
        try {
            return mapLoader.loadById(mapId);
        } catch (MapParseException exception) {
            System.err.println("[MainFrame] 地图加载失败，已回退默认地图: " + exception.getMessage());
            return mapLoader.loadOrDefault(mapId);
        }
    }

    /**
     * 按显示名称查找菜单使用的地图条目，找不到时回退到第一张默认地图。
     *
     * @param displayName 菜单显示的地图名称
     * @return 对应的地图预览条目
     */
    private static MapPreviewItem findMapByName(String displayName) {
        List<MapPreviewItem> samples = MapPreviewItem.defaultSamples();
        if (displayName != null) {
            for (MapPreviewItem item : samples) {
                if (item.getDisplayName().equals(displayName)) {
                    return item;
                }
            }
            for (MapPreviewItem item : samples) {
                if (displayName.startsWith(item.getMapId())) {
                    return item;
                }
            }
        }
        return samples.get(0);
    }

    /**
     * 查找地图名称在默认地图列表中的索引。
     *
     * @param displayName 菜单显示的地图名称
     * @return 地图索引，找不到时返回 0
     */
    private static int findMapIndex(String displayName) {
        MapPreviewItem target = findMapByName(displayName);
        List<MapPreviewItem> samples = MapPreviewItem.defaultSamples();
        for (int index = 0; index < samples.size(); index++) {
            if (samples.get(index) == target) {
                return index;
            }
        }
        return 0;
    }

    /**
     * 停止并移除当前战斗画面。
     */
    private void shutdownBattle() {
        if (battleCanvas == null) {
            return;
        }
        ArenaCanvas canvas = battleCanvas;
        battleCanvas = null;
        canvas.shutdown();
        if (currentScreen == canvas) {
            currentScreen = null;
        }
        screenHost.remove(canvas);
        screenHost.revalidate();
        screenHost.repaint();
    }

    /**
     * 退出应用程序：停止全部定时器、释放战斗画面并结束进程。
     */
    private void exitApplication() {
        screenAnimationTimer.stop();
        shutdownBattle();
        dispose();
        System.exit(0);
    }

    /**
     * 【补齐说明】注册 F11 全屏与退出全屏快捷键，作用于整个窗口。
     */
    private void installFullScreenBinding() {
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_F11, 0), "toggleFullScreen");
        getRootPane().getActionMap().put("toggleFullScreen", new AbstractAction() {
            /** 序列化版本号（【补齐说明】）。 */
            private static final long serialVersionUID = 1L;

            /**
             * 【补齐说明】响应 F11 按键切换全屏状态。
             *
             * @param event Swing 动作事件
             */
            @Override
            public void actionPerformed(ActionEvent event) {
                toggleFullScreen();
            }
        });
    }

    /**
     * 【补齐说明】在全屏与窗口模式之间切换：进入全屏前保存窗口位置尺寸，
     * 退出全屏时恢复装饰窗口与原来的位置尺寸；切换失败时记录错误并保持窗口可用。
     */
    private void toggleFullScreen() {
        try {
            GraphicsConfiguration configuration = getGraphicsConfiguration();
            if (configuration == null) {
                return;
            }
            GraphicsDevice device = configuration.getDevice();
            if (!fullScreen) {
                windowedBounds = getBounds();
                dispose();
                setUndecorated(true);
                setVisible(true);
                device.setFullScreenWindow(this);
                fullScreen = true;
            } else {
                device.setFullScreenWindow(null);
                dispose();
                setUndecorated(false);
                if (windowedBounds != null) {
                    setBounds(windowedBounds);
                }
                setVisible(true);
                fullScreen = false;
            }
            repaint();
        } catch (RuntimeException exception) {
            System.err.println("[MainFrame] 切换全屏失败: " + exception.getMessage());
        }
    }

    /**
     * 推进主菜单或操作说明面板的连续动画并重绘。
     */
    private void stepScreenAnimation() {
        long nowNanos = System.nanoTime();
        double deltaSeconds = lastAnimationNanos == 0L
                ? 0.0
                : Math.min(MAX_ANIMATION_SECONDS,
                        Math.max(0.0, (nowNanos - lastAnimationNanos) / 1_000_000_000.0));
        lastAnimationNanos = nowNanos;
        if (deltaSeconds <= 0.0) {
            return;
        }
        if (currentScreen == menuPanel) {
            menuPanel.stepSimulation(deltaSeconds);
            menuPanel.repaint();
        } else if (currentScreen == manualPanel) {
            manualPanel.stepAnimation(deltaSeconds);
            manualPanel.repaint();
        }
    }
}
