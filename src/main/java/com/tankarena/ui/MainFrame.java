package com.tankarena.ui;

import com.tankarena.config.AiDifficulty;
import com.tankarena.config.GameMode;
import com.tankarena.map.ArenaMap;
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

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.CardLayout;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 战术跳弹坦克大战主窗口，采用 {@link CardLayout} 统一编排五个全屏页面：
 * 主菜单、战前部署、实战战场画布、操作与规则手册以及本地战绩排行榜。
 */
public final class MainFrame extends JFrame {

    /** 序列化版本号。 */
    private static final long serialVersionUID = 1L;

    /** 主菜单卡片标识。 */
    private static final String CARD_MENU = "MENU";

    /** 战前部署卡片标识。 */
    private static final String CARD_SETUP = "SETUP";

    /** 实战画布卡片标识。 */
    private static final String CARD_BATTLE = "BATTLE";

    /** 操作手册卡片标识。 */
    private static final String CARD_MANUAL = "MANUAL";

    /** 战绩排行榜卡片标识。 */
    private static final String CARD_LEADERBOARD = "LEADERBOARD";

    /** 界面动画定时器周期（毫秒，约 60FPS）。 */
    private static final int UI_TIMER_DELAY_MILLIS = 16;

    /** 纳秒转秒除数。 */
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    /** 排行榜单次加载的最大记录条数。 */
    private static final int LEADERBOARD_LIMIT = 50;

    /** 双阶段地图加载器。 */
    private final TextMapLoader mapLoader;

    /** 本地战绩仓库。 */
    private final ScoreRepository scoreRepository;

    /** 可选地图预览列表。 */
    private final List<MapPreviewItem> mapPreviews;

    /** 根卡片布局。 */
    private final CardLayout cardLayout = new CardLayout();

    /** 根卡片容器面板。 */
    private final JPanel cardContainer = new JPanel(cardLayout);

    /** 主菜单面板。 */
    private final PersonaMenuPanel menuPanel = new PersonaMenuPanel();

    /** 战前部署面板。 */
    private final BattleSetupPanel setupPanel;

    /** 实战战场画布。 */
    private final ArenaCanvas arenaCanvas;

    /** 操作与规则手册面板。 */
    private final ControlsManualPanel manualPanel = new ControlsManualPanel();

    /** 本地战绩排行榜面板。 */
    private final LeaderboardPanel leaderboardPanel = new LeaderboardPanel();

    /** 驱动主菜单与操作手册矢量动画的 Swing 定时器。 */
    private final Timer uiAnimationTimer;

    /** 当前显示的卡片标识。 */
    private String currentCard = CARD_MENU;

    /** 打开操作手册后是否应返回暂停中的实战战场。 */
    private boolean returnToBattleAfterManual;

    /** 上一次动画定时器触发时间戳（纳秒）。 */
    private long lastAnimationNanos = System.nanoTime();

    /**
     * 使用默认双阶段地图加载器与默认本地 CSV 战绩仓库创建主窗口。
     */
    public MainFrame() {
        this(new TextMapLoader(), new FileScoreRepository());
    }

    /**
     * 使用指定的地图加载器与战绩仓库创建主窗口（便于单元测试与依赖注入）。
     *
     * @param mapLoader 双阶段地图加载器，不能为空
     * @param scoreRepository 战绩持久化仓库，不能为空
     * @throws NullPointerException 如果任一参数为 {@code null}
     */
    public MainFrame(TextMapLoader mapLoader, ScoreRepository scoreRepository) {
        super("Tactical Tank Arena - 战术跳弹坦克大战");
        this.mapLoader = Objects.requireNonNull(mapLoader, "地图加载器不能为空");
        this.scoreRepository = Objects.requireNonNull(scoreRepository, "战绩仓库不能为空");
        this.mapPreviews = loadMapPreviews(this.mapLoader);
        this.setupPanel = new BattleSetupPanel(this.mapPreviews);
        this.arenaCanvas = new ArenaCanvas(this.scoreRepository, new ArenaCanvas.ArenaNavigationListener() {
            @Override
            public void onReturnToMenu() {
                showMenu();
            }

            @Override
            public void onOpenControlsFromPause() {
                returnToBattleAfterManual = true;
                showCard(CARD_MANUAL);
                manualPanel.requestFocusInWindow();
            }

            @Override
            public void onOpenLeaderboard() {
                showLeaderboard();
            }
        });

        cardContainer.add(menuPanel, CARD_MENU);
        cardContainer.add(setupPanel, CARD_SETUP);
        cardContainer.add(arenaCanvas, CARD_BATTLE);
        cardContainer.add(manualPanel, CARD_MANUAL);
        cardContainer.add(leaderboardPanel, CARD_LEADERBOARD);
        setContentPane(cardContainer);

        wireNavigationListeners();

        this.uiAnimationTimer = new Timer(UI_TIMER_DELAY_MILLIS, this::onUiTimerTick);
        this.uiAnimationTimer.setCoalesce(true);
        this.uiAnimationTimer.start();

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(true);
        pack();
        setLocationRelativeTo(null);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                shutdownTimers();
            }

