package com.tankarena.engine;

import com.tankarena.config.GameConfig;

import java.util.Objects;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

/**
 * 60 FPS 固定步长游戏主循环（采用时间累积器模式，与 Swing/AWT 完全解耦）。
 * 既支持通过 {@link #advance(double)} 由外部定时器或单元测试确定性驱动，
 * 也支持通过 {@link #start()} / {@link #stop()} 在独立守护线程中以稳定帧率运行。
 */
public final class GameLoop {

    /** 单帧允许累积的最大真实耗时上限（秒），用于防止切屏或卡顿引发死亡螺旋。 */
    public static final double MAX_FRAME_DELTA_SECONDS = 0.25;

    /** 单次 {@link #advance(double)} 调用允许执行的固定步数上限。 */
    private static final int MAX_STEPS_PER_ADVANCE = 15;

    /** 固定物理更新步长（秒，默认 1/60 秒）。 */
    private final double fixedStepSeconds;

    /** 固定步长逻辑更新回调（接收固定步长秒数）。 */
    private final Consumer<Double> updateCallback;

    /** 每帧逻辑更新后的渲染回调（可为空操作）。 */
    private final Runnable renderCallback;

    /** 尚未消费的剩余累积时间（秒），声明为 {@code volatile} 保障跨线程可见性。 */
    private volatile double accumulatorSeconds;

    /** 是否待在下次推进时清零累积器（无锁跨线程安全重置标志）。 */
    private volatile boolean resetAccumulatorPending;

    /** 后台线程是否处于运行状态。 */
    private volatile boolean running;

    /** 主循环是否处于暂停状态（暂停时不推进物理时间）。 */
    private volatile boolean paused;

    /** 后台守护循环线程引用。 */
    private Thread loopThread;

    /**
     * 使用默认 60 FPS 固定步长创建游戏主循环。
     *
     * @param updateCallback 固定步长逻辑更新回调，不能为空
     * @param renderCallback 渲染回调，不能为空
     * @throws NullPointerException 如果任一回调为 {@code null}
     */
    public GameLoop(Consumer<Double> updateCallback, Runnable renderCallback) {
        this(GameConfig.FIXED_TIME_STEP, updateCallback, renderCallback);
    }

    /**
     * 使用自定义固定步长创建游戏主循环。
     *
     * @param fixedStepSeconds 固定物理步长（秒），必须为正有限数值
     * @param updateCallback 固定步长逻辑更新回调，不能为空
     * @param renderCallback 渲染回调，不能为空
     * @throws NullPointerException 如果任一回调为 {@code null}
     * @throws IllegalArgumentException 如果固定步长不大于零或非有限数值
     */
    public GameLoop(double fixedStepSeconds, Consumer<Double> updateCallback, Runnable renderCallback) {
        if (!Double.isFinite(fixedStepSeconds) || fixedStepSeconds <= 0.0) {
            throw new IllegalArgumentException("固定物理步长必须为正有限数值");
        }
        this.fixedStepSeconds = fixedStepSeconds;
        this.updateCallback = Objects.requireNonNull(updateCallback, "更新回调不能为空");
        this.renderCallback = Objects.requireNonNull(renderCallback, "渲染回调不能为空");
        this.accumulatorSeconds = 0.0;
        this.resetAccumulatorPending = false;
        this.running = false;
        this.paused = false;
    }

    /**
     * 将经过的真实时间注入时间累积器，按固定步长消费物理更新并触发一次渲染回调。
     * 当处于暂停状态时不累积时间且不执行物理更新，但仍执行一次渲染回调以维持暂停浮层动画，返回 {@code 0}。
     *
     * @param elapsedSeconds 本次流逝时间（秒），必须为非负有限数值
     * @return 本次实际执行的固定物理步数
     * @throws IllegalArgumentException 如果流逝时间为负数、{@code NaN} 或无穷大
     */
    public int advance(double elapsedSeconds) {
        if (!Double.isFinite(elapsedSeconds) || elapsedSeconds < 0.0) {
            throw new IllegalArgumentException("流逝时间必须为非负有限数值");
        }
        if (paused) {
            renderCallback.run();
            return 0;
        }
        if (resetAccumulatorPending) {
            accumulatorSeconds = 0.0;
            resetAccumulatorPending = false;
        }

        double clampedElapsed = Math.min(elapsedSeconds, MAX_FRAME_DELTA_SECONDS);
        accumulatorSeconds += clampedElapsed;

        int executedSteps = 0;
        while (accumulatorSeconds + 1e-12 >= fixedStepSeconds && executedSteps < MAX_STEPS_PER_ADVANCE) {
            updateCallback.accept(fixedStepSeconds);
            accumulatorSeconds = Math.max(0.0, accumulatorSeconds - fixedStepSeconds);
            executedSteps++;
        }

        renderCallback.run();
        return executedSteps;
    }

    /**
     * 启动独立后台守护线程以固定步长持续运行主循环；若已在运行则忽略重复启动。
     */
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        accumulatorSeconds = 0.0;
        resetAccumulatorPending = true;
        loopThread = new Thread(this::runLoop, "tank-arena-game-loop");
        loopThread.setDaemon(true);
        loopThread.start();
    }

    /**
     * 停止后台主循环线程并等待其快速退出。
     */
    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        if (loopThread != null) {
            loopThread.interrupt();
            try {
                loopThread.join(500L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            loopThread = null;
        }
    }

    /**
     * 暂停主循环物理推进，并标记清零残留累积时间以防恢复后瞬间补步。
     */
    public void pause() {
        paused = true;
        resetAccumulatorPending = true;
    }

    /**
     * 恢复主循环物理推进。
     */
    public void resume() {
        paused = false;
    }

    /**
     * 标记清零未消费的时间累积器。
     */
    public void resetAccumulator() {
        resetAccumulatorPending = true;
    }

    /**
     * 获取固定物理步长（秒）。
     *
     * @return 固定步长秒数
     */
    public double getFixedStepSeconds() {
        return fixedStepSeconds;
    }

    /**
     * 获取当前尚未消费的时间累积值（秒）。
     *
     * @return 剩余累积秒数
     */
    public double getAccumulatorSeconds() {
        return accumulatorSeconds;
    }

    /**
     * 判断后台循环线程当前是否正在运行。
     *
     * @return 正在运行返回 {@code true}
     */
    public boolean isRunning() {
        return running;
    }

    /**
     * 判断主循环当前是否处于暂停状态。
     *
     * @return 处于暂停状态返回 {@code true}
     */
    public boolean isPaused() {
        return paused;
    }

    /**
     * 后台线程主循环体：按纳秒计时驱动 {@link #advance(double)} 并短暂停泊节流以降低 CPU 占用。
     */
    private void runLoop() {
        long previousNanos = System.nanoTime();
        long targetFrameNanos = Math.max(1_000_000L, Math.round(fixedStepSeconds * 1_000_000_000.0));

        while (running) {
            long nowNanos = System.nanoTime();
            double elapsedSeconds = Math.max(0.0, (nowNanos - previousNanos) / 1_000_000_000.0);
            previousNanos = nowNanos;

            try {
                advance(elapsedSeconds);
            } catch (RuntimeException ex) {
                System.err.println("[GameLoop] 主循环执行帧更新时捕获异常，已隔离保护线程: " + ex.getMessage());
            }

            long frameCostNanos = System.nanoTime() - nowNanos;
            long sleepNanos = targetFrameNanos - frameCostNanos;
            if (sleepNanos > 500_000L && running) {
                LockSupport.parkNanos(sleepNanos);
            }
        }
    }
}
