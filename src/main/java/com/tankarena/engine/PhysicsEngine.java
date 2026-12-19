package com.tankarena.engine;

import com.tankarena.config.GameConfig;
import com.tankarena.controller.ControlCommand;
import com.tankarena.controller.TankController;
import com.tankarena.event.GameEvent;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Bullet;
import com.tankarena.model.PowerUp;
import com.tankarena.model.Tank;

import java.util.List;
import java.util.Objects;

/**
 * 【补齐说明】本类由 AI 助手按 M1 引擎需求补齐，负责按固定步长推进战场物理：
 * 坦克控制与墙体滑动、开火生成炮弹、炮弹子步进与镜面跳弹、炮弹命中坦克、道具拾取，
 * 并通过 {@code GameEventBus} 发布开火、反弹、受击、击毁与拾取领域事件。
 */
public final class PhysicsEngine {

    /** 被本引擎驱动的战场世界容器。 */
    private final GameWorld world;

    /**
     * 使用指定战场世界创建物理引擎。
     *
     * @param world 战场世界容器，不能为空
     * @throws NullPointerException 如果战场世界为 {@code null}
     */
    public PhysicsEngine(GameWorld world) {
        this.world = Objects.requireNonNull(world, "战场世界容器不能为空");
    }

    /**
     * 按固定时间步长推进一帧战场物理模拟。
     *
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    public void step(double deltaSeconds) {
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间步长必须为非负有限数值");
        }
        if (deltaSeconds == 0.0) {
            return;
        }
        updateTanks(deltaSeconds);
        updateBullets(deltaSeconds);
        updatePowerUps(deltaSeconds);
        world.removeInactiveEntities();
    }

    /**
     * 推进全部坦克：读取控制器指令、更新朝向与贴墙滑动位移、处理开火并扣减计时器。
     *
     * @param deltaSeconds 固定时间步长（秒）
     */
    private void updateTanks(double deltaSeconds) {
        List<RectBounds> wallBounds = world.getWallBounds();
        for (Tank tank : world.getTanks()) {
            if (!tank.isActive()) {
                continue;
            }
            tank.update(deltaSeconds);
            TankController controller = tank.getController();
            ControlCommand command = controller == null
                    ? ControlCommand.IDLE
                    : controller.decide(tank, world, deltaSeconds);
            if (command == null) {
                command = ControlCommand.IDLE;
            }
            tank.updateOrientation(command, deltaSeconds);
            Vector2D displacement = tank.computeDesiredDisplacement(command, deltaSeconds);
            if (!displacement.isZero()) {
                Vector2D previousPosition = tank.getPosition();
                Vector2D nextPosition = CollisionResolver.resolveTankMovement(
                        previousPosition, displacement, tank.getRadius(), wallBounds);
                tank.setPosition(nextPosition);
                tank.advanceTreadPhase(previousPosition.distanceTo(nextPosition));
            }
            if (command.isFiring() && tank.canFire()) {
                fireFrom(tank);
            }
        }
    }

    /**
     * 让坦克按当前炮塔朝向开火，把生成的炮弹加入世界并发布炮弹发射事件。
     *
     * @param tank 开火坦克
     */
    private void fireFrom(Tank tank) {
        List<Bullet> firedBullets = tank.fire();
        for (Bullet bullet : firedBullets) {
            // 贴墙开火时炮口可能落在墙体内部，先算出安全出膛坐标；已销毁的炮弹跳过。
            Vector2D safePosition = CollisionResolver.pushOutOfWalls(
                    bullet.getPosition(), bullet.getRadius(), world.getWallBounds());
            bullet.resetSpawnPosition(safePosition);
            world.addBullet(bullet);
            world.getEventBus().publish(
                    GameEvent.bulletFired(bullet.getPosition(), bullet.getTeam(), tank.getId()));
        }
    }

    /**
     * 推进全部炮弹：按子步进移动防止穿墙，处理墙面跳弹与坦克命中，并在寿命结束后清理。
     *
     * @param deltaSeconds 固定时间步长（秒）
     */
    private void updateBullets(double deltaSeconds) {
        List<RectBounds> wallBounds = world.getWallBounds();
        double subStepSeconds = deltaSeconds / GameConfig.BULLET_SUB_STEPS;
        for (Bullet bullet : world.getBullets()) {
            if (!bullet.isActive()) {
                continue;
            }
            for (int subStep = 0;
                    subStep < GameConfig.BULLET_SUB_STEPS && bullet.isActive();
                    subStep++) {
                Vector2D nextPosition = bullet.getPosition()
                        .add(bullet.getVelocity().scale(subStepSeconds));
                bullet.setPosition(nextPosition);
                resolveWallBounces(bullet, wallBounds);
                if (bullet.isActive()) {
                    bullet.recordTrailPoint();
                    resolveTankHits(bullet);
                }
            }
            if (bullet.isActive()) {
                bullet.update(deltaSeconds);
            }
        }
    }

