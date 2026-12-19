package com.tankarena.engine;

import com.tankarena.config.GameConfig;

import java.util.Objects;

/**
 * 根据调用方传入的单调时钟累计经过时间，按固定时间步长调度游戏更新。
 */
public final class GameLoop {

    /** 单帧允许累加的最大真实时间（秒），用于防止窗口停顿后一次性追帧。 */
    private static final double MAX_FRAME_SECONDS = 0.25;

    /** 固定步长更新回调接口。 */
    @FunctionalInterface
    public interface UpdateListener {

        /**
         * 在单个固定时间步上执行游戏逻辑更新。
         *
         * @param deltaSeconds 固定时间步长（秒），恒等于 {@link GameConfig#FIXED_TIME_STEP}
         */
        void onFixedStep(double deltaSeconds);
    }

    /** 尚未消耗的时间累加器（秒）。 */
    private double accumulatorSeconds;

    /** 上一次推进时的单调时钟纳秒值。 */
    private long lastNanos;

    /** 是否已经记录过上一帧纳秒值，用于跳过首帧的时间差计算。 */
    private boolean hasLastNanos;

    /** 主循环当前是否处于运行状态。 */
    private boolean running;

    /** 已执行的固定步总数。 */
    private long fixedStepCount;

    /**
     * 创建处于未启动状态的固定步长主循环。
     */
    public GameLoop() {
    }

    /**
     * 启动或重新启动主循环：清空时间累加器并等待下一帧纳秒值建立时间基准。
     */
    public void start() {
        running = true;
        accumulatorSeconds = 0.0;
        hasLastNanos = false;
        lastNanos = 0L;
    }

    /**
     * 暂停主循环：暂停期间不执行固定步更新，恢复时重新建立时间基准。
     */
    public void pause() {
        running = false;
        hasLastNanos = false;
    }

    /**
     * 重置累计时间与已执行步数，不改变运行状态。
     */
    public void reset() {
        accumulatorSeconds = 0.0;
        hasLastNanos = false;
        lastNanos = 0L;
        fixedStepCount = 0L;
    }

    /**
     * 查询主循环是否处于运行状态。
     *
     * @return 运行中返回 {@code true}
     */
    public boolean isRunning() {
        return running;
    }

    /**
     * 根据纳秒差累加时间，按固定步长回调更新监听器，监听器暂停主循环时结束本帧步进。
     *
     * @param nowNanos 当前单调时钟纳秒值
     * @param listener 固定步长更新监听器，不能为空
     * @return 本次推进实际执行的固定步数量
     * @throws NullPointerException 如果监听器为 {@code null}
     */
    public int advance(long nowNanos, UpdateListener listener) {
        Objects.requireNonNull(listener, "固定步长更新监听器不能为空");
        if (!running) {
            hasLastNanos = false;
            return 0;
        }
        if (!hasLastNanos) {
            lastNanos = nowNanos;
            hasLastNanos = true;
            return 0;
        }
        double elapsedSeconds = (nowNanos - lastNanos) / 1_000_000_000.0;
        lastNanos = nowNanos;
        if (elapsedSeconds < 0.0) {
            elapsedSeconds = 0.0;
        }
        if (elapsedSeconds > MAX_FRAME_SECONDS) {
            // 窗口最小化或被系统调度暂停后，丢弃超出上限的时间以免瞬间连续追帧。
            elapsedSeconds = MAX_FRAME_SECONDS;
        }
        accumulatorSeconds += elapsedSeconds;

        int steps = 0;
        while (running && accumulatorSeconds >= GameConfig.FIXED_TIME_STEP) {
            listener.onFixedStep(GameConfig.FIXED_TIME_STEP);
            accumulatorSeconds -= GameConfig.FIXED_TIME_STEP;
            fixedStepCount++;
            steps++;
        }
        return steps;
    }

    /**
     * 获取尚未消耗的累计时间。
     *
     * @return 累加器剩余的秒数
     */
    public double getAccumulatorSeconds() {
        return accumulatorSeconds;
    }

    /**
     * 获取自创建或上次重置以来执行的固定步总数。
     *
     * @return 固定步总数
     */
    public long getFixedStepCount() {
        return fixedStepCount;
    }
}
