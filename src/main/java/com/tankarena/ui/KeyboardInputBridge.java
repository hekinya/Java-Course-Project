package com.tankarena.ui;

import com.tankarena.controller.InputState;
import com.tankarena.controller.PlayerController;

import java.awt.event.KeyEvent;

/**
 * 键盘输入桥接器，负责将 Swing 键盘事件翻译为框架无关的 {@link InputState} 快照。
 * 玩家一使用 {@code W/S/A/D} 移动与 {@code J} 开火；
 * 玩家二使用方向键移动，并使用 {@code Enter}、小键盘 {@code 0}、{@code /} 或右 {@code Shift} 开火。
 */
public final class KeyboardInputBridge {

    /** 玩家一上移键（W）是否按下。 */
    private boolean playerOneUp;

    /** 玩家一下移键（S）是否按下。 */
    private boolean playerOneDown;

    /** 玩家一左移键（A）是否按下。 */
    private boolean playerOneLeft;

    /** 玩家一右移键（D）是否按下。 */
    private boolean playerOneRight;

    /** 玩家一开火键（J）是否按下。 */
    private boolean playerOneFire;

    /** 玩家二上移键（↑）是否按下。 */
    private boolean playerTwoUp;

    /** 玩家二下移键（↓）是否按下。 */
    private boolean playerTwoDown;

    /** 玩家二左移键（←）是否按下。 */
    private boolean playerTwoLeft;

    /** 玩家二右移键（→）是否按下。 */
    private boolean playerTwoRight;

    /** 玩家二 Enter 开火键是否按下。 */
    private boolean playerTwoFireEnter;

    /** 玩家二小键盘 0 开火键是否按下。 */
    private boolean playerTwoFireNumpadZero;

    /** 玩家二斜杠开火键是否按下。 */
    private boolean playerTwoFireSlash;

    /** 玩家二右 Shift 开火键是否按下。 */
    private boolean playerTwoFireRightShift;

    /**
     * 创建键盘输入桥接器，所有按键初始均为未按下状态。
     */
    public KeyboardInputBridge() {
    }

    /**
     * 处理 Swing 按键按下事件，将对应按键标记为已按下。
     *
     * @param event 键盘事件，若为 {@code null} 则忽略
     */
    public void handleKeyPressed(KeyEvent event) {
        if (event == null) {
            return;
        }
        handleKeyCode(event.getKeyCode(), event.getKeyLocation(), true);
    }

    /**
     * 处理 Swing 按键释放事件，将对应按键标记为已释放。
     *
     * @param event 键盘事件，若为 {@code null} 则忽略
     */
    public void handleKeyReleased(KeyEvent event) {
        if (event == null) {
            return;
        }
        handleKeyCode(event.getKeyCode(), event.getKeyLocation(), false);
    }

    /**
     * 根据键码、按键位置与按下状态更新内部按键记录（支持脱离 Swing 组件的单元测试）。
     *
     * @param keyCode 键码
     * @param keyLocation 按键位置（用于区分左右 Shift）
     * @param pressed 是否处于按下状态
     */
    public void handleKeyCode(int keyCode, int keyLocation, boolean pressed) {
        switch (keyCode) {
            case KeyEvent.VK_W -> playerOneUp = pressed;
            case KeyEvent.VK_S -> playerOneDown = pressed;
            case KeyEvent.VK_A -> playerOneLeft = pressed;
            case KeyEvent.VK_D -> playerOneRight = pressed;
            case KeyEvent.VK_J -> playerOneFire = pressed;
            case KeyEvent.VK_UP -> playerTwoUp = pressed;
            case KeyEvent.VK_DOWN -> playerTwoDown = pressed;
            case KeyEvent.VK_LEFT -> playerTwoLeft = pressed;
            case KeyEvent.VK_RIGHT -> playerTwoRight = pressed;
            case KeyEvent.VK_ENTER -> playerTwoFireEnter = pressed;
            case KeyEvent.VK_NUMPAD0 -> playerTwoFireNumpadZero = pressed;
            case KeyEvent.VK_SLASH -> playerTwoFireSlash = pressed;
            case KeyEvent.VK_SHIFT -> {
                if (keyLocation == KeyEvent.KEY_LOCATION_RIGHT) {
                    playerTwoFireRightShift = pressed;
                }
            }
            default -> {
                // 忽略未映射按键
            }
        }
    }

    /**
     * 构建玩家一当前的不可变输入状态快照。
     *
     * @return 玩家一输入状态快照
     */
    public InputState buildPlayerOneInput() {
        return new InputState(
                playerOneUp,
                playerOneDown,
                playerOneLeft,
                playerOneRight,
                playerOneFire
        );
    }

    /**
     * 构建玩家二当前的不可变输入状态快照。
     *
     * @return 玩家二输入状态快照
     */
    public InputState buildPlayerTwoInput() {
        boolean firing = playerTwoFireEnter
                || playerTwoFireNumpadZero
                || playerTwoFireSlash
                || playerTwoFireRightShift;
        return new InputState(
                playerTwoUp,
                playerTwoDown,
                playerTwoLeft,
                playerTwoRight,
                firing
        );
    }

    /**
     * 将当前按键状态同步至玩家控制器，空控制器将被安全忽略。
     *
     * @param playerOne 玩家一控制器，可为 {@code null}
     * @param playerTwo 玩家二控制器，可为 {@code null}（人机模式下为空）
     */
    public void syncControllers(PlayerController playerOne, PlayerController playerTwo) {
        if (playerOne != null) {
            playerOne.updateInput(buildPlayerOneInput());
        }
        if (playerTwo != null) {
            playerTwo.updateInput(buildPlayerTwoInput());
        }
    }

    /**
     * 清除全部按键记录，用于窗口失焦、暂停或回合切换时防止按键粘连。
     */
    public void clearAll() {
        playerOneUp = false;
        playerOneDown = false;
        playerOneLeft = false;
        playerOneRight = false;
        playerOneFire = false;
        playerTwoUp = false;
        playerTwoDown = false;
        playerTwoLeft = false;
        playerTwoRight = false;
        playerTwoFireEnter = false;
        playerTwoFireNumpadZero = false;
        playerTwoFireSlash = false;
        playerTwoFireRightShift = false;
    }
}
