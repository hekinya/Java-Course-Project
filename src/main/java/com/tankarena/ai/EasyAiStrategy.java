package com.tankarena.ai;

import com.tankarena.config.Direction;
import com.tankarena.config.GameConfig;
import com.tankarena.controller.ControlCommand;
import com.tankarena.engine.GameWorld;
import com.tankarena.map.ArenaMap;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Tank;

import java.util.Objects;
import java.util.Optional;
import java.util.Random;

/**
 * 简单难度人机 AI 策略。
 * 行为特征：周期性随机游走，遇到墙体时重新随机换向；
 * 当敌方进入近似 8 方向无遮挡直线视野且炮塔转向对准后，带较长延迟冷却开火。
 */
public final class EasyAiStrategy implements AiStrategy {

    /** 随机游走切换方向的平均间隔（秒）。 */
    private static final double WANDER_CHANGE_INTERVAL_SECONDS = 1.2;

    /** 简单 AI 的开火决策冷却（秒，节奏较缓）。 */
    private static final double FIRE_DECISION_COOLDOWN_SECONDS = 1.1;

    /** 判定敌方处于近似 8 方向直线视野内的角度容差（弧度，约 18 度）。 */
    private static final double STRAIGHT_AIM_TOLERANCE_RADIANS = Math.toRadians(18.0);

    /** 开火前要求炮塔已基本转至目标方向的最大允许夹角（弧度，约 15 度）。 */
    private static final double TURRET_FIRE_TOLERANCE_RADIANS = Math.toRadians(15.0);

    /** 前向障碍探测距离（像素）。 */
    private static final double WALL_PROBE_DISTANCE = GameConfig.TILE_SIZE * 0.65;

    /** 当前对局使用的战术地图。 */
    private final ArenaMap map;

    /** 随机数生成器。 */
    private final Random random;

    /** 当前保持的游走方向。 */
    private Direction currentDirection;

    /** 距离下一次随机换向的剩余时间（秒）。 */
    private double wanderTimerSeconds;

    /** 距离下一次允许开火的剩余冷却时间（秒）。 */
    private double fireCooldownSeconds;

    /**
     * 使用默认随机源创建简单难度 AI 策略。
     *
     * @param map 当前战术地图，不能为空
     * @throws NullPointerException 如果地图为 {@code null}
     */
    public EasyAiStrategy(ArenaMap map) {
        this(map, new Random());
    }

    /**
     * 使用指定随机源创建简单难度 AI 策略，便于单元测试复现行为。
     *
     * @param map 当前战术地图，不能为空
     * @param random 随机数生成器，不能为空
     * @throws NullPointerException 如果地图或随机源为 {@code null}
     */
    public EasyAiStrategy(ArenaMap map, Random random) {
        this.map = Objects.requireNonNull(map, "战术地图不能为空");
        this.random = Objects.requireNonNull(random, "随机数生成器不能为空");
        this.currentDirection = Direction.NONE;
        this.wanderTimerSeconds = 0.0;
        this.fireCooldownSeconds = 0.0;
    }

    /**
     * 计算简单 AI 在本帧的游走与延迟开火指令。
     * 若炮塔尚未转至瞄准方向，则先输出显式瞄准角等待炮塔就位，避免背向敌人浪费射击冷却。
     *
     * @param self 当前由 AI 控制的坦克，不能为空
     * @param world 当前战场世界容器，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @return 生成的控制指令
     * @throws NullPointerException 如果自身坦克或战场世界为 {@code null}
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    @Override
    public ControlCommand computeCommand(Tank self, GameWorld world, double deltaSeconds) {
        Objects.requireNonNull(self, "自身坦克不能为空");
        Objects.requireNonNull(world, "战场世界不能为空");
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间步长必须为非负有限数值");
        }

        wanderTimerSeconds = Math.max(0.0, wanderTimerSeconds - deltaSeconds);
        fireCooldownSeconds = Math.max(0.0, fireCooldownSeconds - deltaSeconds);

        Vector2D selfPos = self.getPosition();
        if (wanderTimerSeconds <= 0.0
                || !currentDirection.isMoving()
                || AiTactics.isDirectionBlocked(map, selfPos, currentDirection, WALL_PROBE_DISTANCE)) {
            currentDirection = pickOpenRandomDirection(selfPos);
            wanderTimerSeconds = WANDER_CHANGE_INTERVAL_SECONDS;
        }

        Optional<Tank> enemyOpt = AiTactics.findNearestEnemy(self, world);
        if (enemyOpt.isPresent()) {
            Vector2D enemyPos = enemyOpt.get().getPosition();
            if (AiTactics.hasClearLineOfSight(map, selfPos, enemyPos)) {
                double angleToEnemy = enemyPos.subtract(selfPos).angle();
                Direction snappedDirection = AiTactics.directionFromAngle(angleToEnemy);
                double snappedAngle = Math.atan2(snappedDirection.getDeltaY(), snappedDirection.getDeltaX());
                if (AiTactics.smallestAngleDifference(angleToEnemy, snappedAngle) <= STRAIGHT_AIM_TOLERANCE_RADIANS) {
                    if (fireCooldownSeconds <= 0.0
                            && AiTactics.isTurretAligned(self, snappedAngle, TURRET_FIRE_TOLERANCE_RADIANS)) {
                        fireCooldownSeconds = FIRE_DECISION_COOLDOWN_SECONDS;
                        return ControlCommand.withAim(currentDirection, true, snappedAngle);
                    }
                    return ControlCommand.withAim(currentDirection, false, snappedAngle);
                }
            }
        }

        return ControlCommand.of(currentDirection, false);
    }

    /**
     * 随机挑选一个前方无墙体阻挡的移动方向。
     *
     * @param position 坦克当前坐标
     * @return 可通行方向，四周均受阻时返回 {@link Direction#NONE}
     */
    private Direction pickOpenRandomDirection(Vector2D position) {
        Direction[] all = AiTactics.allMovingDirections();
        int startIndex = random.nextInt(all.length);
        for (int i = 0; i < all.length; i++) {
            Direction candidate = all[(startIndex + i) % all.length];
            if (!AiTactics.isDirectionBlocked(map, position, candidate, WALL_PROBE_DISTANCE)) {
                return candidate;
            }
        }
        return Direction.NONE;
    }
}