    /**
     * 检测并处理单颗炮弹与所有墙体的镜面跳弹，按接触法线选择水平、竖直或 45 度墙角反射。
     *
     * @param bullet 待检测炮弹
     * @param wallBounds 墙体边界列表
     */
    private void resolveWallBounces(Bullet bullet, List<RectBounds> wallBounds) {
        for (RectBounds wall : wallBounds) {
            if (!bullet.isActive()) {
                return;
            }
            if (!wall.intersectsCircle(bullet.getPosition(), bullet.getRadius())) {
                continue;
            }
            Vector2D normal = CollisionResolver.collisionNormal(bullet.getPosition(), wall);
            Vector2D correctedPosition = CollisionResolver.depenetrate(
                    bullet.getPosition(), bullet.getRadius(), wall);
            bullet.setPosition(correctedPosition);
            // 法向速度已指向墙外时说明正在离开墙面，只需推出穿透而不再重复反弹。
            if (bullet.getVelocity().dot(normal) >= 0.0) {
                continue;
            }
            double absNormalX = Math.abs(normal.getX());
            double absNormalY = Math.abs(normal.getY());
            if (absNormalX > absNormalY) {
                bullet.bounceX();
            } else if (absNormalY > absNormalX) {
                bullet.bounceY();
            } else {
                bullet.bounceCorner();
            }
            world.getEventBus().publish(
                    GameEvent.bulletBounced(bullet.getPosition(), bullet.getTeam(), bullet.getId()));
        }
    }

    /**
     * 检测单颗炮弹是否命中可受伤的坦克，命中后扣血、销毁炮弹并发布受击或击毁事件。
     *
     * @param bullet 待检测炮弹
     */
    private void resolveTankHits(Bullet bullet) {
        for (Tank tank : world.getTanks()) {
            if (!tank.isActive() || !bullet.isActive()) {
                continue;
            }
            if (!bullet.overlapsCircle(tank)) {
                continue;
            }
            if (!canDamage(bullet, tank)) {
                continue;
            }
            tank.takeDamage(1);
            world.getEventBus().publish(GameEvent.tankHit(
                    bullet.getPosition(), tank.getTeam(), bullet.getOwnerId(), tank.getId()));
            bullet.destroy();
            if (!tank.isActive()) {
                world.getEventBus().publish(GameEvent.tankDestroyed(
                        tank.getPosition(), tank.getTeam(), bullet.getOwnerId(), tank.getId()));
            }
            return;
        }
    }

    /**
     * 判断炮弹是否允许伤害指定坦克：默认仅伤害敌方阵营；
     * 开启 {@link GameConfig#isSelfDamageEnabled()} 后，己方炮弹需至少发生一次墙面反弹才可自伤。
     *
     * @param bullet 飞行中的炮弹
     * @param tank 待判定坦克
     * @return 允许造成伤害时返回 {@code true}
     */
    private boolean canDamage(Bullet bullet, Tank tank) {
        if (bullet.getTeam() != tank.getTeam()) {
            return true;
        }
        return GameConfig.isSelfDamageEnabled() && bullet.getBounceCount() >= 1;
    }

    /**
     * 推进全部道具的悬浮相位并检测坦克拾取：应用多态增益效果、发布拾取事件并销毁道具。
     *
     * @param deltaSeconds 固定时间步长（秒）
     */
    private void updatePowerUps(double deltaSeconds) {
        for (PowerUp powerUp : world.getPowerUps()) {
            if (!powerUp.isActive()) {
                continue;
            }
            // 【补齐说明：合并 PR #21】接入 PowerUp 悬浮旋转相位推进，供渲染快照读取。
            powerUp.update(deltaSeconds);
            for (Tank tank : world.getTanks()) {
                if (!tank.isActive() || !powerUp.overlapsCircle(tank)) {
                    continue;
                }
                powerUp.applyTo(tank);
                world.getEventBus().publish(GameEvent.powerUpPicked(
                        powerUp.getPosition(), tank.getTeam(), tank.getId(), powerUp.getType()));
                powerUp.destroy();
                break;
            }
        }
    }
}
