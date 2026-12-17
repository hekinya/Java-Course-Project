package com.tankarena.ai;

import com.tankarena.config.AiDifficulty;
import com.tankarena.controller.ControlCommand;
import com.tankarena.controller.TankController;
import com.tankarena.engine.GameWorld;
import com.tankarena.map.ArenaMap;
import com.tankarena.model.Tank;

import java.util.Objects;

/**
 * 人机 AI 坦克控制器实现。
 * 实现 {@link TankController} 接口并将决策委托给可动态替换的 {@link AiStrategy}，
 * 支持在运行时无缝切换简单、普通与困难三档人机策略。
 */
public final class AiController implements TankController {

    /** 当前生效的 AI 决策策略，使用 {@code volatile} 保障跨线程切换可见性。 */
    private volatile AiStrategy strategy;

    /**
     * 使用指定的 AI 策略创建人机控制器。
     *
     * @param strategy AI 决策策略，不能为空
     * @throws NullPointerException 如果策略为 {@code null}
     */
    public AiController(AiStrategy strategy) {
        this.strategy = Objects.requireNonNull(strategy, "AI 决策策略不能为空");
    }

    /**
     * 根据难度枚举与当前战术地图创建对应档位的人机控制器。
     *
     * @param difficulty 人机难度枚举，不能为空
     * @param map 当前对局使用的战术地图，不能为空
     * @return 配置好对应策略的人机控制器
     * @throws NullPointerException 如果难度或地图为 {@code null}
     */
    public static AiController forDifficulty(AiDifficulty difficulty, ArenaMap map) {
        Objects.requireNonNull(difficulty, "人机难度不能为空");
        Objects.requireNonNull(map, "战术地图不能为空");
        AiStrategy selected = switch (difficulty) {
            case EASY -> new EasyAiStrategy(map);
            case NORMAL -> new NormalAiStrategy(map);
            case HARD -> new HardAiStrategy(map);
        };
        return new AiController(selected);
    }

    /**
     * 在运行时动态替换当前 AI 策略。
     *
     * @param strategy 新的 AI 决策策略，不能为空
     * @throws NullPointerException 如果新策略为 {@code null}
     */
    public void setStrategy(AiStrategy strategy) {
        this.strategy = Objects.requireNonNull(strategy, "AI 决策策略不能为空");
    }

    /**
     * 获取当前正在使用的 AI 决策策略。
     *
     * @return 当前 AI 策略
     */
    public AiStrategy getStrategy() {
        return strategy;
    }

    /**
     * 委托当前 {@link AiStrategy} 生成本帧的人机控制指令。
     *
     * @param self 当前被控制的 AI 坦克，不能为空
     * @param world 当前战场世界容器，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @return 本帧生成的控制指令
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
        return strategy.computeCommand(self, world, deltaSeconds);
    }
}
