package com.tankarena.model;

import com.tankarena.config.GameConfig;
import com.tankarena.config.PowerUpType;
import com.tankarena.math.Vector2D;

import java.util.Objects;

/**
 * 三连发散射道具具体子类：拾取后为坦克补充 {@link GameConfig#TRIPLE_SHOT_AMMO_COUNT} 发扇形三发齐射强化弹药。
 */
public final class TripleShotPowerUp extends PowerUp {

    /**
     * 创建一枚三连发散射道具实体。
     *
     * @param id 道具唯一编号，不能为空或空白
     * @param position 刷新坐标，不能为空且分量有限
     * @throws NullPointerException 如果编号或坐标为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或坐标分量非有限
     */
    public TripleShotPowerUp(String id, Vector2D position) {
        super(id, PowerUpType.TRIPLE_SHOT, position);
    }

    /**
     * 为拾取坦克补充三连发散射弹药。
     *
     * @param tank 拾取道具的目标坦克，不能为空
     * @throws NullPointerException 如果目标坦克为 {@code null}
     */
    @Override
    public void applyTo(Tank tank) {
        Objects.requireNonNull(tank, "目标坦克不能为空");
        tank.addTripleShotAmmo(GameConfig.TRIPLE_SHOT_AMMO_COUNT);
    }
}
