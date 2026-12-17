package com.tankarena.model;

import com.tankarena.config.GameConfig;
import com.tankarena.config.Team;
import com.tankarena.math.Vector2D;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * 表示支持墙面镜像跳弹与折线尾迹记录的炮弹实体。
 * 默认最多反弹 {@link GameConfig#BULLET_MAX_BOUNCES} 次，或在存活满 {@link GameConfig#BULLET_MAX_LIFETIME_SECONDS} 秒后自然消散。
 */
public final class Bullet extends GameEntity {

    /** 发射该炮弹的坦克编号。 */
    private final String ownerId;

    /** 炮弹所属阵营。 */
    private final Team team;

    /** 炮弹当前飞行速度向量（像素/秒）。 */
    private Vector2D velocity;

    /** 允许的剩余反弹次数。 */
    private int remainingBounces;

    /** 已经发生的墙面反弹次数（用于自伤开关下区分出膛瞬间与有效跳弹）。 */
    private int bounceCount;

    /** 剩余存活时间（秒）。 */
    private double remainingLifeSeconds;

    /** 按从旧到新顺序保存的历史轨迹点（含发射点与每次反弹折点）。 */
    private final Deque<Vector2D> trailPoints;

    /**
     * 使用默认最大反弹次数与最大存活时长创建一颗炮弹。
     *
     * @param id 炮弹唯一编号，不能为空或空白
     * @param ownerId 发射者坦克编号，不能为空或空白
     * @param team 炮弹所属阵营，不能为空
     * @param position 初始发射坐标，不能为空且必须有限
     * @param velocity 初始飞行速度向量（像素/秒），不能为空、非零且分量有限
     * @throws NullPointerException 如果任一对象参数为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白、坐标或速度非法
     */
    public Bullet(String id, String ownerId, Team team, Vector2D position, Vector2D velocity) {
        this(
                id,
                ownerId,
                team,
                position,
                velocity,
                GameConfig.BULLET_MAX_BOUNCES,
                GameConfig.BULLET_MAX_LIFETIME_SECONDS
        );
    }

    /**
     * 使用自定义最大反弹次数与存活时长创建一颗炮弹。
     *
     * @param id 炮弹唯一编号，不能为空或空白
     * @param ownerId 发射者坦克编号，不能为空或空白
     * @param team 炮弹所属阵营，不能为空
     * @param position 初始发射坐标，不能为空且必须有限
     * @param velocity 初始飞行速度向量（像素/秒），不能为空、非零且分量有限
     * @param maxBounces 最大允许反弹次数，不能为负数
     * @param maxLifetimeSeconds 最大存活时长（秒），必须为正有限数值
     * @throws NullPointerException 如果任一对象参数为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或速度/次数/时长参数非法
     */
    public Bullet(
            String id,
            String ownerId,
            Team team,
            Vector2D position,
            Vector2D velocity,
            int maxBounces,
            double maxLifetimeSeconds
    ) {
        super(id, position, GameConfig.BULLET_RADIUS);
        Objects.requireNonNull(ownerId, "发射者编号不能为空");
        if (ownerId.isBlank()) {
            throw new IllegalArgumentException("发射者编号不能为空白");
        }
        this.team = Objects.requireNonNull(team, "炮弹所属阵营不能为空");
        requireFinitePosition(velocity, "炮弹速度向量");
        if (velocity.isZero()) {
            throw new IllegalArgumentException("炮弹速度向量不能为零向量");
        }
        if (maxBounces < 0) {
            throw new IllegalArgumentException("最大反弹次数不能为负数");
        }
        if (!Double.isFinite(maxLifetimeSeconds) || maxLifetimeSeconds <= 0.0) {
            throw new IllegalArgumentException("最大存活时间必须为正有限数值");
        }

        this.ownerId = ownerId;
        this.velocity = velocity;
        this.remainingBounces = maxBounces;
        this.bounceCount = 0;
        this.remainingLifeSeconds = maxLifetimeSeconds;
        this.trailPoints = new ArrayDeque<>(GameConfig.BULLET_MAX_TRAIL_POINTS);
        recordTrailPoint(position);
    }

    /**
     * 扣减炮弹剩余存活时间；寿命耗尽时自动销毁。
     * 实际位置推进与墙面反弹由物理引擎通过子步进统一调度，避免与此处重复位移。
     *
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    @Override
    public void update(double deltaSeconds) {
        requireValidDeltaSeconds(deltaSeconds);
        if (!active) {
            return;
        }
        remainingLifeSeconds -= deltaSeconds;
        if (remainingLifeSeconds <= 0.0) {
            remainingLifeSeconds = 0.0;
            destroy();
        }
    }

    /**
     * 撞击竖直墙面时沿横轴执行镜像反射（翻转 {@code vx}），消耗一次反弹次数并记录折点。
     * 若已无剩余反弹次数，则炮弹立即销毁。
     *
     * @return 反弹后炮弹仍然存活返回 {@code true}，反弹次数耗尽被销毁返回 {@code false}
     */
    public boolean bounceX() {
        return applyBounce(-velocity.getX(), velocity.getY());
    }

    /**
     * 撞击水平墙面时沿纵轴执行镜像反射（翻转 {@code vy}），消耗一次反弹次数并记录折点。
     * 若已无剩余反弹次数，则炮弹立即销毁。
     *
     * @return 反弹后炮弹仍然存活返回 {@code true}，反弹次数耗尽被销毁返回 {@code false}
     */
    public boolean bounceY() {
        return applyBounce(velocity.getX(), -velocity.getY());
    }

    /**
     * 撞击严格 45 度墙角时同时翻转双轴速度，消耗一次反弹次数并记录折点。
     *
     * @return 反弹后炮弹仍然存活返回 {@code true}，反弹次数耗尽被销毁返回 {@code false}
     */
    public boolean bounceCorner() {
        return applyBounce(-velocity.getX(), -velocity.getY());
    }

    /**
     * 将炮弹当前中心坐标追加到历史轨迹队尾，超出上限时淘汰最旧顶点。
     */
    public void recordTrailPoint() {
        recordTrailPoint(position);
    }

    /**
     * 修正出膛坐标并重置初始尾迹起点（用于贴墙开火时防止尾迹起点落在墙体内部）。
     *
     * @param safePosition 修正后的安全出膛坐标，不能为空且分量有限
     * @throws NullPointerException 如果坐标为 {@code null}
     * @throws IllegalArgumentException 如果坐标分量非有限
     */
    public void resetSpawnPosition(Vector2D safePosition) {
        setPosition(safePosition);
        trailPoints.clear();
        trailPoints.addLast(safePosition);
    }

    /**
     * 将指定轨迹顶点追加到历史队列尾部，超出 {@link GameConfig#BULLET_MAX_TRAIL_POINTS} 时移除最旧点。
     *
     * @param point 待记录的轨迹顶点，不能为空且分量有限
     * @throws NullPointerException 如果轨迹点为 {@code null}
     * @throws IllegalArgumentException 如果轨迹点分量非有限
     */
    public void recordTrailPoint(Vector2D point) {
        requireFinitePosition(point, "炮弹轨迹点");
        Vector2D last = trailPoints.peekLast();
        if (last != null && last.distanceTo(point) < 1e-4) {
            return;
        }
        while (trailPoints.size() >= GameConfig.BULLET_MAX_TRAIL_POINTS) {
            trailPoints.pollFirst();
        }
        trailPoints.addLast(point);
    }

    /**
     * 获取发射该炮弹的坦克编号。
     *
     * @return 发射者坦克编号
     */
    public String getOwnerId() {
        return ownerId;
    }

    /**
     * 获取炮弹所属阵营。
     *
     * @return 所属阵营
     */
    public Team getTeam() {
        return team;
    }

    /**
     * 获取当前飞行速度向量（像素/秒）。
     *
     * @return 速度向量
     */
    public Vector2D getVelocity() {
        return velocity;
    }

    /**
     * 获取剩余允许反弹次数。
     *
     * @return 剩余反弹次数
     */
    public int getRemainingBounces() {
        return remainingBounces;
    }

    /**
     * 获取该炮弹已经完成的墙面反弹次数。
     *
     * @return 已反弹次数
     */
    public int getBounceCount() {
        return bounceCount;
    }

    /**
     * 获取炮弹剩余存活时间（秒）。
     *
     * @return 剩余存活秒数
     */
    public double getRemainingLifeSeconds() {
        return remainingLifeSeconds;
    }

    /**
     * 获取按从旧到新排列的不可变轨迹点快照，供 Java2D 绘制发光折线尾迹。
     *
     * @return 不可变历史轨迹点列表
     */
    public List<Vector2D> getTrailPoints() {
        return List.copyOf(trailPoints);
    }

    /**
     * 执行一次反弹的状态变更：先校验并扣减次数、更新速度与折点，耗尽时销毁炮弹。
     *
     * @param newVx 反射后的横向速度分量
     * @param newVy 反射后的纵向速度分量
     * @return 反弹后仍存活返回 {@code true}，次数耗尽被销毁返回 {@code false}
     */
    private boolean applyBounce(double newVx, double newVy) {
        if (!active) {
            return false;
        }
        recordTrailPoint(position);
        if (remainingBounces <= 0) {
            destroy();
            return false;
        }
        remainingBounces--;
        bounceCount++;
        velocity = Vector2D.of(newVx, newVy);
        return true;
    }
}