            @Override
            public void windowClosed(WindowEvent event) {
                shutdownTimers();
            }
        });

        showMenu();
    }

    /**
     * 绑定主菜单、战前部署、操作手册与排行榜之间的全部导航回调。
     */
    private void wireNavigationListeners() {
        menuPanel.setMenuListener(this::handleMenuAction);

        setupPanel.setListener(new BattleSetupListener() {
            @Override
            public void onConfirm(BattleSetupSelection selection) {
                launchBattle(selection.getMode(), selection.getDifficulty(), selection.getMap().getMapId());
            }

            @Override
            public void onBack() {
                showMenu();
            }
        });

        manualPanel.setListener(() -> {
            if (returnToBattleAfterManual) {
                returnToBattleAfterManual = false;
                showCard(CARD_BATTLE);
                arenaCanvas.resumeFromManual();
            } else {
                showMenu();
            }
        });

        leaderboardPanel.setListener(this::showMenu);
    }

    /**
     * 响应主菜单确认事件，按入口类型切换页面或直接启动对战。
     *
     * @param action 触发的菜单入口
     * @param mode 当前选中的对战模式
     * @param difficulty 当前选中的人机难度
     * @param mapName 当前选中的地图显示名
     */
    private void handleMenuAction(MenuAction action, GameMode mode, AiDifficulty difficulty, String mapName) {
        String mapId = extractMapId(mapName);
        switch (action) {
            case START_BATTLE -> launchBattle(mode, difficulty, mapId);
            case SELECT_MODE, SELECT_MAP -> {
                setupPanel.setMode(mode);
                setupPanel.setDifficulty(difficulty);
                setupPanel.setSelectedMapIndex(findMapIndex(mapId));
                showCard(CARD_SETUP);
                setupPanel.requestFocusInWindow();
            }
            case LEADERBOARD -> showLeaderboard();
            case CONTROLS -> {
                returnToBattleAfterManual = false;
                showCard(CARD_MANUAL);
                manualPanel.requestFocusInWindow();
            }
            case EXIT -> {
                shutdownTimers();
                dispose();
            }
        }
    }

    /**
     * 根据选定模式、难度与地图标识创建对局规则，加载地图并切换到实战画布开战。
     *
     * @param mode 对战模式
     * @param difficulty 人机难度
     * @param mapId 地图标识
     */
    private void launchBattle(GameMode mode, AiDifficulty difficulty, String mapId) {
        MatchRule rule = switch (mode) {
            case PVE_ONE_VS_ONE -> MatchRule.oneVsOne(difficulty);
            case PVE_ONE_VS_MANY -> MatchRule.oneVsMany(difficulty, MatchRule.DEFAULT_EXTRA_ENEMY_COUNT);
            case PVP_LOCAL -> MatchRule.localTwoPlayer();
        };
        ArenaMap arenaMap = mapLoader.loadOrDefault(mapId);
        returnToBattleAfterManual = false;
        showCard(CARD_BATTLE);
        arenaCanvas.startMatch(rule, arenaMap);
    }

    /**
     * 切换回主菜单界面并恢复键盘焦点。
     */
    private void showMenu() {
        arenaCanvas.stopMatch();
        returnToBattleAfterManual = false;
        showCard(CARD_MENU);
        menuPanel.requestFocusInWindow();
    }

    /**
     * 从本地仓库刷新最新战绩并切换到排行榜界面。
     */
    private void showLeaderboard() {
        leaderboardPanel.setRecords(scoreRepository.findTopRecords(LEADERBOARD_LIMIT));
        showCard(CARD_LEADERBOARD);
        leaderboardPanel.requestFocusInWindow();
    }

    /**
     * 切换卡片布局到目标页面标识。
     *
     * @param cardName 目标卡片标识
     */
    private void showCard(String cardName) {
        currentCard = cardName;
        cardLayout.show(cardContainer, cardName);
        lastAnimationNanos = System.nanoTime();
    }

    /**
     * 驱动主菜单与操作手册的矢量过渡动画。
     *
     * @param event Swing 定时器事件
     */
    private void onUiTimerTick(ActionEvent event) {
        long now = System.nanoTime();
        double dt = Math.min(0.05, Math.max(0.0, (now - lastAnimationNanos) / NANOS_PER_SECOND));
        lastAnimationNanos = now;

        if (CARD_MENU.equals(currentCard)) {
            menuPanel.stepSimulation(dt);
        } else if (CARD_MANUAL.equals(currentCard)) {
            manualPanel.stepAnimation(dt);
        }
    }

    /**
     * 安全停止所有运行中的定时器并清理战场状态。
     */
    private void shutdownTimers() {
        uiAnimationTimer.stop();
        arenaCanvas.stopMatch();
    }

    /**
     * 通过双阶段地图加载器构建部署界面所需的地图预览列表，加载为空时自动回退至内置样例。
     *
     * @param loader 地图加载器
     * @return 不可变地图预览列表
     */
    private static List<MapPreviewItem> loadMapPreviews(TextMapLoader loader) {
        List<String> mapIds = loader.listAvailableMapIds();
        List<MapPreviewItem> result = new ArrayList<>();
        for (String mapId : mapIds) {
            ArenaMap map = loader.loadOrDefault(mapId);
            List<String> sanitizedRows = new ArrayList<>(map.getGridRows().size());
            for (String row : map.getGridRows()) {
                sanitizedRows.add(row.replace(' ', '.'));
            }
            try {
                result.add(new MapPreviewItem(
                        map.getMapId(),
                        map.getDisplayName(),
                        buildMapDescription(map.getMapId()),
                        buildMapTag(map.getMapId()),
                        sanitizedRows
                ));
            } catch (IllegalArgumentException ignored) {
                // 跳过尺寸或符号不兼容预览控件的异常地图
            }
        }
        return result.isEmpty() ? MapPreviewItem.defaultSamples() : List.copyOf(result);
    }

    /**
     * 从主菜单地图显示名称中提取地图标识（空格前的首段）。
     *
     * @param mapDisplayName 地图显示名
     * @return 地图标识
     */
    private static String extractMapId(String mapDisplayName) {
        if (mapDisplayName == null || mapDisplayName.isBlank()) {
            return "01_crossfire";
        }
        String trimmed = mapDisplayName.trim();
        int spaceIndex = trimmed.indexOf(' ');
        return spaceIndex > 0 ? trimmed.substring(0, spaceIndex) : trimmed;
    }

    /**
     * 根据地图标识查找其在预览列表中的下标，未命中时返回 {@code 0}。
     *
     * @param mapId 地图标识
     * @return 预览列表下标
     */
    private int findMapIndex(String mapId) {
        for (int i = 0; i < mapPreviews.size(); i++) {
            if (mapPreviews.get(i).getMapId().equals(mapId)) {
                return i;
            }
        }
        return 0;
    }

    /**
     * 根据地图标识返回中文战术说明文案。
     *
     * @param mapId 地图标识
     * @return 战术说明
     */
    private static String buildMapDescription(String mapId) {
        return switch (mapId) {
            case "01_crossfire" -> "中央掩体切分射线，两翼通道适合绕后突袭。";
            case "02_ricochet_hall" -> "平行墙面构成狭长走廊，善用墙面跳弹压制掩体后目标。";
            case "03_fortress_core" -> "内圈四面开放入口，争夺中央补给点时注意侧翼交叉火力。";
            case "04_twin_pillars" -> "双柱掩体隔开中路通道，利用柱侧绕行与折射角度取胜。";
            default -> "外部自定义战术地图，支持免编译热加载与双阶段兜底。";
        };
    }

    /**
     * 根据地图标识返回简短战术标签。
     *
     * @param mapId 地图标识
     * @return 战术标签
     */
    private static String buildMapTag(String mapId) {
        return switch (mapId) {
            case "01_crossfire" -> "交叉射界";
            case "02_ricochet_hall" -> "跳弹通道";
            case "03_fortress_core" -> "中央争夺";
            case "04_twin_pillars" -> "双柱掩体";
            default -> "自定义地图";
        };
    }
}
