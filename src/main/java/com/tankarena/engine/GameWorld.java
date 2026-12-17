package com.tankarena.engine;

import com.tankarena.config.PowerUpType;
import com.tankarena.event.GameEvent;
import com.tankarena.event.GameEventBus;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Bullet;
import com.tankarena.model.PowerUp;
import com.tankarena.model.Tank;
import com.tankarena.model.Wall;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 战场世界容器，统一管理所有坦克、炮弹、墙体、道具实体以及领域事件总线。
 * 对外暴露的实体集合全部以不可修改视图返回，并在帧末提供安全的失效实体清理方法，
 * 避免遍历修改集合导致 {@code ConcurrentModificationException}。
 */
public class GameWorld {

    /** 战场使用的领域事件总线。 */
    private final GameEventBus eventBus;

    /** 当前战场中的障碍墙体列表。 */
    private final List<Wall> walls;

    /** 当前战场中的坦克列表。 */
    private final List<Tank> tanks;

    /** 当前战场中飞行中的炮弹列表。 */
    private final List<Bullet> bullets;

    /** 当前战场中可拾取的道具列表。 */
    private final List<PowerUp> powerUps;

    /** 世界内自动生成实体编号的递增计数器。 */
    private final AtomicLong entitySequence;

    /**
     * 使用默认新建的事件总线创建空战场世界容器。
     */
    public GameWorld() {
        this(new GameEventBus());
    }

    /**
     * 使用指定的事件总线创建战场世界容器。
     *
     * @param eventBus 领域事件总线，不能为空
     * @throws NullPointerException 如果事件总线为 {@code null}
     */
    public GameWorld(GameEventBus eventBus) {
        this.eventBus = Objects.requireNonNull(eventBus, "领域事件总线不能为空");
        this.walls = new ArrayList<>();
        this.tanks = new ArrayList<>();
        this.bullets = new ArrayList<>();
        this.powerUps = new ArrayList<>();
        this.entitySequence = new AtomicLong(1L);
    }

    /**
     * 获取战场关联的领域事件总线。
     *
     * @return 领域事件总线
     */
    public GameEventBus getEventBus() {
        return eventBus;
    }

    /**
     * 生成带有指定前缀的世界内唯一实体编号。
     *
     * @param prefix 编号前缀（例如 {@code wall}、{@code powerup}），不能为空或空白
     * @return 新生成的唯一编号
     * @throws NullPointerException 如果前缀为 {@code null}
     * @throws IllegalArgumentException 如果前缀为空白
     */
    public String nextEntityId(String prefix) {
        Objects.requireNonNull(prefix, "实体编号前缀不能为空");
        if (prefix.isBlank()) {
            throw new IllegalArgumentException("实体编号前缀不能为空白");
        }
        return prefix + "-" + entitySequence.getAndIncrement();
    }

    /**
     * 向战场添加一块静态障碍墙体。
     *
     * @param wall 待添加的墙体实体，不能为空
     * @throws NullPointerException 如果墙体为 {@code null}
     */
    public void addWall(Wall wall) {
        Objects.requireNonNull(wall, "待添加的墙体不能为空");
        walls.add(wall);
    }

    /**
     * 根据矩形边界列表批量创建并添加障碍墙体（便于直接对接地图加载结果）。
     *
     * @param wallBoundsList 墙体矩形边界列表，不能为空且元素不能为 {@code null}
     * @throws NullPointerException 如果列表或其中任一元素为 {@code null}
     */
    public void addWallsFromBounds(List<RectBounds> wallBoundsList) {
        Objects.requireNonNull(wallBoundsList, "墙体边界列表不能为空");
        for (RectBounds bounds : wallBoundsList) {
            Objects.requireNonNull(bounds, "墙体边界元素不能为空");
            walls.add(new Wall(nextEntityId("wall"), bounds));
        }
    }

