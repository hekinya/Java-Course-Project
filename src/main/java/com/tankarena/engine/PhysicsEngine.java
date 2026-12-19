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
 * 按固定步长推进坦克移动、开火、炮弹碰撞与道具拾取，并通过事件总线发布战场事件。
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
        List<RectBounds> wallBounds = world.getWallBounds();
        for (Bullet bullet : firedBullets) {
            // 贴墙开火时先修正出膛坐标，无法脱墙则销毁炮弹。
            Vector2D safePosition = CollisionResolver.pushOutOfWalls(
                    bullet.getPosition(), bullet.getRadius(), wallBounds);
            if (CollisionResolver.collidesWithAnyWall(safePosition, bullet.getRadius(), wallBounds)) {
                bullet.destroy();
                continue;
            }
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
     * 汇总炮弹在当前子步的墙体接触，推出重叠位置并按主碰撞面或双面墙角反射一次。
     *
     * @param bullet 待检测炮弹
     * @param wallBounds 墙体边界列表
     */
    private void resolveWallBounces(Bullet bullet, List<RectBounds> wallBounds) {
        Vector2D position = bullet.getPosition();
        Vector2D velocity = bullet.getVelocity();
        double radius = bullet.getRadius();
        Vector2D primaryNormal = null;
        Vector2D correctedPosition = position;
        double deepestPenetration = -1.0;
        boolean overlapping = false;
        boolean hitsVerticalFace = false;
        boolean hitsHorizontalFace = false;

        for (RectBounds wall : wallBounds) {
            if (!wall.intersectsCircle(position, radius)) {
                continue;
            }
            overlapping = true;
            Vector2D normal = CollisionResolver.collisionNormal(position, wall);
            if (velocity.dot(normal) >= 0.0) {
                continue;
            }

            // 仅用轴对齐的墙面法线识别双面拐角，避免把直墙接缝的斜法线当作第二个墙面。
            hitsVerticalFace |= normal.getY() == 0.0;
            hitsHorizontalFace |= normal.getX() == 0.0;
            Vector2D candidatePosition = CollisionResolver.depenetrate(position, radius, wall);
            // 推出距离包含相同的安全净距，可直接比较各接触面的穿透程度。
            double pushDistance = position.distanceTo(candidatePosition);
            if (pushDistance > deepestPenetration) {
                deepestPenetration = pushDistance;
                primaryNormal = normal;
                correctedPosition = candidatePosition;
            }
        }

        if (!overlapping) {
            return;
        }
        Vector2D safePosition = CollisionResolver.pushOutOfWalls(correctedPosition, radius, wallBounds);
        if (CollisionResolver.collidesWithAnyWall(safePosition, radius, wallBounds)) {
            bullet.destroy();
            return;
        }
        bullet.setPosition(safePosition);
        if (primaryNormal == null) {
            return;
        }

        double absNormalX = Math.abs(primaryNormal.getX());
        double absNormalY = Math.abs(primaryNormal.getY());
        boolean bounced;
        if ((hitsVerticalFace && hitsHorizontalFace) || absNormalX == absNormalY) {
            bounced = bullet.bounceCorner();
        } else if (absNormalX > absNormalY) {
            bounced = bullet.bounceX();
        } else {
            bounced = bullet.bounceY();
        }
        if (bounced) {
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
