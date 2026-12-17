package com.tankarena.model;

import com.tankarena.math.Vector2D;

import java.util.Objects;

/**
 * 战场实体抽象基类，抽取坦克、炮弹、墙体与道具共有的编号、位置、碰撞半径与存活生命周期。
 * 所有实体均位于逻辑领域层，不依赖任何 Swing/AWT 图形类。
 */
public abstract class GameEntity {

    /** 实体唯一编号。 */
    protected final String id;

    /** 实体当前中心坐标。 */
    protected Vector2D position;

    /** 实体圆形碰撞半径（像素）。 */
    protected final double radius;

    /** 实体当前是否处于存活有效状态。 */
    protected boolean active;

    /**
     * 构造一个处于存活状态的战场实体。
     *
     * @param id 实体唯一编号，不能为空或空白
     * @param position 初始中心坐标，不能为空且分量必须为有限数值
     * @param radius 碰撞半径（像素），必须为非负有限数值
     * @throws NullPointerException 如果编号或坐标为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白、坐标分量非有限或半径非法
     */
    protected GameEntity(String id, Vector2D position, double radius) {
        Objects.requireNonNull(id, "实体编号不能为空");
        if (id.isBlank()) {
            throw new IllegalArgumentException("实体编号不能为空白");
        }
        requireFinitePosition(position, "实体初始坐标");
        if (!Double.isFinite(radius) || radius < 0.0) {
            throw new IllegalArgumentException("实体碰撞半径必须为非负有限数值");
        }
        this.id = id;
        this.position = position;
        this.radius = radius;
        this.active = true;
    }

    /**
     * 按固定时间步长推进实体自身状态（如计时器、动画相位或位移）。
     *
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    public abstract void update(double deltaSeconds);

    /**
     * 获取实体唯一编号。
     *
     * @return 实体编号
     */
    public String getId() {
        return id;
    }

    /**
     * 获取实体当前中心坐标。
     *
     * @return 当前中心坐标
     */
    public Vector2D getPosition() {
        return position;
    }

    /**
     * 更新实体当前中心坐标。
     *
     * @param position 新的中心坐标，不能为空且分量必须为有限数值
     * @throws NullPointerException 如果新坐标为 {@code null}
     * @throws IllegalArgumentException 如果新坐标分量包含 {@code NaN} 或无穷大
     */
    public void setPosition(Vector2D position) {
        requireFinitePosition(position, "实体坐标");
        this.position = position;
    }

    /**
     * 获取实体圆形碰撞半径（像素）。
     *
     * @return 碰撞半径
     */
    public double getRadius() {
        return radius;
    }

    /**
     * 判断实体当前是否仍处于存活状态。
     *
     * @return 存活返回 {@code true}，已销毁返回 {@code false}
     */
    public boolean isActive() {
        return active;
    }

    /**
     * 将实体标记为已销毁，等待世界容器在本帧末安全清理。
     */
    public void destroy() {
        this.active = false;
    }

    /**
     * 判断当前实体与另一实体的圆形碰撞体是否相交或相切。
     *
     * @param other 另一实体，不能为空
     * @return 两实体中心距离小于或等于半径之和时返回 {@code true}
     * @throws NullPointerException 如果另一实体为 {@code null}
     */
    public boolean overlapsCircle(GameEntity other) {
        Objects.requireNonNull(other, "待检测实体不能为空");
        double dx = position.getX() - other.position.getX();
        double dy = position.getY() - other.position.getY();
        double combinedRadius = radius + other.radius;
        return dx * dx + dy * dy <= combinedRadius * combinedRadius;
    }

    /**
     * 校验帧时间步长为非负有限数值，供子类在 {@link #update(double)} 中统一调用。
     *
     * @param deltaSeconds 待校验时间步长（秒）
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    protected static void requireValidDeltaSeconds(double deltaSeconds) {
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间步长必须为非负有限数值");
        }
    }

    /**
     * 校验二维坐标非空且两个分量均为有限数值。
     *
     * @param vector 待校验坐标
     * @param fieldName 参数中文名称，用于错误提示
     * @throws NullPointerException 如果坐标为 {@code null}
     * @throws IllegalArgumentException 如果任一分量为 {@code NaN} 或无穷大
     */
    protected static void requireFinitePosition(Vector2D vector, String fieldName) {
        Objects.requireNonNull(vector, fieldName + "不能为空");
        if (!Double.isFinite(vector.getX()) || !Double.isFinite(vector.getY())) {
            throw new IllegalArgumentException(fieldName + "分量必须为有限数值");
        }
    }
}