    /**
     * 向战场添加一辆坦克。
     *
     * @param tank 待添加的坦克，不能为空
     * @throws NullPointerException 如果坦克为 {@code null}
     */
    public void addTank(Tank tank) {
        Objects.requireNonNull(tank, "待添加的坦克不能为空");
        tanks.add(tank);
    }

    /**
     * 向战场添加一颗炮弹。
     *
     * @param bullet 待添加的炮弹，不能为空
     * @throws NullPointerException 如果炮弹为 {@code null}
     */
    public void addBullet(Bullet bullet) {
        Objects.requireNonNull(bullet, "待添加的炮弹不能为空");
        bullets.add(bullet);
    }

    /**
     * 向战场添加一枚道具实体。
     *
     * @param powerUp 待添加的道具，不能为空
     * @throws NullPointerException 如果道具为 {@code null}
     */
    public void addPowerUp(PowerUp powerUp) {
        Objects.requireNonNull(powerUp, "待添加的道具不能为空");
        powerUps.add(powerUp);
    }

    /**
     * 根据类型与坐标实例化多态道具并加入战场，完成入场后再同步发布 {@code POWER_UP_SPAWNED} 事件。
     *
     * @param type 道具类型，不能为空
     * @param position 刷新坐标，不能为空且分量有限
     * @return 新创建并加入战场的道具实体
     * @throws NullPointerException 如果类型或坐标为 {@code null}
     * @throws IllegalArgumentException 如果坐标分量非有限
     */
    public PowerUp spawnPowerUp(PowerUpType type, Vector2D position) {
        PowerUp powerUp = PowerUp.create(nextEntityId("powerup"), type, position);
        powerUps.add(powerUp);
        eventBus.publish(GameEvent.powerUpSpawned(position, type));
        return powerUp;
    }

    /**
     * 获取当前战场中所有墙体的只读视图。
     *
     * @return 不可修改的墙体列表视图
     */
    public List<Wall> getWalls() {
        return Collections.unmodifiableList(walls);
    }

    /**
     * 提取当前所有存活墙体的不可变矩形边界列表，便于直接构造渲染快照。
     *
     * @return 不可变的墙体矩形边界列表
     */
    public List<RectBounds> getWallBounds() {
        List<RectBounds> result = new ArrayList<>(walls.size());
        for (Wall wall : walls) {
            if (wall.isActive()) {
                result.add(wall.getBounds());
            }
        }
        return List.copyOf(result);
    }

    /**
     * 获取当前战场中所有坦克的只读视图，防止外部直接篡改内部集合。
     *
     * @return 不可修改的坦克列表视图
     */
    public List<Tank> getTanks() {
        return Collections.unmodifiableList(tanks);
    }

    /**
     * 获取当前战场中所有炮弹的只读视图。
     *
     * @return 不可修改的炮弹列表视图
     */
    public List<Bullet> getBullets() {
        return Collections.unmodifiableList(bullets);
    }

    /**
     * 获取当前战场中所有道具的只读视图。
     *
     * @return 不可修改的道具列表视图
     */
    public List<PowerUp> getPowerUps() {
        return Collections.unmodifiableList(powerUps);
    }

    /**
     * 安全移除已销毁的炮弹与道具，避免在逻辑迭代过程中直接删除元素引发并发修改异常。
     * 坦克实体保留在列表中（{@code isActive() == false}）以便对局状态机与渲染层读取结算信息。
     */
    public void cleanupInactiveEntities() {
        bullets.removeIf(bullet -> !bullet.isActive());
        powerUps.removeIf(powerUp -> !powerUp.isActive());
        walls.removeIf(wall -> !wall.isActive());
    }

    /**
     * 清空战场中的所有动态实体（坦克、炮弹、道具），保留墙体以便开启新回合。
     */
    public void clearDynamicEntities() {
        tanks.clear();
        bullets.clear();
        powerUps.clear();
    }

    /**
     * 清空战场中的全部实体（包含墙体、坦克、炮弹与道具），适用于切换地图。
     */
    public void clearAll() {
        walls.clear();
        tanks.clear();
        bullets.clear();
        powerUps.clear();
    }
}
