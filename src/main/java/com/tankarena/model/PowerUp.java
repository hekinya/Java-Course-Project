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

    /** 完整旋转周期（2π 弧度）。 */
    private static final double TWO_PI = Math.PI * 2.0;

    /** 单次悬浮旋转完整周期时长（秒），用于先取余防大步长溢出。 */
    private static final double PULSE_PERIOD_SECONDS = TWO_PI / PULSE_RADIANS_PER_SECOND;

    /** 当前道具对应的枚举种类。 */
    protected final PowerUpType type;

    /** 道具悬浮与旋转动画相位（弧度，范围 {@code [0, 2π)}），供渲染快照使用。 */
    private double pulsePhase;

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
     * 将本道具的增益效果多态施加到拾取它的坦克上。
     *
     * @param tank 拾取道具的目标坦克，不能为空
     * @throws NullPointerException 如果目标坦克为 {@code null}
     */
    public abstract void applyTo(Tank tank);

    /**
     * 更新道具中心坐标；若道具已被拾取销毁，则仅校验参数合法性而不修改坐标。
     *
     * @param position 新的中心坐标，不能为空且分量必须为有限数值
     * @throws NullPointerException 如果新坐标为 {@code null}
     * @throws IllegalArgumentException 如果新坐标分量包含 {@code NaN} 或无穷大
     */
    @Override
    public void setPosition(Vector2D position) {
        requireFinitePosition(position, "实体坐标");
        if (!active) {
            return;
        }
        this.position = position;
    }

    /**
     * 推进道具的悬浮旋转动画相位；若道具已销毁则仅校验时间步长合法性而不修改相位。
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
        double wrappedDelta = deltaSeconds % PULSE_PERIOD_SECONDS;
        double nextPhase = (pulsePhase + PULSE_RADIANS_PER_SECOND * wrappedDelta) % TWO_PI;
        this.pulsePhase = (nextPhase == 0.0) ? 0.0 : nextPhase;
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
     * 获取当前悬浮旋转动画相位（弧度，范围 {@code [0, 2π)}）。
     *
     * @return 动画相位弧度
     */
    public double getPulsePhase() {
        return pulsePhase;
    }

    /**
     * 【合并说明：保留 PR #22 引入的类型创建工厂】根据道具类型创建对应的多态道具子类实例，
     * 供道具刷新调度与界面层按刷新请求实例化具体道具，避免调用方使用 if-else 判断类型。
     *
     * @param id 道具唯一编号，不能为空或空白
     * @param type 道具类型，不能为空
     * @param position 道具中心坐标，不能为空且分量必须为有限数值
     * @return 对应类型的道具实例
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
}
