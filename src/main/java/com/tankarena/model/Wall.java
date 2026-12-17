package com.tankarena.model;

import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;

import java.util.Objects;

/**
 * 表示战场中不可破坏的轴对齐矩形障碍墙体实体。
 * 继承自 {@link GameEntity}，封装静态 {@link RectBounds} 供坦克滑动阻挡与炮弹镜像跳弹判定。
 */
public final class Wall extends GameEntity {

    /** 墙体的不可变轴对齐包围盒（AABB）。 */
    private final RectBounds bounds;

    /**
     * 根据唯一编号与矩形边界创建静态障碍墙体。
     *
     * @param id 墙体唯一编号，不能为空或空白
     * @param bounds 墙体轴对齐矩形边界，不能为空且位置尺寸必须为有限正值
     * @throws NullPointerException 如果编号或矩形边界为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或矩形坐标/尺寸包含非有限数值或非正尺寸
     */
    public Wall(String id, RectBounds bounds) {
        super(
                id,
                validateBounds(bounds).getCenter(),
                Math.hypot(bounds.getWidth() / 2.0, bounds.getHeight() / 2.0)
        );
        this.bounds = bounds;
    }

    /**
     * 校验墙体矩形边界的非空性、有限性与正尺寸。
     *
     * @param bounds 待校验的矩形边界
     * @return 校验通过的原矩形对象
     * @throws NullPointerException 如果边界为 {@code null}
     * @throws IllegalArgumentException 如果坐标或尺寸非有限，或宽高不大于零
     */
    private static RectBounds validateBounds(RectBounds bounds) {
        Objects.requireNonNull(bounds, "墙体矩形边界不能为空");
        if (!Double.isFinite(bounds.getX())
                || !Double.isFinite(bounds.getY())
                || !Double.isFinite(bounds.getWidth())
                || !Double.isFinite(bounds.getHeight())
                || bounds.getWidth() <= 0.0
                || bounds.getHeight() <= 0.0) {
            throw new IllegalArgumentException("墙体边界的坐标与正尺寸必须为有限数值");
        }
        return bounds;
    }

    /**
     * 静态墙体不随时间移动，仅校验时间步长合法性。
     *
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    @Override
    public void update(double deltaSeconds) {
        requireValidDeltaSeconds(deltaSeconds);
    }

    /**
     * 获取墙体的轴对齐矩形碰撞边界。
     *
     * @return 不可变矩形边界
     */
    public RectBounds getBounds() {
        return bounds;
    }

    /**
     * 判断给定圆形是否与当前墙体相交或相切。
     *
     * @param center 圆心坐标，不能为空
     * @param circleRadius 圆半径，必须为非负有限数值
     * @return 相交或相切返回 {@code true}
     * @throws NullPointerException 如果圆心为 {@code null}
     * @throws IllegalArgumentException 如果半径为负数或非有限数值
     */
    public boolean intersectsCircle(Vector2D center, double circleRadius) {
        requireFinitePosition(center, "待检测圆心");
        if (!Double.isFinite(circleRadius) || circleRadius < 0.0) {
            throw new IllegalArgumentException("检测圆半径必须为非负有限数值");
        }
        return bounds.intersectsCircle(center, circleRadius);
    }
}
