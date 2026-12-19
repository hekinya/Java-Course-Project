package com.tankarena.model;

import com.tankarena.config.GameConfig;
import com.tankarena.config.PowerUpType;
import com.tankarena.math.Vector2D;

import java.util.Objects;

/**
 * 临时提升移动速度的增益道具。
 */
public final class SpeedBoostPowerUp extends PowerUp {

    /**
     * 创建加速道具。
     *
     * @param id 道具唯一编号，不能为空或空白
     * @param position 道具中心坐标，不能为空且分量有限
     * @throws NullPointerException 如果编号或坐标为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或坐标分量非有限
     */
    public SpeedBoostPowerUp(String id, Vector2D position) {
        super(id, PowerUpType.SPEED_BOOST, position);
    }

    /**
     * 为拾取坦克激活或刷新加速增益时长。
     *
     * @param tank 拾取道具的坦克，不能为空
     * @throws NullPointerException 如果坦克为 {@code null}
     */
    @Override
    public void applyTo(Tank tank) {
        Objects.requireNonNull(tank, "拾取道具的坦克不能为空")
                .activateSpeedBoost(GameConfig.SPEED_BOOST_DURATION_SECONDS);
    }
}
