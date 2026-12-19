package com.tankarena.ui;

import com.tankarena.controller.InputState;

import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.Set;

/**
 * 将 Swing 键盘事件翻译为框架无关的
 * {@link InputState} 快照：P1 使用 WASD 移动与 J 开火，P2 使用方向键移动与
 * Enter、小键盘 0、/、右 Shift 开火，从而让 controller 包继续与 AWT/Swing 解耦。
 */
public final class KeyboardInput extends KeyAdapter {

    /** 当前所有按下的按键编码集合（Shift 键单独按左右位置追踪）。 */
    private final Set<Integer> pressedKeys = new HashSet<>();

    /** 右 Shift 是否处于按下状态（左 Shift 不用于开火，避免误触）。 */
    private boolean rightShiftPressed;

    /**
     * 创建处于空闲状态的键盘输入翻译器。
     */
    public KeyboardInput() {
    }

    /**
     * 记录按下的按键编码；右 Shift 单独按按键位置判定。
     *
     * @param event 键盘按下事件
     */
    @Override
    public void keyPressed(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.VK_SHIFT) {
            if (event.getKeyLocation() == KeyEvent.KEY_LOCATION_RIGHT) {
                rightShiftPressed = true;
            }
            return;
        }
        pressedKeys.add(event.getKeyCode());
    }

    /**
     * 记录松开的按键编码；右 Shift 单独按按键位置判定。
     *
     * @param event 键盘松开事件
     */
    @Override
    public void keyReleased(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.VK_SHIFT) {
            if (event.getKeyLocation() == KeyEvent.KEY_LOCATION_RIGHT) {
                rightShiftPressed = false;
            }
            return;
        }
        pressedKeys.remove(event.getKeyCode());
    }

    /**
     * 生成玩家 1 的当前按键快照：WASD 移动与 J 开火。
     *
     * @return 玩家 1 的不可变输入状态
     */
    public InputState getPlayerOneInput() {
        return new InputState(
                pressedKeys.contains(KeyEvent.VK_W),
                pressedKeys.contains(KeyEvent.VK_S),
                pressedKeys.contains(KeyEvent.VK_A),
                pressedKeys.contains(KeyEvent.VK_D),
                pressedKeys.contains(KeyEvent.VK_J)
        );
    }

    /**
     * 生成玩家 2 的当前按键快照：方向键移动，Enter、小键盘 0、/ 或右 Shift 开火。
     *
     * @return 玩家 2 的不可变输入状态
     */
    public InputState getPlayerTwoInput() {
        boolean firing = pressedKeys.contains(KeyEvent.VK_ENTER)
                || pressedKeys.contains(KeyEvent.VK_NUMPAD0)
                || pressedKeys.contains(KeyEvent.VK_SLASH)
                || rightShiftPressed;
        return new InputState(
                pressedKeys.contains(KeyEvent.VK_UP),
                pressedKeys.contains(KeyEvent.VK_DOWN),
                pressedKeys.contains(KeyEvent.VK_LEFT),
                pressedKeys.contains(KeyEvent.VK_RIGHT),
                firing
        );
    }

    /**
     * 清空所有已记录的按键状态，适用于暂停、失焦与回合切换时防止按键粘连。
     */
    public void reset() {
        pressedKeys.clear();
        rightShiftPressed = false;
    }
}
