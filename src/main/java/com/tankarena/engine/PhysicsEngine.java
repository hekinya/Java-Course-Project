package com.tankarena.engine;

import com.tankarena.config.GameConfig;
import com.tankarena.controller.ControlCommand;
import com.tankarena.controller.TankController;
import com.tankarena.event.GameEvent;
import com.tankarena.event.GameEventBus;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Bullet;
import com.tankarena.model.PowerUp;
import com.tankarena.model.Tank;
import com.tankarena.model.Wall;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 战场物理引擎，负责按固定时间步长统筹全场的实体更新、坦克移动与滑动碰撞、
 * 炮弹子步进镜像跳弹、命中扣血/护盾抵挡以及多态道具拾取结算。
 * 严格遵循「先完成全部领域状态更新，再经 {@link GameEventBus} 同步发布事件」的防重入原则，
 * 不直接依赖任何 UI 或音效类。
 */
public final class PhysicsEngine {

    /** 底层几何与碰撞求解器。 */
    private final CollisionResolver collisionResolver;

    /**
     * 使用默认碰撞求解器创建物理引擎。
     */
    public PhysicsEngine() {
        this(new CollisionResolver());
    }

    /**
     * 使用指定碰撞求解器创建物理引擎。
     *
     * @param collisionResolver 碰撞求解器，不能为空
     * @throws NullPointerException 如果碰撞求解器为 {@code null}
     */
    public PhysicsEngine(CollisionResolver collisionResolver) {
        this.collisionResolver = Objects.requireNonNull(collisionResolver, "碰撞求解器不能为空");
    }

    /**
     * 推进战场世界一个固定时间步长的完整物理模拟。
     *
     * @param world 当前战场世界容器，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @throws NullPointerException 如果战场世界为 {@code null}
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    public void step(GameWorld world, double deltaSeconds) {
        Objects.requireNonNull(world, "战场世界不能为空");
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间步长必须为非负有限数值");
        }

        GameEventBus eventBus = world.getEventBus();
        List<Wall> walls = world.getWalls();
        List<Tank> tanks = world.getTanks();

        // 1. 推进场上道具的悬浮旋转相位。
        for (PowerUp powerUp : world.getPowerUps()) {
            if (powerUp.isActive()) {
                powerUp.update(deltaSeconds);
            }
        }

        // 2. 更新每辆存活坦克的计时器、控制器决策、墙体滑动移动与开火。
        List<Tank> tankSnapshot = new ArrayList<>(tanks);
        for (Tank tank : tankSnapshot) {
            if (!tank.isActive()) {
                continue;
            }
            tank.update(deltaSeconds);

            TankController controller = tank.getController();
            if (controller == null) {
                continue;
            }
            ControlCommand command = controller.decide(tank, world, deltaSeconds);
            if (command == null) {
                command = ControlCommand.IDLE;
            }

            tank.updateOrientation(command, deltaSeconds);
            Vector2D desiredDisplacement = tank.computeDesiredDisplacement(command, deltaSeconds);
            if (!desiredDisplacement.isZero()) {
                Vector2D previousPos = tank.getPosition();
                Vector2D resolvedPos = collisionResolver.resolveTankMovement(
                        previousPos, desiredDisplacement, tank.getRadius(), walls
                );
                tank.setPosition(resolvedPos);
                double movedDistance = previousPos.distanceTo(resolvedPos);
                if (movedDistance > 0.0) {
                    tank.advanceTreadPhase(movedDistance);
                }
            }

            if (command.isFiring() && tank.canFire()) {
                List<Bullet> firedBullets = tank.fire();
                if (!firedBullets.isEmpty()) {
                    for (Bullet bullet : firedBullets) {
                        Vector2D safeSpawn = collisionResolver.resolveSafeBulletSpawn(
                                tank.getPosition(), bullet.getPosition(), bullet.getRadius(), walls
                        );
                        if (!safeSpawn.equals(bullet.getPosition())) {
                            bullet.resetSpawnPosition(safeSpawn);
                        }
                        world.addBullet(bullet);
                    }
                    // 三连发时取居中主炮弹（0° 方向）作为炮口闪光位置，单发时同样为索引 0。
                    Vector2D muzzlePos = firedBullets.get(firedBullets.size() / 2).getPosition();
                    eventBus.publish(GameEvent.bulletFired(muzzlePos, tank.getTeam(), tank.getId()));
                }
            }
        }

        // 3. 推离相互重叠的存活坦克。
        collisionResolver.resolveTankOverlaps(tankSnapshot, walls);

        // 4. 推进所有存活炮弹（寿命扣减 + 子步进跳弹反射 + 连续扫掠命中结算）。
        boolean selfDamageEnabled = GameConfig.isSelfDamageEnabled();
        List<Bullet> bulletSnapshot = new ArrayList<>(world.getBullets());
        for (Bullet bullet : bulletSnapshot) {
            if (!bullet.isActive()) {
                continue;
            }
            bullet.update(deltaSeconds);
            if (!bullet.isActive()) {
                continue;
            }

            CollisionResolver.BulletStepOutcome outcome = collisionResolver.advanceBullet(
                    bullet, deltaSeconds, walls, tankSnapshot, selfDamageEnabled
            );

            for (Vector2D bouncePoint : outcome.getBouncePoints()) {
                eventBus.publish(GameEvent.bulletBounced(bouncePoint, bullet.getTeam(), bullet.getId()));
            }

            Tank hitTank = outcome.getHitTank();
            if (hitTank != null && hitTank.isActive()) {
                // 严格遵循先完成伤害与存活状态更新，再发布受击/击毁事件。
                hitTank.takeDamage(1);
                boolean destroyedNow = !hitTank.isActive();
                Vector2D hitPos = outcome.getHitPosition();
                eventBus.publish(GameEvent.tankHit(hitPos, hitTank.getTeam(), bullet.getOwnerId(), hitTank.getId()));
                if (destroyedNow) {
                    eventBus.publish(
                            GameEvent.tankDestroyed(hitPos, hitTank.getTeam(), bullet.getOwnerId(), hitTank.getId())
                    );
                }
            }
        }

        // 5. 多态道具拾取检测：先执行 applyTo 与 destroy，再发布拾取事件。
        List<PowerUp> powerUpSnapshot = new ArrayList<>(world.getPowerUps());
        for (PowerUp powerUp : powerUpSnapshot) {
            if (!powerUp.isActive()) {
                continue;
            }
            for (Tank tank : tankSnapshot) {
                if (!tank.isActive()) {
                    continue;
                }
                if (tank.overlapsCircle(powerUp)) {
                    powerUp.applyTo(tank);
                    powerUp.destroy();
                    eventBus.publish(GameEvent.powerUpPicked(
                            powerUp.getPosition(), tank.getTeam(), tank.getId(), powerUp.getType()
                    ));
                    break;
                }
            }
        }

        // 6. 帧末安全清理失效的炮弹与道具实体。
        world.cleanupInactiveEntities();
    }

    /**
     * 获取当前物理引擎使用的碰撞求解器。
     *
     * @return 碰撞求解器实例
     */
    public CollisionResolver getCollisionResolver() {
        return collisionResolver;
    }
}
