package com.tankarena.controller;

import com.tankarena.engine.GameWorld;
import com.tankarena.model.Tank;

import java.util.Objects;

/**
 * 面向真人玩家的坦克控制器实现。
 * 仅读取由界面层翻译好的框架无关 {@link InputState} 快照，不直接依赖任何 Swing/AWT 按键类。
 */
public final class PlayerController implements TankController {

    /**
     * 最新的玩家按键输入快照。
     * 使用 {@code volatile} 保证界面事件分发线程写入与游戏主循环线程读取之间的可见性。
     */
    private volatile InputState currentInput;

    /**
     * 创建一个初始为空闲状态的玩家控制器。
     */
    public PlayerController() {
        this(InputState.IDLE);
    }

    /**
     * 使用给定的初始按键状态创建玩家控制器。
     *
     * @param initialInput 初始输入状态快照，不能为空
     * @throws NullPointerException 如果初始输入状态为 {@code null}
     */
    public PlayerController(InputState initialInput) {
        this.currentInput = Objects.requireNonNull(initialInput, "初始输入状态不能为空");
    }

    /**
     * 更新当前玩家的按键输入快照。
     *
     * @param inputState 最新的输入状态快照，不能为空
     * @throws NullPointerException 如果输入状态为 {@code null}
     */
    public void updateInput(InputState inputState) {
        this.currentInput = Objects.requireNonNull(inputState, "输入状态不能为空");
    }

    /**
     * 重置输入为空闲状态，适用于窗口失焦、暂停或回合切换时防止按键粘连。
     */
    public void resetInput() {
        this.currentInput = InputState.IDLE;
    }

    /**
     * 获取当前保存的玩家输入状态快照。
     *
     * @return 当前输入状态快照
     */
    public InputState getCurrentInput() {
        return currentInput;
    }

    /**
     * 将当前玩家按键快照转换为本帧的坦克控制指令。
     *
     * @param self 当前被控制的玩家坦克，不能为空
     * @param world 当前战场世界容器，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @return 对应的移动与开火控制指令
     * @throws NullPointerException 如果坦克或战场世界为 {@code null}
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    @Override
    public ControlCommand decide(Tank self, GameWorld world, double deltaSeconds) {
        Objects.requireNonNull(self, "被控制的坦克不能为空");
        Objects.requireNonNull(world, "战场世界不能为空");
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间步长必须为非负有限数值");
        }

        // 读取一次不可变快照，确保单帧内移动方向与开火状态来自同一份输入。
        InputState snapshot = currentInput;
        return ControlCommand.of(snapshot.toDirection(), snapshot.isFiring());
    }
}
