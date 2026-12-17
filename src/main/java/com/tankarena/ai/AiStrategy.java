package com.tankarena.ai;

import com.tankarena.controller.ControlCommand;
import com.tankarena.engine.GameWorld;
import com.tankarena.model.Tank;

/**
 * 人机 AI 决策策略接口（策略模式）。
 * 不同难度的人机（简单、普通、困难）分别实现本接口，供 {@link AiController} 在运行时透明委托与动态切换。
 */
@FunctionalInterface
public interface AiStrategy {

    /**
     * 根据自身状态、战场环境与时间步长，计算当前帧的 AI 操控指令。
     *
     * @param self 当前由 AI 控制的坦克，不能为空
     * @param world 当前战场世界容器，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @return 生成的单帧控制指令，不应返回 {@code null}
     */
    ControlCommand computeCommand(Tank self, GameWorld world, double deltaSeconds);
}
