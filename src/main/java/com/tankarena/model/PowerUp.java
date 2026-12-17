package com.tankarena.model;

import com.tankarena.config.GameConfig;
import com.tankarena.config.PowerUpType;
import com.tankarena.math.Vector2D;

import java.util.Objects;

/**
 * 战场增益道具抽象基类（多态核心体现）。
 * 所有具体道具子类只需重写 {@link #applyTo(Tank)} 定义生效行为，
 * 物理引擎在拾取时无需使用 {@code if-else} 判断类型，满足开闭原则（OCP）。
 */
public abstract class PowerUp extends GameEntity {

    /** 道具悬浮动画的角速度（弧度/秒）。 */
    private static final double PULSE_RADIANS_PER_SECOND = 3.2;

    /** 当前道具对应的枚举种类。 */
    protected final PowerUpType type;

    /** 道具悬浮与旋转动画相位（弧度），供渲染快照使用。 */
    protected double pulsePhase;

    /**
     * 构造一个可拾取的战场道具实体。
     *
     * @param id 道具唯一编号，不能为空或空白
     * @param type 道具种类枚举，不能为空
     * @param position 道具中心逻辑坐标，不能为空且分量有限
     * @throws NullPointerException 如果编号、道具类型或坐标为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或坐标分量非有限
     */
    protected PowerUp(String id, PowerUpType type, Vector2D position) {
        super(id, position, GameConfig.POWER_UP_RADIUS);
        this.type = Objects.requireNonNull(type, "道具类型不能为空");
        this.pulsePhase = 0.0;
    }

    /**
     * 根据道具枚举种类创建对应的多态道具子类实例。
     *
     * @param id 道具唯一编号，不能为空或空白
     * @param type 道具种类枚举，不能为空
     * @param position 刷新逻辑坐标，不能为空且分量有限
     * @return 对应种类的具体 {@link PowerUp} 子类实例
     * @throws NullPointerException 如果任一参数为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或坐标分量非有限
     */
    public static PowerUp create(String id, PowerUpType type, Vector2D position) {
        Objects.requireNonNull(type, "道具类型不能为空");
        return switch (type) {
            case SHIELD -> new ShieldPowerUp(id, position);
            case SPEED_BOOST -> new SpeedBoostPowerUp(id, position);
            case TRIPLE_SHOT -> new TripleShotPowerUp(id, position);
        };
    }

    /**
     * 将本道具的增益效果多态施加到拾取它的坦克上。
     *
     * @param tank 拾取道具的目标坦克，不能为空
     * @throws NullPointerException 如果目标坦克为 {@code null}
     */
    public abstract void applyTo(Tank tank);

    /**
     * 推进道具的悬浮旋转动画相位。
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
        pulsePhase = (pulsePhase + PULSE_RADIANS_PER_SECOND * deltaSeconds) % (Math.PI * 2.0);
    }

    /**
     * 获取当前道具的类型枚举。
     *
     * @return 道具类型
     */
    public PowerUpType getType() {
        return type;
    }

    /**
     * 获取当前悬浮旋转动画相位（弧度）。
     *
     * @return 动画相位弧度
     */
    public double getPulsePhase() {
        return pulsePhase;
    }
}
