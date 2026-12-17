package com.tankarena.model;

import com.tankarena.config.GameConfig;
import com.tankarena.config.PowerUpType;
import com.tankarena.math.Vector2D;

import java.util.Objects;

/**
 * 加速道具具体子类：拾取后在 {@link GameConfig#SPEED_BOOST_DURATION_SECONDS} 秒内将坦克移速提升 45%。
 */
public final class SpeedBoostPowerUp extends PowerUp {

    /**
     * 创建一枚加速道具实体。
     *
     * @param id 道具唯一编号，不能为空或空白
     * @param position 刷新坐标，不能为空且分量有限
     * @throws NullPointerException 如果编号或坐标为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或坐标分量非有限
     */
    public SpeedBoostPowerUp(String id, Vector2D position) {
        super(id, PowerUpType.SPEED_BOOST, position);
    }

    /**
     * 为拾取坦克激活加速增益计时器。
     *
     * @param tank 拾取道具的目标坦克，不能为空
     * @throws NullPointerException 如果目标坦克为 {@code null}
     */
    @Override
    public void applyTo(Tank tank) {
        Objects.requireNonNull(tank, "目标坦克不能为空");
        tank.activateSpeedBoost(GameConfig.SPEED_BOOST_DURATION_SECONDS);
    }
}
