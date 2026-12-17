package com.tankarena.match;

import com.tankarena.config.PowerUpType;
import com.tankarena.math.Vector2D;

import java.util.Objects;

/**
 * 表示一次不可变的道具刷新请求（DTO）。
 * 由 {@link PowerUpSpawner} 计算刷新时机与安全落点后输出，交由世界容器实例化对应的多态道具子类。
 */
public final class PowerUpSpawnRequest {

    /** 计划刷新的道具类型。 */
    private final PowerUpType type;

    /** 计划刷新的战场逻辑坐标。 */
    private final Vector2D position;

    /**
     * 创建一条道具刷新请求。
     *
     * @param type 道具类型，不能为空
     * @param position 刷新坐标，不能为空
     * @throws NullPointerException 如果道具类型或坐标为 {@code null}
     */
    public PowerUpSpawnRequest(PowerUpType type, Vector2D position) {
        this.type = Objects.requireNonNull(type, "道具类型不能为空");
        this.position = Objects.requireNonNull(position, "道具刷新坐标不能为空");
    }

    /**
     * 获取计划刷新的道具类型。
     *
     * @return 道具类型
     */
    public PowerUpType getType() {
        return type;
    }

    /**
     * 获取计划刷新的战场逻辑坐标。
     *
     * @return 刷新逻辑坐标
     */
    public Vector2D getPosition() {
        return position;
    }

    /**
     * 判断两条道具刷新请求的类型与坐标是否一致。
     *
     * @param obj 待比较对象，可为 {@code null}
     * @return 类型与坐标均相等时返回 {@code true}
     */
    @Override
    public boolean equals(Object obj) {
        return obj instanceof PowerUpSpawnRequest other
                && type == other.type
                && position.equals(other.position);
    }

    /**
     * 根据道具类型与坐标计算哈希值。
     *
     * @return 哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hash(type, position);
    }

    /**
     * 生成道具刷新请求的调试字符串。
     *
     * @return 字符串表示
     */
    @Override
    public String toString() {
        return "PowerUpSpawnRequest{type=" + type + ", position=" + position + '}';
    }
}
