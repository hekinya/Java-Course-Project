package com.tankarena;

import com.tankarena.config.AiDifficulty;
import com.tankarena.config.GameConfig;
import com.tankarena.config.GameMode;
import com.tankarena.config.GameState;
import com.tankarena.config.PowerUpType;
import com.tankarena.config.Team;
import com.tankarena.engine.GameLoop;
import com.tankarena.event.GameEvent;
import com.tankarena.event.GameEventBus;
import com.tankarena.event.GameEventType;
import com.tankarena.map.TextMapLoader;
import com.tankarena.match.MatchRule;
import com.tankarena.match.MatchSession;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
import com.tankarena.storage.FileScoreRepository;
import com.tankarena.storage.ScoreRecord;
import com.tankarena.ui.ArenaCanvas;
import com.tankarena.ui.KeyboardInput;
import com.tankarena.ui.leaderboard.LeaderboardPanel;
import com.tankarena.ui.manual.ControlsManualPanel;
import com.tankarena.ui.menu.MenuAction;
import com.tankarena.ui.menu.PersonaMenuPanel;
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
import com.tankarena.ui.setup.BattleSetupPanel;
import com.tankarena.ui.setup.BattleSetupSelection;
import com.tankarena.ui.theme.ArenaTheme;
import com.tankarena.ui.vfx.SpringValue;
import com.tankarena.ui.vfx.VisualEffectManager;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 成员 C 负责的界面、音效与本地排行榜存储模块单元测试套件。
 * 验证窗口布局、游戏状态、事件特效和离屏场景渲染。
 */
public final class UiStorageTests {

    /**
     * 私有构造方法，禁止外部实例化测试工具类。
     */
    private UiStorageTests() {
    }

    /**
     * 执行成员 C 模块的全部断言测试用例。
     */
    public static void runAll() {
        testUiLayoutAndStateContracts();
        testArenaRoundRestartAndKeyRepeat();
        testSpringValue();
        testEventEffects();
        testSceneRendering();
        testMenuNavigationAndOptions();
        testMenuConfirmation();
        testMenuInputBindings();
        testCallingCardRendering();
        testScoreRecordRequiredText();
        testFileScoreRepository();
        testOverlaysRenderingAndHitTest();
        testNewPanelsRenderingAndState();
        System.out.println("[PASS] UiStorageTests 全部断言通过");
    }

    /**
     * 在 Swing 事件分发线程上验证回合重开、按键去重、连续菜单导航及焦点丢失后的输入恢复。
     */
    private static void testArenaRoundRestartAndKeyRepeat() {
        try {
            SwingUtilities.invokeAndWait(() -> {
                ArenaCanvas canvas = new ArenaCanvas(MatchRule.localTwoPlayer(),
                        new TextMapLoader().loadOrDefault("01_crossfire"), new FileScoreRepository());
                try {
                    MatchSession session = readCanvasField(canvas, "session", MatchSession.class);
                    KeyboardInput keyboardInput = readCanvasField(canvas, "keyboardInput", KeyboardInput.class);
                    GameLoop gameLoop = readCanvasField(canvas, "gameLoop", GameLoop.class);
                    canvas.startMatch();
                    session.tick(17.0);

                    // 主动推进一帧并累积不足一个固定步的时间，验证重开时确实清除了旧计时。
                    Timer frameTimer = readCanvasField(canvas, "frameTimer", Timer.class);
                    frameTimer.getActionListeners()[0].actionPerformed(
                            new ActionEvent(frameTimer, ActionEvent.ACTION_PERFORMED, "frame"));
                    long frameNanos = readCanvasField(canvas, "lastFrameNanos", Long.class);
                    assert frameNanos != 0L;
                    gameLoop.advance(frameNanos + 1_000_000L, deltaSeconds -> {});
                    assert gameLoop.getAccumulatorSeconds() > 0.0;

                    KeyListener listener = canvas.getKeyListeners()[0];
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_DOWN));
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P));
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P));
                    assert session.getState() == GameState.PAUSED : "长按暂停键不应立即继续";

                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_DOWN));
                    assert readCanvasField(canvas, "pauseSelectionIndex", Integer.class) == 1
                            : "战斗中按住的方向键应能在暂停后立即导航";
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_DOWN));
                    assert readCanvasField(canvas, "pauseSelectionIndex", Integer.class) == 2
                            : "长按方向键应连续导航";
                    listener.keyReleased(arenaKeyEvent(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_DOWN));
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_S));
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_S));
                    assert readCanvasField(canvas, "pauseSelectionIndex", Integer.class) == 0
                            : "长按 S 应连续导航并回到首项";
                    listener.keyReleased(arenaKeyEvent(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_S));

                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_DOWN));
                    listener.keyReleased(arenaKeyEvent(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_DOWN));
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_SPACE));
                    listener.keyReleased(arenaKeyEvent(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_SPACE));
                    assert session.getState() == GameState.PLAYING : "重开后应进入战斗";
                    assert session.getRoundElapsedSeconds() == 0.0 : "重开后回合计时应清零";
                    assert session.getMatchElapsedSeconds() == 0.0 : "首回合重开后整场计时应清零";
                    assert readCanvasField(canvas, "lastFrameNanos", Long.class) == 0L : "重开应清除上一帧时间戳";
                    assert gameLoop.getAccumulatorSeconds() == 0.0 : "重开应清空固定步时间累加器";

                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P));
                    assert session.getState() == GameState.PLAYING : "重开前一直按住的暂停键不应再次暂停";

                    FocusEvent focusLost = new FocusEvent(canvas, FocusEvent.FOCUS_LOST);
                    for (FocusListener focusListener : canvas.getFocusListeners()) {
                        focusListener.focusLost(focusLost);
                    }
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P));
                    assert session.getState() == GameState.PAUSED : "焦点丢失清理后重新按 P 应正常暂停";
                    listener.keyReleased(arenaKeyEvent(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_P));
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_P));
                    assert session.getState() == GameState.PLAYING : "松开后重新按下暂停键应继续";
                    listener.keyReleased(arenaKeyEvent(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_P));

                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER));
                    assert keyboardInput.getPlayerTwoInput().isFiring() : "Enter 应继续触发 P2 射击";
                    session.finishRound(Team.BLUE);
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER));
                    assert session.getState() == GameState.ROUND_OVER : "长按射击键不应跳过结算";
                    assert session.getRoundNumber() == 1;
                    listener.keyReleased(arenaKeyEvent(canvas, KeyEvent.KEY_RELEASED, KeyEvent.VK_ENTER));
                    listener.keyPressed(arenaKeyEvent(canvas, KeyEvent.KEY_PRESSED, KeyEvent.VK_ENTER));
                    assert session.getState() == GameState.PLAYING : "松开后重新按下 Enter 应开始下一回合";
                    assert session.getRoundNumber() == 2;
                } finally {
                    canvas.shutdown();
                }
            });
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("等待画布测试时被中断", exception);
        } catch (InvocationTargetException exception) {
            throw new AssertionError("画布测试失败", exception.getCause());
        }
    }

    /**
     * 构造交给画布键盘监听器的按键事件。
     *
     * @param canvas 事件来源画布
     * @param eventType 按下或松开的事件类型
     * @param keyCode 按键编码
     * @return 构造的键盘事件
     */
    private static KeyEvent arenaKeyEvent(ArenaCanvas canvas, int eventType, int keyCode) {
        return new KeyEvent(canvas, eventType, 0L, 0, keyCode, KeyEvent.CHAR_UNDEFINED);
    }

    /**
     * 读取画布内部状态，供回归测试控制计时与检查战斗输入。
     *
     * @param canvas 待检查的画布
     * @param fieldName 字段名
     * @param fieldType 字段类型
     * @param <T> 字段值类型
     * @return 指定字段的值
     * @throws AssertionError 如果无法读取指定字段
     */
    private static <T> T readCanvasField(ArenaCanvas canvas, String fieldName, Class<T> fieldType) {
        try {
            Field field = ArenaCanvas.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            return fieldType.cast(field.get(canvas));
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("无法读取画布字段 " + fieldName, exception);
        }
    }

    /**
     * 验证窗口尺寸、HUD 高度、界面流程状态枚举以及结算事件元数据契约。
     */
    private static void testUiLayoutAndStateContracts() {
        assert GameConfig.WINDOW_WIDTH == 960 : "主窗口宽度应为 960";
        assert GameConfig.HUD_HEIGHT == 48 : "底部 HUD 高度应为 48";
        assert GameConfig.WINDOW_HEIGHT == 648 : "主窗口总高度应为 648";
        assert GameState.values().length == 5 : "游戏状态机应包含 5 个核心状态";

        GameEvent matchEnded = GameEvent.matchEnded(Team.BLUE, "蓝方以 2:0 获胜");
        assert matchEnded.getType() == GameEventType.MATCH_ENDED : "对局结束事件类型不匹配";
        assert matchEnded.getTeam() == Team.BLUE : "获胜阵营应为蓝方";
        assert matchEnded.getDetail() != null && !matchEnded.getDetail().isEmpty() : "结算事件应保留描述文本";
    }

    /** 验证弹簧收敛、响应冲量，以及重置时消除残余速度。 */
    private static void testSpringValue() {
        SpringValue spring = new SpringValue(280, 22);
        spring.setTarget(8);
        for (int frame = 0; frame < 120; frame++) {
            spring.update(GameConfig.FIXED_TIME_STEP);
        }
        assert Math.abs(spring.getValue() - 8) < 0.001 : "弹簧应收敛到设定目标";
        spring.impulse(84);
        assert spring.getVelocity() > 80 : "冲量应直接改变速度";
        spring.update(GameConfig.FIXED_TIME_STEP);
        assert spring.getValue() > 8.5 : "冲量应产生可见位移";
        spring.snapTo(0);
        spring.update(GameConfig.FIXED_TIME_STEP);
        assert spring.getValue() == 0 && spring.getVelocity() == 0 : "重置应将弹簧停稳";
    }

    /** 逐一验证六类特效可通过真实事件总线生成并清理。 */
    private static void testEventEffects() {
        GameEventBus eventBus = new GameEventBus();
        VisualEffectManager effects = new VisualEffectManager();
        eventBus.subscribe(effects);
        Vector2D position = Vector2D.of(350, 220);
        List<GameEvent> events = List.of(
                GameEvent.bulletFired(position, Team.BLUE, "blue"),
                GameEvent.bulletBounced(position, Team.BLUE, "bullet"),
                GameEvent.tankHit(position, Team.RED, "bullet", "red"),
                GameEvent.tankDestroyed(position, Team.RED, "bullet", "red"),
                GameEvent.powerUpSpawned(position, PowerUpType.SHIELD),
                GameEvent.powerUpPicked(position, Team.BLUE, "blue", PowerUpType.TRIPLE_SHOT));
        for (GameEvent event : events) {
            eventBus.publish(event);
            assert effects.getActiveEffectCount() > 0 : "应生成事件特效 " + event.getType();
            effects.update(GameConfig.FIXED_TIME_STEP);
            if (event.getType() == GameEventType.BULLET_BOUNCED
                    || event.getType() == GameEventType.TANK_HIT
                    || event.getType() == GameEventType.TANK_DESTROYED) {
                assert Math.abs(effects.getShakeOffset().getX()) > 0.1 : "碰撞应产生横向抖动";
                assert Math.abs(effects.getShakeOffset().getY()) > 0.1 : "碰撞应产生纵向抖动";
            }
            for (int frame = 0; frame < 240; frame++) {
                effects.update(GameConfig.FIXED_TIME_STEP);
            }
            assert effects.getActiveEffectCount() == 0 : "特效到期后应被移除 " + event.getType();
            assert effects.getShakeOffset().equals(Vector2D.of(0, 0)) : "相机应回到原点";
        }
        eventBus.publish(GameEvent.tankDestroyed(position, Team.RED, "bullet", "red"));
        effects.update(GameConfig.FIXED_TIME_STEP);
        effects.clear();
        assert effects.getActiveEffectCount() == 0 : "清空应立即移除特效";
        assert effects.getShakeOffset().equals(Vector2D.of(0, 0)) : "清空应立即重置相机";
    }

    /** 验证快照列表防御性复制、完整离屏绘制及白闪不影响战况栏。 */
    private static void testSceneRendering() {
        List<Vector2D> trail = new ArrayList<>(List.of(Vector2D.of(240, 150), Vector2D.of(270, 180)));
        BulletVisualState bullet = new BulletVisualState("bullet", Team.BLUE, Vector2D.of(310, 180),
                Vector2D.of(1, 0), trail, 3);
        trail.clear();
        assert bullet.trailPoints().size() == 2 : "轨迹应保留不可变的副本";

        List<RectBounds> walls = new ArrayList<>(List.of(new RectBounds(120, 120, 40, 40)));
        TankVisualState tank = new TankVisualState("blue", Team.BLUE, Vector2D.of(220, 280),
                0.5, 0.8, 3, 3, 1, true, 2, 2.5, 0, 3, null, true);
        List<PowerUpVisualState> powerUps = List.of(
                new PowerUpVisualState("shield", PowerUpType.SHIELD, Vector2D.of(470, 300), 0),
                new PowerUpVisualState("speed", PowerUpType.SPEED_BOOST, Vector2D.of(523, 300), 1),
                new PowerUpVisualState("triple", PowerUpType.TRIPLE_SHOT, Vector2D.of(576, 300), 2));
        HudVisualState hud = new HudVisualState("人机对战", "第 1 回合",
                3, 3, 1, 0, 2, 3, 0, 1, 65.2, null, false);
        ArenaRenderSnapshot snapshot = new ArenaRenderSnapshot(walls, List.of(tank),
                List.of(bullet), powerUps, hud, 0.5);
        walls.clear();
        assert snapshot.walls().size() == 1 : "墙体列表应保留不可变的副本";

        BufferedImage image = new BufferedImage(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            ArenaSceneRenderer renderer = new ArenaSceneRenderer();
            VisualEffectManager effects = new VisualEffectManager();
            renderer.render(graphics, snapshot, effects);
            assert image.getRGB(140, 140) == ArenaTheme.WALL_FACE.getRGB() : "应绘制墙体正面";
            assert image.getRGB(310, 180) == ArenaTheme.BULLET_CORE.getRGB() : "应绘制白色弹头";
            assert (image.getRGB(20, 80) >>> 24) == 255 : "应绘制不透明背景";
            int arenaPixel = image.getRGB(20, 80);
            int hudPixel = image.getRGB(894, 645);
            assert hudPixel == ArenaTheme.HUD_BACKGROUND.getRGB() : "应绘制战况栏";

            effects.onEvent(GameEvent.tankDestroyed(Vector2D.of(380, 390), Team.RED, "bullet", "red"));
            renderer.render(graphics, snapshot, effects);
            assert image.getRGB(20, 80) != arenaPixel : "击毁时应叠加全场白闪";
            assert image.getRGB(894, 645) == hudPixel : "白闪不应盖到战况栏";

            effects.update(2 * GameConfig.FIXED_TIME_STEP);
            BufferedImage overlay = new BufferedImage(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D overlayGraphics = overlay.createGraphics();
            try {
                effects.renderPostOverlay(overlayGraphics);
                assert overlay.getRGB(20, 80) == 0 : "两帧后应移除击毁白闪";
            } finally {
                overlayGraphics.dispose();
            }
        } finally {
            graphics.dispose();
        }
    }

    /** 验证选单首尾回绕以及对战配置和地图的双向循环。 */
    private static void testMenuNavigationAndOptions() {
        PersonaMenuPanel menu = new PersonaMenuPanel();
        assert menu.getPreferredSize().width == GameConfig.WINDOW_WIDTH : "菜单宽度应与窗口一致";
        assert menu.getPreferredSize().height == GameConfig.WINDOW_HEIGHT : "菜单高度应与窗口一致";
        assert menu.isFocusable() : "菜单应能接收键盘焦点";
        assert menu.getSelectedAction() == MenuAction.START_BATTLE : "默认应选中开始对战";
        menu.moveSelection(-1);
        assert menu.getSelectedAction() == MenuAction.EXIT : "向上越过首项应回绕到退出游戏";
        menu.moveSelection(1);
        assert menu.getSelectedAction() == MenuAction.START_BATTLE : "向下越过末项应回绕到开始对战";

        menu.moveSelection(1);
        assert menu.getSelectedAction() == MenuAction.SELECT_MODE : "第二项应为模式与难度";
        menu.cycleOption(1);
        assert menu.getSelectedDifficulty() == AiDifficulty.HARD : "首次切换应增加人机难度";
        menu.cycleOption(1);
        assert menu.getSelectedMode() == GameMode.PVE_ONE_VS_MANY : "达到最高难度后应进入下一模式";
        assert menu.getSelectedDifficulty() == AiDifficulty.EASY : "下一人机模式应从简单开始";
        menu.cycleOption(3);
        assert menu.getSelectedMode() == GameMode.PVP_LOCAL : "人机组合之后应进入双人同屏";
        menu.cycleOption(1);
        assert menu.getSelectedMode() == GameMode.PVE_ONE_VS_ONE : "双人同屏之后应回绕到首个人机模式";
        assert menu.getSelectedDifficulty() == AiDifficulty.EASY : "回绕后应选择首个难度";
        menu.cycleOption(-1);
        assert menu.getSelectedMode() == GameMode.PVP_LOCAL : "反向循环也应跨过模式边界";

        menu.moveSelection(1);
        assert menu.getSelectedAction() == MenuAction.SELECT_MAP : "第三项应为战术地图";
        menu.cycleOption(1);
        assert menu.getSelectedMapName().equals("02_ricochet_hall 跳弹回廊") : "向后切换应选中跳弹回廊";
        menu.cycleOption(-2);
        assert menu.getSelectedMapName().equals("04_twin_pillars 双柱阵地") : "地图应支持反向回绕";
        menu.cycleOption(1);
        assert menu.getSelectedMapName().equals("01_crossfire 交叉火力") : "末尾地图应回绕到第一张";
    }

    /** 验证确认事件携带当前配置，且预告信关闭操作不会确认菜单入口。 */
    private static void testMenuConfirmation() {
        PersonaMenuPanel menu = new PersonaMenuPanel();
        menu.moveSelection(1);
        menu.cycleOption(2);
        menu.moveSelection(1);
        menu.cycleOption(1);
        List<MenuAction> received = new ArrayList<>();
        menu.setMenuListener((action, mode, difficulty, mapName) -> {
            received.add(action);
            assert mode == GameMode.PVE_ONE_VS_MANY : "回调应收到选定模式";
            assert difficulty == AiDifficulty.EASY : "回调应收到选定人机难度";
            assert mapName.equals("02_ricochet_hall 跳弹回廊") : "回调应收到选定地图";
        });
        menu.confirmSelection();
        assert received.equals(List.of(MenuAction.SELECT_MAP)) : "确认应发送一次当前入口事件";
        assert menu.getStatusToast().contains(menu.getSelectedMapName()) : "确认提示应显示选中的地图";
        menu.triggerCallingCard();
        menu.moveSelection(1);
        assert menu.getSelectedAction() == MenuAction.SELECT_MAP : "预告信打开时应保留选中入口";
        menu.confirmSelection();
        assert !menu.isCallingCardActive() : "模态预告信应接受确认键关闭";
        assert received.size() == 1 : "关闭预告信不应发送菜单确认事件";
        menu.stepSimulation(3.0);
        assert menu.getStatusToast().isEmpty() : "确认提示应在限时结束后清除";
    }

    /** 验证窗口按键和缩放后的鼠标命中区域可以操作菜单和预告信。 */
    private static void testMenuInputBindings() {
        PersonaMenuPanel menu = new PersonaMenuPanel();
        menu.setSize(GameConfig.WINDOW_WIDTH / 2, GameConfig.WINDOW_HEIGHT / 2);
        invokeMenuKey(menu, KeyEvent.VK_S);
        invokeMenuKey(menu, KeyEvent.VK_D);
        assert menu.getSelectedAction() == MenuAction.SELECT_MODE : "S 键应向下选择";
        assert menu.getSelectedDifficulty() == AiDifficulty.HARD : "D 键应切换当前难度";
        invokeMenuKey(menu, KeyEvent.VK_E);
        assert menu.isCallingCardActive() : "E 键应打开预告信";
        invokeMenuKey(menu, KeyEvent.VK_ESCAPE);
        assert !menu.isCallingCardActive() : "ESC 键应关闭预告信";

        menu.dispatchEvent(new MouseEvent(menu, MouseEvent.MOUSE_MOVED, 0, 0, 70, 170, 0, false));
        assert menu.getSelectedAction() == MenuAction.SELECT_MAP : "鼠标应命中缩放后的地图条带";
        menu.dispatchEvent(new MouseEvent(menu, MouseEvent.MOUSE_CLICKED, 0, 0, 70, 170, 1, false,
                MouseEvent.BUTTON1));
        assert menu.getStatusToast().contains(menu.getSelectedMapName()) : "点击条带应确认当前选项";
        menu.dispatchEvent(new MouseEvent(menu, MouseEvent.MOUSE_CLICKED, 0, 0, 387, 31, 1, false,
                MouseEvent.BUTTON1));
        assert menu.isCallingCardActive() : "点击右上五角星应打开预告信";
        menu.dispatchEvent(new MouseEvent(menu, MouseEvent.MOUSE_CLICKED, 0, 0, 200, 200, 1, false,
                MouseEvent.BUTTON1));
        assert !menu.isCallingCardActive() : "点击卡片画布应关闭预告信";
    }

    /**
     * 在离屏测试中调用一个已注册的 Swing 窗口按键。
     * @param menu 菜单组件
     * @param keyCode 按键编号
     */
    private static void invokeMenuKey(PersonaMenuPanel menu, int keyCode) {
        Object key = menu.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(keyCode, 0));
        assert key != null : "窗口按键应有绑定";
        menu.getActionMap().get(key).actionPerformed(new ActionEvent(menu, ActionEvent.ACTION_PERFORMED, "test"));
    }

    /** 验证预告信扫屏动画、完整离屏绘制以及关闭后恢复菜单画面。 */
    private static void testCallingCardRendering() {
        PersonaMenuPanel menu = new PersonaMenuPanel();
        PersonaMenuPanel normal = new PersonaMenuPanel();
        BufferedImage initialMenu = renderMenu(menu);
        assert initialMenu.getRGB(20, 20) != initialMenu.getRGB(530, 72) : "菜单应包含不同颜色的图层";
        menu.triggerCallingCard();
        assert menu.isCallingCardActive() : "触发后应进入预告信状态";
        BufferedImage openingCard = renderMenu(menu);
        for (int frame = 0; frame < 36; frame++) {
            menu.stepSimulation(GameConfig.FIXED_TIME_STEP);
            normal.stepSimulation(GameConfig.FIXED_TIME_STEP);
        }
        BufferedImage fullCard = renderMenu(menu);
        assert countMenuPixelChanges(openingCard, fullCard) > 4000 : "时间步应推进预告信扫屏";
        assert countMenuPixelChanges(renderMenu(normal), fullCard) > 4000 : "完整预告信应明显区别于菜单";

        menu.dismissCallingCard();
        assert !menu.isCallingCardActive() : "关闭后应离开预告信状态";
        for (int frame = 0; frame < 90; frame++) {
            menu.stepSimulation(GameConfig.FIXED_TIME_STEP);
            normal.stepSimulation(GameConfig.FIXED_TIME_STEP);
        }
        assert countMenuPixelChanges(renderMenu(normal), renderMenu(menu)) == 0 : "扫屏收回后应恢复菜单画面";
    }

    /**
     * 将菜单绘制到透明离屏画布并检查采样点已被填充。
     * @param menu 待绘制菜单
     * @return 绘制后的图像
     */
    private static BufferedImage renderMenu(PersonaMenuPanel menu) {
        BufferedImage image = new BufferedImage(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            menu.renderTo(graphics);
        } finally {
            graphics.dispose();
        }
        for (int y = 0; y < image.getHeight(); y += 8) {
            for (int x = 0; x < image.getWidth(); x += 8) {
                assert image.getRGB(x, y) >>> 24 == 255 : "菜单应覆盖整个离屏画布";
            }
        }
        return image;
    }

    /**
     * 在两个菜单画面中以相同网格采样并统计变化。
     * @param first 第一张菜单画面
     * @param second 第二张菜单画面
     * @return 颜色不相同的采样点数量
     */
    private static int countMenuPixelChanges(BufferedImage first, BufferedImage second) {
        int differences = 0;
        for (int y = 0; y < first.getHeight(); y += 8) {
            for (int x = 0; x < first.getWidth(); x += 8) {
                if (first.getRGB(x, y) != second.getRGB(x, y)) {
                    differences++;
                }
            }
        }
        return differences;
    }

    /** 验证必填文本与 CSV 损坏行校验，以及本地双人难度省略和单行转义。 */
    private static void testScoreRecordRequiredText() {
        String[][] invalidFields = {{" \t", "Map", "Time"}, {"Player", "", "Time"}, {"Player", "Map", "\r\n"}};
        for (String[] invalid : invalidFields) {
            boolean rejected = false;
            try {
                new ScoreRecord(invalid[0], GameMode.PVP_LOCAL, null, invalid[1], Team.BLUE, 2, 0, 1, invalid[2]);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            assert rejected : "战绩构造器应拒绝任一空白必填文本";
        }

        assert ScoreRecord.fromCsvLine(",PVP_LOCAL,,m,BLUE,2,0,1,t") == null : "应拒绝空玩家名";
        assert ScoreRecord.fromCsvLine("a,PVP_LOCAL,,\"  \",BLUE,2,0,1,t") == null : "应拒绝带引号的空白地图名";
        assert ScoreRecord.fromCsvLine("a,PVP_LOCAL,,m,BLUE,2,0,1,\t") == null : "应拒绝空白记录时间";
        assert ScoreRecord.fromCsvLine("a,PVP_LOCAL,,m,BLUE,0,99,1,t") == null : "应拒绝胜方与比分矛盾的损坏行";

        ScoreRecord source = new ScoreRecord("A, \"B\"", GameMode.PVP_LOCAL, null, "Map\r\nNorth\rEast\nSide",
                Team.BLUE, 2, 0, 1, "Time");
        ScoreRecord decoded = ScoreRecord.fromCsvLine(source.toCsvLine());
        assert decoded != null && decoded.getDifficulty() == null : "本地双人战绩允许省略难度";
        assert decoded.getPlayerName().equals(source.getPlayerName()) : "CSV 应保留文本内逗号和双引号";
        assert decoded.getMapName().equals("Map North East Side") : "每个换行应归一化为一个空格";
    }

    /** 验证本地 CSV 战绩仓库的保存、排序、容错读取与清空行为。 */
    private static void testFileScoreRepository() {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("tankarena-score-test-");
            Path scoreFile = tempDir.resolve("nested").resolve("scores.csv");
            FileScoreRepository repository = new FileScoreRepository(scoreFile);

            assert repository.findAll().isEmpty() : "不存在的战绩文件应返回空列表";

            ScoreRecord slowWin = new ScoreRecord("Slow", GameMode.PVE_ONE_VS_ONE, AiDifficulty.EASY,
                    "01_crossfire 交叉火力", Team.BLUE, 2, 1, 95.5, "12-16 18:00");
            ScoreRecord fastSweep = new ScoreRecord("Ace", GameMode.PVE_ONE_VS_MANY, AiDifficulty.HARD,
                    "03_fortress_core 装甲堡垒", Team.BLUE, 2, 0, 48.2, "12-16 19:00");
            ScoreRecord slowerSweep = new ScoreRecord("Runner", GameMode.PVP_LOCAL, null,
                    "02_ricochet_hall 跳弹回廊", Team.RED, 0, 2, 62.0, "12-16 19:10");

            repository.save(slowWin);
            repository.save(fastSweep);
            repository.save(slowerSweep);

            // 注入损坏行与无效字段，验证读取时自动跳过而不崩溃。
            String extraLines = "\nplayerName,mode,difficulty,mapName,winner,blueRounds,redRounds,durationSeconds,recordedAt\n"
                    + "corrupted,line,missing,columns\n"
                    + "BadMode,UNKNOWN_MODE,EASY,Map,BLUE,2,0,30.0,12-16 20:00\n";
            Files.writeString(scoreFile, Files.readString(scoreFile, StandardCharsets.UTF_8) + extraLines,
                    StandardCharsets.UTF_8);

            FileScoreRepository reloaded = new FileScoreRepository(scoreFile);
            List<ScoreRecord> all = reloaded.findAll();
            assert all.size() == 3 : "应仅加载 3 条合法战绩并忽略损坏行";

            List<ScoreRecord> topTwo = reloaded.findTopRecords(2);
            assert topTwo.size() == 2 : "findTopRecords 应按上限截断";
            assert topTwo.get(0).getPlayerName().equals("Ace") : "净胜 2 局且用时更短者应排第一";
            assert topTwo.get(1).getPlayerName().equals("Runner") : "净胜 2 局但用时较长者应排第二";
            assert reloaded.findTopRecords(0).isEmpty() : "非正数上限应返回空列表";

            reloaded.clear();
            assert reloaded.findAll().isEmpty() : "清空后应返回空战绩列表";
        } catch (IOException exception) {
            throw new AssertionError("临时目录测试战绩存储失败", exception);
        } finally {
            if (tempDir != null) {
                try (var paths = Files.walk(tempDir)) {
                    paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // 清理临时目录失败时忽略
                        }
                    });
                } catch (IOException ignored) {
                    // 遍历清理临时目录失败时忽略
                }
            }
        }
    }

    /** 验证暂停覆盖层与回合/整场结算覆盖层的离屏绘制与按钮命中判定。 */
    private static void testOverlaysRenderingAndHitTest() {
        PauseOverlayRenderer pauseRenderer = new PauseOverlayRenderer();
        PauseOverlayState pauseState = new PauseOverlayState("1v1 人机对战", "01_crossfire 交叉火力",
                "第 1 / 3 回合", 1, 0, 42.3, 0);
        BufferedImage pauseImage = new BufferedImage(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D pauseGraphics = pauseImage.createGraphics();
        try {
            pauseRenderer.render(pauseGraphics, pauseState, 0.5);
        } finally {
            pauseGraphics.dispose();
        }
        assert hasColorVariation(pauseImage) : "暂停覆盖层应绘制可见图形";
        assert pauseRenderer.hitTest(700, 250) == PauseOverlayAction.RESUME : "应命中继续游戏按钮";
        assert pauseRenderer.hitTest(680, 490) == PauseOverlayAction.RETURN_TO_MENU : "应命中返回主菜单按钮";
        assert pauseRenderer.hitTest(10, 10) == null : "空白区域不应命中暂停操作";

        ResultOverlayRenderer resultRenderer = new ResultOverlayRenderer();
        for (boolean matchOver : new boolean[]{false, true}) {
            ResultOverlayState resultState = new ResultOverlayState(matchOver, Team.BLUE,
                    matchOver ? 2 : 1, 1, "1v多 人机对战 · 困难", "03_fortress_core 装甲堡垒",
                    88.6, 9, 4, "蓝方胜利", "战报副标题", 1);
            BufferedImage resultImage = new BufferedImage(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D resultGraphics = resultImage.createGraphics();
            try {
                resultRenderer.render(resultGraphics, resultState, 0.8);
            } finally {
                resultGraphics.dispose();
            }
            assert hasColorVariation(resultImage) : "结算覆盖层应绘制可见图形";
        }
        assert resultRenderer.hitTest(240, 554) == ResultOverlayAction.PRIMARY_CONTINUE : "应命中主继续操作";
        assert resultRenderer.hitTest(480, 561) == ResultOverlayAction.LEADERBOARD : "应命中排行榜按钮";
        assert resultRenderer.hitTest(10, 10) == null : "空白区域不应命中结算操作";
    }

    /** 验证排行榜、操作手册与战前部署面板的状态切换与离屏绘制。 */
    private static void testNewPanelsRenderingAndState() {
        LeaderboardPanel leaderboard = new LeaderboardPanel();
        leaderboard.setSize(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT);
        leaderboard.setRecords(List.of(
                new ScoreRecord("Alpha", GameMode.PVE_ONE_VS_ONE, AiDifficulty.HARD,
                        "01_crossfire 交叉火力", Team.BLUE, 2, 0, 50.0, "12-16 20:00"),
                new ScoreRecord("Beta", GameMode.PVP_LOCAL, null,
                        "02_ricochet_hall 跳弹回廊", Team.RED, 1, 2, 70.0, "12-16 20:05")));
        assert leaderboard.getFilteredRecords().size() == 2 : "默认全部筛选应包含两条战绩";
        leaderboard.setActiveFilter(GameMode.PVP_LOCAL);
        assert leaderboard.getActiveFilter() == GameMode.PVP_LOCAL : "筛选条件应切换为双人同屏";
        assert leaderboard.getFilteredRecords().size() == 1 : "筛选后应只保留双人同屏战绩";

        BufferedImage leaderboardImg = new BufferedImage(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D lbGraphics = leaderboardImg.createGraphics();
        try {
            leaderboard.renderScene(lbGraphics);
        } finally {
            lbGraphics.dispose();
        }
        assert hasColorVariation(leaderboardImg) : "排行榜离屏场景应包含丰富像素";

        ControlsManualPanel manual = new ControlsManualPanel();
        manual.setSize(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT);
        manual.stepAnimation(0.5);
        assert manual.hitsBackButton(180, 600) : "应命中操作手册返回按钮";
        assert !manual.hitsBackButton(10, 10) : "手册左上角空白不应命中返回按钮";
        BufferedImage manualImg = new BufferedImage(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D manualGraphics = manualImg.createGraphics();
        try {
            manual.renderScene(manualGraphics);
        } finally {
            manualGraphics.dispose();
        }
        assert hasColorVariation(manualImg) : "操作手册离屏场景应包含丰富像素";

        BattleSetupPanel setup = new BattleSetupPanel();
        setup.setSize(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT);
        setup.setMode(GameMode.PVE_ONE_VS_MANY);
        setup.setDifficulty(AiDifficulty.HARD);
        setup.setSelectedMapIndex(1);
        BattleSetupSelection selection = setup.getSelection();
        assert selection.getMode() == GameMode.PVE_ONE_VS_MANY : "部署快照应保留选定模式";
        assert selection.getDifficulty() == AiDifficulty.HARD : "部署快照应保留选定难度";
        assert selection.getMap().getMapId().equals("02_ricochet_hall") : "部署快照应保留选定地图";

        BufferedImage setupImg = new BufferedImage(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D setupGraphics = setupImg.createGraphics();
        try {
            setup.renderScene(setupGraphics);
        } finally {
            setupGraphics.dispose();
        }
        assert hasColorVariation(setupImg) : "战前部署离屏场景应包含丰富像素";
    }

    /**
     * 检查图像采样网格中是否至少存在两种不同像素，确认非空白渲染。
     * @param image 待检查的离屏图像
     * @return 存在颜色变化返回 {@code true}
     */
    private static boolean hasColorVariation(BufferedImage image) {
        int baseline = image.getRGB(0, 0);
        for (int y = 0; y < image.getHeight(); y += 16) {
            for (int x = 0; x < image.getWidth(); x += 16) {
                if (image.getRGB(x, y) != baseline) {
                    return true;
                }
            }
        }
        return false;
    }
}
