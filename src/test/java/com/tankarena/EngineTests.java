package com.tankarena;

import com.tankarena.config.Direction;
import com.tankarena.config.GameConfig;
import com.tankarena.config.PowerUpType;
import com.tankarena.config.Team;
import com.tankarena.controller.ControlCommand;
import com.tankarena.controller.InputState;
import com.tankarena.controller.PlayerController;
import com.tankarena.controller.TankController;
import com.tankarena.engine.GameLoop;
import com.tankarena.engine.GameWorld;
import com.tankarena.engine.PhysicsEngine;
import com.tankarena.event.GameEvent;
import com.tankarena.event.GameEventBus;
import com.tankarena.event.GameEventListener;
import com.tankarena.event.GameEventType;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Bullet;
import com.tankarena.model.PowerUp;
import com.tankarena.model.ShieldPowerUp;
import com.tankarena.model.SpeedBoostPowerUp;
import com.tankarena.model.Tank;
import com.tankarena.model.TripleShotPowerUp;
import com.tankarena.model.Wall;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 成员 A 负责的核心公共契约、实体继承体系与物理引擎单元测试套件。
 * 覆盖 {@code config}、{@code math}、{@code event}、{@code controller}、{@code model} 与 {@code engine} 全部核心不变量。
 */
public final class EngineTests {

    /** 浮点断言比较容差。 */
    private static final double EPSILON = 1e-6;

    /**
     * 私有构造方法，禁止外部实例化测试工具类。
     */
    private EngineTests() {
    }

    /**
     * 执行成员 A 模块的全部断言测试用例。
     */
    public static void runAll() {
        testConfigAndDirection();
        testVector2DOperations();
        testRectBoundsGeometry();
        testEventBusAndSnapshotSafety();
        testControllerAndWorldContracts();
        testTankCombatAndPolymorphicPowerUps();
        testTankWallSlidingAndOverlapSeparation();
        testBulletRicochetMaxBouncesLifetimeAndAntiTunneling();
        testPhysicsCombatSelfDamageAndEventOrdering();
        testGameLoopAccumulatorPauseAndClamp();
        testEdgeCasesCornerBounceEntryHitTripleMuzzleAndPauseRender();
        System.out.println("[PASS] EngineTests 全部断言通过");
    }

    /**
     * 验证全局配置常量、自伤规则开关、阵营枚举与八方向归一化计算。
     */
    private static void testConfigAndDirection() {
        assert GameConfig.ARENA_WIDTH == 960 : "战场宽度应为 960";
        assert GameConfig.ARENA_HEIGHT == 600 : "战场高度应为 600";
        assert Math.abs(GameConfig.FIXED_TIME_STEP - (1.0 / 60.0)) < EPSILON : "固定时间步长应为 1/60 秒";
        assert Team.BLUE.opposite() == Team.RED : "蓝方的敌对阵营应为红方";
        assert Team.RED.opposite() == Team.BLUE : "红方的敌对阵营应为蓝方";

        boolean originalSelfDamage = GameConfig.isSelfDamageEnabled();
        try {
            GameConfig.setSelfDamageEnabled(true);
            assert GameConfig.isSelfDamageEnabled() : "开启自伤开关后应返回 true";
            GameConfig.setSelfDamageEnabled(false);
            assert !GameConfig.isSelfDamageEnabled() : "关闭自伤开关后应返回 false";
        } finally {
            GameConfig.setSelfDamageEnabled(originalSelfDamage);
        }

        assert Direction.fromAxes(0, 0) == Direction.NONE : "零输入应映射为静止";
        assert !Direction.NONE.isMoving() : "静止方向不应处于移动状态";
        assert Direction.fromAxes(-5, 9) == Direction.DOWN_LEFT : "任意非零输入应按符号映射为左下";
        double diagonalLength = Math.hypot(Direction.UP_RIGHT.getUnitX(), Direction.UP_RIGHT.getUnitY());
        assert Math.abs(diagonalLength - 1.0) < EPSILON : "斜向单位向量长度应归一化为 1";
    }

    /**
     * 验证不可变二维向量的算术运算、归一化、点积、距离与旋转。
     */
    private static void testVector2DOperations() {
        Vector2D a = Vector2D.of(3.0, 4.0);
        Vector2D b = Vector2D.of(1.0, -2.0);

        assert Math.abs(a.length() - 5.0) < EPSILON : "(3, 4) 的模长应为 5";
        assert a.add(b).equals(Vector2D.of(4.0, 2.0)) : "向量加法结果不正确";
        assert a.subtract(b).equals(Vector2D.of(2.0, 6.0)) : "向量减法结果不正确";
        assert b.scale(2.0).equals(Vector2D.of(2.0, -4.0)) : "向量数乘结果不正确";
        assert Math.abs(a.dot(b) - (-5.0)) < EPSILON : "向量点积结果不正确";
        assert Math.abs(a.normalize().length() - 1.0) < EPSILON : "归一化向量长度应为 1";
        assert Vector2D.ZERO.normalize().equals(Vector2D.ZERO) : "零向量归一化应返回零向量";

        Vector2D rotated = Vector2D.of(1.0, 0.0).rotate(Math.PI / 2.0);
        assert Math.abs(rotated.getX()) < EPSILON && Math.abs(rotated.getY() - 1.0) < EPSILON
                : "(1, 0) 旋转 90 度应接近 (0, 1)";
    }

    /**
     * 验证 AABB 矩形的包含判断、矩形相交、钳制最近点与圆-矩形碰撞检测。
     */
    private static void testRectBoundsGeometry() {
        RectBounds wall = new RectBounds(40.0, 40.0, 40.0, 40.0);
        assert wall.contains(40.0, 40.0) : "矩形应包含自身边界点";
        assert wall.contains(Vector2D.of(60.0, 60.0)) : "矩形应包含中心点";
        assert !wall.contains(81.0, 60.0) : "矩形外部点不应被包含";

        assert wall.intersects(new RectBounds(70.0, 70.0, 20.0, 20.0)) : "重叠矩形应判定相交";
        assert !wall.intersects(new RectBounds(80.0, 40.0, 40.0, 40.0)) : "仅贴边不重叠矩形不应判定相交";

        Vector2D closest = wall.closestPointTo(Vector2D.of(100.0, 50.0));
        assert closest.equals(Vector2D.of(80.0, 50.0)) : "右侧点到矩形最近点应钳制在右边界";
        assert wall.intersectsCircle(Vector2D.of(85.0, 60.0), 5.0) : "相切的圆应判定与矩形碰撞";
        assert !wall.intersectsCircle(Vector2D.of(86.0, 60.0), 5.0) : "相离的圆不应判定与矩形碰撞";

        boolean caughtNegativeSize = false;
        try {
            new RectBounds(0.0, 0.0, -1.0, 10.0);
        } catch (IllegalArgumentException expected) {
            caughtNegativeSize = true;
        }
        assert caughtNegativeSize : "负宽高创建矩形应抛出 IllegalArgumentException";
    }

    /**
     * 验证事件总线的全局/定向分发、防重复订阅以及回调中修改订阅的快照安全性。
     */
    private static void testEventBusAndSnapshotSafety() {
        GameEventBus bus = new GameEventBus();
        List<GameEvent> receivedTyped = new ArrayList<>();
        List<GameEvent> receivedGlobal = new ArrayList<>();

        GameEventListener typedListener = receivedTyped::add;
        GameEventListener globalListener = receivedGlobal::add;

        bus.subscribe(GameEventType.BULLET_BOUNCED, typedListener);
        bus.subscribe(GameEventType.BULLET_BOUNCED, typedListener);
        bus.subscribe(globalListener);
        bus.subscribe(globalListener);

        assert bus.getTypedListenerCount(GameEventType.BULLET_BOUNCED) == 1 : "重复定向订阅应自动去重";
        assert bus.getGlobalListenerCount() == 1 : "重复全局订阅应自动去重";

        final GameEventListener[] oneShotHolder = new GameEventListener[1];
        oneShotHolder[0] = event -> bus.unsubscribe(GameEventType.BULLET_BOUNCED, oneShotHolder[0]);
        bus.subscribe(GameEventType.BULLET_BOUNCED, oneShotHolder[0]);

        GameEvent bounceEvent = GameEvent.bulletBounced(Vector2D.of(120.0, 80.0), Team.BLUE, "bullet-1");
        bus.publish(bounceEvent);
        assert receivedTyped.size() == 1 && receivedTyped.get(0).equals(bounceEvent) : "定向监听器应收到反弹事件";
        assert receivedGlobal.size() == 1 && receivedGlobal.get(0).equals(bounceEvent) : "全局监听器应收到反弹事件";
        assert bus.getTypedListenerCount(GameEventType.BULLET_BOUNCED) == 1 : "一次性监听器应在回调后成功退订";

        GameEvent pickupEvent = GameEvent.powerUpPicked(
                Vector2D.of(200.0, 200.0), Team.RED, "tank-2", PowerUpType.SHIELD
        );
        bus.publish(pickupEvent);
        assert receivedTyped.size() == 1 : "无关事件不应分发给反弹定向监听器";
        assert receivedGlobal.size() == 2 : "全局监听器应收到道具拾取事件";

        bus.unsubscribe(globalListener);
        assert bus.getGlobalListenerCount() == 0 : "取消订阅后全局监听器数量应为 0";

        // 验证单个监听器抛出运行时异常时不会阻断后续监听器接收事件。
        List<GameEvent> survivorReceived = new ArrayList<>();
        bus.subscribe(GameEventType.TANK_HIT, event -> {
            throw new IllegalStateException("模拟音频设备不可用异常");
        });
        bus.subscribe(GameEventType.TANK_HIT, survivorReceived::add);
        GameEvent hitEvent = GameEvent.tankHit(Vector2D.of(100.0, 100.0), Team.RED, "bullet-2", "tank-2");
        bus.publish(hitEvent);
        assert survivorReceived.size() == 1 && survivorReceived.get(0).equals(hitEvent)
                : "前序监听器抛出异常时，后续监听器仍应正常收到事件";
    }

    /**
     * 验证输入快照、控制指令、玩家控制器及战场世界只读集合契约。
     */
    private static void testControllerAndWorldContracts() {
        InputState diagonalFire = new InputState(true, false, false, true, true);
        assert diagonalFire.toDirection() == Direction.UP_RIGHT : "上+右键应合成为右上方向";

        InputState canceledAxes = new InputState(true, true, true, true, false);
        assert canceledAxes.toDirection() == Direction.NONE : "四键同时按下应互相抵消为静止";

        ControlCommand aimedCommand = ControlCommand.withAim(Direction.RIGHT, true, Math.PI / 4.0);
        assert aimedCommand.hasExplicitAimAngle() : "显式瞄准指令应标记存在瞄准角";
        assert Math.abs(aimedCommand.getMoveVector().length() - 1.0) < EPSILON : "移动向量应为单位长度";

        boolean caughtInvalidAim = false;
        try {
            ControlCommand.withAim(Direction.NONE, false, Double.NaN);
        } catch (IllegalArgumentException expected) {
            caughtInvalidAim = true;
        }
        assert caughtInvalidAim : "NaN 瞄准角应抛出 IllegalArgumentException";

        GameWorld world = new GameWorld();
        Tank blueTank = new Tank("player-1", Team.BLUE, Vector2D.of(80.0, 80.0));
        world.addTank(blueTank);
        assert world.getTanks().size() == 1 : "战场中应包含 1 辆坦克";

        boolean caughtUnmodifiable = false;
        try {
            world.getTanks().clear();
        } catch (UnsupportedOperationException expected) {
            caughtUnmodifiable = true;
        }
        assert caughtUnmodifiable : "GameWorld.getTanks() 应返回不可修改视图";

        PlayerController playerController = new PlayerController();
        TankController strategyView = playerController;
        playerController.updateInput(diagonalFire);
        ControlCommand command = strategyView.decide(blueTank, world, GameConfig.FIXED_TIME_STEP);
        assert command.getMoveDirection() == Direction.UP_RIGHT && command.isFiring()
                : "玩家控制器应将输入快照正确转换为控制指令";

        playerController.resetInput();
        ControlCommand idleCommand = strategyView.decide(blueTank, world, GameConfig.FIXED_TIME_STEP);
        assert idleCommand.equals(ControlCommand.IDLE) : "重置输入后应输出空指令";

        // 验证 PlayerController.decide 拦截负数、NaN 与正无穷时间步长。
        for (double invalidDt : new double[]{-0.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            boolean caughtInvalidDt = false;
            try {
                playerController.decide(blueTank, world, invalidDt);
            } catch (IllegalArgumentException expected) {
                caughtInvalidDt = true;
            }
            assert caughtInvalidDt : "非法时间步长 " + invalidDt + " 应抛出 IllegalArgumentException";
        }

        // 验证 Tank.setTurretAngle 拦截 NaN 与无穷大朝向角度。
        for (double invalidAngle : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            boolean caughtInvalidAngle = false;
            try {
                blueTank.setTurretAngle(invalidAngle);
            } catch (IllegalArgumentException expected) {
                caughtInvalidAngle = true;
            }
            assert caughtInvalidAngle : "非法炮塔角度 " + invalidAngle + " 应抛出 IllegalArgumentException";
        }
    }

    /**
     * 验证坦克血量、护盾抵挡、多态三种道具效果、三连发扇形角度、炮塔最短弧插值与非有限参数校验。
     */
    private static void testTankCombatAndPolymorphicPowerUps() {
        Tank tank = new Tank("tank-blue", Team.BLUE, Vector2D.of(200.0, 200.0));
        assert tank.getHealth() == GameConfig.TANK_DEFAULT_HEALTH : "坦克默认血量应为 3";
        assert tank.isActive() && tank.canFire() : "新坦克应处于存活且可开火状态";

        // 1. 多态调用三种道具 applyTo，验证护盾/加速/散射效果。
        PowerUp shield = PowerUp.create("p-shield", PowerUpType.SHIELD, Vector2D.of(200.0, 200.0));
        PowerUp speed = PowerUp.create("p-speed", PowerUpType.SPEED_BOOST, Vector2D.of(200.0, 200.0));
        PowerUp triple = PowerUp.create("p-triple", PowerUpType.TRIPLE_SHOT, Vector2D.of(200.0, 200.0));
        assert shield instanceof ShieldPowerUp : "SHIELD 工厂应返回 ShieldPowerUp";
        assert speed instanceof SpeedBoostPowerUp : "SPEED_BOOST 工厂应返回 SpeedBoostPowerUp";
        assert triple instanceof TripleShotPowerUp : "TRIPLE_SHOT 工厂应返回 TripleShotPowerUp";

        for (PowerUp item : List.of(shield, speed, triple)) {
            item.applyTo(tank);
        }
        assert tank.getShieldCharges() == 1 : "护盾道具应提供 1 层护盾";
        assert tank.hasSpeedBoost() : "加速道具应激活加速状态";
        assert Math.abs(tank.getCurrentMoveSpeed() - GameConfig.TANK_MOVE_SPEED * GameConfig.SPEED_BOOST_MULTIPLIER) < EPSILON
                : "加速状态下移速应提升至 1.45 倍";
        assert tank.getTripleShotAmmo() == GameConfig.TRIPLE_SHOT_AMMO_COUNT : "散射道具应补充 3 发强化弹药";

        // 2. 护盾抵挡伤害不扣血，后续 3 次伤害击毁坦克。
        assert !tank.takeDamage(1) : "护盾抵挡时应返回 false 且不扣生命值";
        assert tank.getShieldCharges() == 0 && tank.getHealth() == 3 : "护盾消耗后血量仍应为 3";
        assert tank.takeDamage(1) && tank.getHealth() == 2 : "第 1 次实伤后血量应为 2";

        // 3. 三连发开火产生 3 颗扇形 ±15° 炮弹并进入冷却。
        tank.setTurretAngle(0.0);
        List<Bullet> tripleBullets = tank.fire();
        assert tripleBullets.size() == 3 : "持有散射弹药时应一次齐射 3 颗炮弹";
        assert !tank.canFire() : "开火后应立即进入冷却";
        assert tank.getTripleShotAmmo() == GameConfig.TRIPLE_SHOT_AMMO_COUNT - 1 : "开火后应消耗 1 发散射弹药";
        double angleSpread = Math.abs(tripleBullets.get(2).getVelocity().angle() - tripleBullets.get(0).getVelocity().angle());
        assert Math.abs(angleSpread - GameConfig.TRIPLE_SHOT_SPREAD_RADIANS * 2.0) < 1e-4
                : "三连发最外侧两发炮弹夹角应为 30 度";

        // 4. 加速到期自动恢复基础移速。
        tank.update(GameConfig.SPEED_BOOST_DURATION_SECONDS + 0.1);
        assert !tank.hasSpeedBoost() && Math.abs(tank.getCurrentMoveSpeed() - GameConfig.TANK_MOVE_SPEED) < EPSILON
                : "加速到期后应恢复基础移速";

        // 5. 炮塔跨 ±π 边界应走最短弧插值（例如从 170° 转向 -170° 应正向跨过 π，而非逆向绕远路）。
        tank.setTurretAngle(Math.toRadians(170.0));
        tank.updateOrientation(ControlCommand.withAim(Direction.NONE, false, Math.toRadians(-170.0)), 0.01);
        assert tank.getTurretAngle() > Math.toRadians(170.0) || tank.getTurretAngle() < Math.toRadians(-170.0)
                : "炮塔转向应沿最短弧跨过 ±π 边界";

        // 6. 校验非有限数值与非法参数拦截。
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            boolean caughtTurret = false;
            try {
                tank.setTurretAngle(invalid);
            } catch (IllegalArgumentException expected) {
                caughtTurret = true;
            }
            assert caughtTurret : "Tank.setTurretAngle 应拦截非有限值: " + invalid;

            boolean caughtUpdate = false;
            try {
                tank.update(invalid);
            } catch (IllegalArgumentException expected) {
                caughtUpdate = true;
            }
            assert caughtUpdate : "Tank.update 应拦截非有限时间步长: " + invalid;
        }
    }

    /**
     * 验证坦克斜向贴墙时的分轴平滑滑动不卡死、不穿墙，以及多辆重叠坦克的对称推离。
     */
    private static void testTankWallSlidingAndOverlapSeparation() {
        GameWorld world = new GameWorld();
        // 放置一整条顶部水平墙体 y in [0, 40]。
        world.addWall(new Wall("top-wall", new RectBounds(0.0, 0.0, 960.0, 40.0)));

        PlayerController controller = new PlayerController(new InputState(true, false, false, true, false));
        Tank slider = new Tank("p1", Team.BLUE, Vector2D.of(200.0, 60.0), controller);
        world.addTank(slider);

        PhysicsEngine engine = new PhysicsEngine();
        for (int frame = 0; frame < 60; frame++) {
            engine.step(world, GameConfig.FIXED_TIME_STEP);
            assert slider.getPosition().getY() >= 40.0 + GameConfig.TANK_RADIUS - 0.05
                    : "坦克绝不能穿透顶部墙体，当前 Y=" + slider.getPosition().getY();
        }
        assert slider.getPosition().getX() > 280.0
                : "按住右上斜向贴墙时坦克应沿墙面顺滑右移，当前 X=" + slider.getPosition().getX();

        // 验证两辆重叠坦克会被物理引擎平滑推离至至少 2 * TANK_RADIUS 间距。
        GameWorld overlapWorld = new GameWorld();
        Tank t1 = new Tank("t1", Team.BLUE, Vector2D.of(300.0, 300.0));
        Tank t2 = new Tank("t2", Team.RED, Vector2D.of(310.0, 300.0));
        overlapWorld.addTank(t1);
        overlapWorld.addTank(t2);
        engine.step(overlapWorld, GameConfig.FIXED_TIME_STEP);
        assert t1.getPosition().distanceTo(t2.getPosition()) >= GameConfig.TANK_RADIUS * 2.0 - 0.05
                : "重叠坦克应被推离至不重叠间距";
    }

    /**
     * 使用独立解析公式验证炮弹精确镜像反射、最大 4 次反弹上限、5 秒自然消散、高速防穿薄墙与贴墙开火防穿墙。
     */
    private static void testBulletRicochetMaxBouncesLifetimeAndAntiTunneling() {
        PhysicsEngine engine = new PhysicsEngine();

        // 1. 精确镜像反射与事件/尾迹验证：炮弹从 (200, 100) 以 (300, -300) 射向 y=40 水平墙，理论接触点为 (255, 45)。
        GameWorld bounceWorld = new GameWorld();
        bounceWorld.addWall(new Wall("top", new RectBounds(0.0, 0.0, 960.0, 40.0)));
        List<GameEvent> bounceEvents = new ArrayList<>();
        bounceWorld.getEventBus().subscribe(GameEventType.BULLET_BOUNCED, bounceEvents::add);

        Bullet angledBullet = new Bullet(
                "b-angled", "p1", Team.BLUE, Vector2D.of(200.0, 100.0), Vector2D.of(300.0, -300.0)
        );
        bounceWorld.addBullet(angledBullet);
        for (int frame = 0; frame < 20; frame++) {
            engine.step(bounceWorld, GameConfig.FIXED_TIME_STEP);
        }
        assert bounceEvents.size() == 1 : "应精确触发 1 次墙面反弹事件";
        Vector2D actualContact = bounceEvents.get(0).getPosition();
        assert Math.abs(actualContact.getX() - 255.0) < 0.05 && Math.abs(actualContact.getY() - 45.0) < 0.05
                : "独立解析公式期望反弹点 (255, 45)，实际为 " + actualContact;
        assert angledBullet.getVelocity().getX() > 0.0 && angledBullet.getVelocity().getY() > 0.0
                : "撞水平顶墙后应保持 vx>0 且翻转 vy>0";
        assert angledBullet.getRemainingBounces() == GameConfig.BULLET_MAX_BOUNCES - 1
                : "反弹 1 次后剩余反弹次数应为 3";
        assert angledBullet.getTrailPoints().size() >= 2 : "反弹后尾迹队列应包含发射点与折点";

        // 2. 最大 4 次反弹上限验证：两堵近距离竖墙之间水平来回反弹，第 5 次撞墙应销毁并清理。
        GameWorld corridorWorld = new GameWorld();
        corridorWorld.addWall(new Wall("left", new RectBounds(100.0, 0.0, 40.0, 600.0)));
        corridorWorld.addWall(new Wall("right", new RectBounds(220.0, 0.0, 40.0, 600.0)));
        AtomicInteger corridorBounces = new AtomicInteger(0);
        corridorWorld.getEventBus().subscribe(GameEventType.BULLET_BOUNCED, e -> corridorBounces.incrementAndGet());

        Bullet pingPong = new Bullet(
                "b-pingpong", "p1", Team.BLUE, Vector2D.of(180.0, 300.0), Vector2D.of(GameConfig.BULLET_SPEED, 0.0)
        );
        corridorWorld.addBullet(pingPong);
        for (int frame = 0; frame < 120; frame++) {
            engine.step(corridorWorld, GameConfig.FIXED_TIME_STEP);
        }
        assert corridorBounces.get() == GameConfig.BULLET_MAX_BOUNCES
                : "炮弹应精确反弹 4 次后在第 5 次撞墙时消散，实际反弹次数=" + corridorBounces.get();
        assert corridorWorld.getBullets().isEmpty() : "耗尽反弹次数后炮弹应已被清理出战场";

        // 3. 5 秒存活时间（TTL）自然消散验证。
        GameWorld ttlWorld = new GameWorld();
        Bullet ttlBullet = new Bullet("b-ttl", "p1", Team.BLUE, Vector2D.of(100.0, 300.0), Vector2D.of(60.0, 0.0));
        ttlWorld.addBullet(ttlBullet);
        for (int frame = 0; frame < 305; frame++) {
            engine.step(ttlWorld, GameConfig.FIXED_TIME_STEP);
        }
        assert ttlWorld.getBullets().isEmpty() : "存活满 5 秒后炮弹应自然消散并被清理";

        // 4. 高速防穿薄墙验证：以 1200px/s 射向 10px 薄墙，绝不可穿墙到右侧 x > 310。
        GameWorld thinWallWorld = new GameWorld();
        thinWallWorld.addWall(new Wall("thin", new RectBounds(300.0, 0.0, 10.0, 600.0)));
        Bullet fastBullet = new Bullet("b-fast", "p1", Team.BLUE, Vector2D.of(260.0, 300.0), Vector2D.of(1200.0, 0.0));
        thinWallWorld.addBullet(fastBullet);
        for (int frame = 0; frame < 10; frame++) {
            engine.step(thinWallWorld, GameConfig.FIXED_TIME_STEP);
            assert fastBullet.getPosition().getX() <= 300.0 - GameConfig.BULLET_RADIUS + 0.05
                    : "高速炮弹绝不能穿透 10px 薄墙，当前 X=" + fastBullet.getPosition().getX();
        }
        assert fastBullet.getVelocity().getX() < 0.0 : "撞击薄墙后速度应已镜像反向";

        // 5. 坦克紧贴竖墙开火防炮口穿墙验证。
        GameWorld flushWorld = new GameWorld();
        flushWorld.addWall(new Wall("barrier", new RectBounds(300.0, 0.0, 40.0, 600.0)));
        PlayerController fireRight = new PlayerController(new InputState(false, false, false, false, true));
        Tank flushTank = new Tank("flush-p1", Team.BLUE, Vector2D.of(285.0, 300.0), fireRight);
        flushTank.setTurretAngle(0.0);
        flushWorld.addTank(flushTank);
        for (int frame = 0; frame < 5; frame++) {
            engine.step(flushWorld, GameConfig.FIXED_TIME_STEP);
            for (Bullet b : flushWorld.getBullets()) {
                assert b.getPosition().getX() <= 300.0 - GameConfig.BULLET_RADIUS + 0.1
                        : "贴墙开火的炮弹绝不能从墙体另一侧穿出，当前 X=" + b.getPosition().getX();
            }
        }
    }

    /**
     * 验证战斗命中先改状态再发事件、道具拾取先改状态再发事件，以及 {@code selfDamageEnabled} 自伤规则开关。
     */
    private static void testPhysicsCombatSelfDamageAndEventOrdering() {
        PhysicsEngine engine = new PhysicsEngine();

        // 1. 命中击毁与状态先行顺序验证。
        GameWorld combatWorld = new GameWorld();
        Tank victim = new Tank("red-victim", Team.RED, Vector2D.of(260.0, 200.0));
        victim.takeDamage(2); // 剩余 1 点血
        combatWorld.addTank(victim);

        AtomicBoolean hitSawZeroHealth = new AtomicBoolean(false);
        AtomicBoolean destroyedSawInactive = new AtomicBoolean(false);
        combatWorld.getEventBus().subscribe(GameEventType.TANK_HIT, event -> {
            assert victim.getHealth() == 0 && !victim.isActive()
                    : "发布 TANK_HIT 时坦克生命值与存活状态应已完成更新";
            hitSawZeroHealth.set(true);
        });
        combatWorld.getEventBus().subscribe(GameEventType.TANK_DESTROYED, event -> {
            assert !victim.isActive() : "发布 TANK_DESTROYED 时坦克应已标记为失效";
            destroyedSawInactive.set(true);
        });

        Bullet lethalBullet = new Bullet(
                "b-lethal", "blue-1", Team.BLUE, Vector2D.of(200.0, 200.0), Vector2D.of(GameConfig.BULLET_SPEED, 0.0)
        );
        combatWorld.addBullet(lethalBullet);
        for (int frame = 0; frame < 15; frame++) {
            engine.step(combatWorld, GameConfig.FIXED_TIME_STEP);
        }
        assert hitSawZeroHealth.get() && destroyedSawInactive.get() : "致命命中应先更新状态再依次触发受击与击毁事件";
        assert combatWorld.getBullets().isEmpty() : "命中目标后炮弹应被销毁并清理";

        // 2. 道具拾取多态生效与状态先行顺序验证。
        GameWorld pickupWorld = new GameWorld();
        Tank picker = new Tank("blue-picker", Team.BLUE, Vector2D.of(300.0, 300.0));
        pickupWorld.addTank(picker);
        PowerUp spawned = pickupWorld.spawnPowerUp(PowerUpType.SHIELD, Vector2D.of(310.0, 300.0));
        AtomicBoolean pickupVerified = new AtomicBoolean(false);
        pickupWorld.getEventBus().subscribe(GameEventType.POWER_UP_PICKED, event -> {
            assert picker.hasShield() && !spawned.isActive()
                    : "发布 POWER_UP_PICKED 时护盾应已生效且道具已销毁";
            pickupVerified.set(true);
        });
        engine.step(pickupWorld, GameConfig.FIXED_TIME_STEP);
        assert pickupVerified.get() && pickupWorld.getPowerUps().isEmpty() : "道具拾取后应触发事件并清理出战场";

        // 3. 跳弹自伤开关验证（使用 try-finally 恢复全局开关）。
        boolean originalSelfDamage = GameConfig.isSelfDamageEnabled();
        try {
            // 关闭自伤：反弹回来的己方炮弹不应伤害发射者。
            GameConfig.setSelfDamageEnabled(false);
            Tank safeShooter = simulateSelfRicochet(engine);
            assert safeShooter.getHealth() == GameConfig.TANK_DEFAULT_HEALTH
                    : "关闭跳弹自伤时，反弹炮弹不应伤害发射者自身";

            // 开启自伤：经过 1 次反弹回到己方身上的炮弹应扣除 1 点生命值。
            GameConfig.setSelfDamageEnabled(true);
            Tank hurtShooter = simulateSelfRicochet(engine);
            assert hurtShooter.getHealth() == GameConfig.TANK_DEFAULT_HEALTH - 1
                    : "开启跳弹自伤时，经过反弹的炮弹应击中并伤害发射者自身";
        } finally {
            GameConfig.setSelfDamageEnabled(originalSelfDamage);
        }
    }

    /**
     * 辅助仿真：让坦克向右侧竖墙垂直发射一发炮弹并反弹回自身，用于验证跳弹自伤开关。
     *
     * @param engine 物理引擎
     * @return 仿真结束后的发射坦克实例
     */
    private static Tank simulateSelfRicochet(PhysicsEngine engine) {
        GameWorld world = new GameWorld();
        world.addWall(new Wall("reflect-wall", new RectBounds(300.0, 0.0, 40.0, 600.0)));
        Tank shooter = new Tank("self-shooter", Team.BLUE, Vector2D.of(220.0, 300.0));
        shooter.setTurretAngle(0.0);
        world.addTank(shooter);
        for (Bullet bullet : shooter.fire()) {
            world.addBullet(bullet);
        }
        for (int frame = 0; frame < 45; frame++) {
            engine.step(world, GameConfig.FIXED_TIME_STEP);
        }
        return shooter;
    }

    /**
     * 验证 60 FPS 固定步长主循环的时间累积器、暂停语义、卡顿钳制与后台线程安全启停。
     */
    private static void testGameLoopAccumulatorPauseAndClamp() {
        AtomicInteger updateCount = new AtomicInteger(0);
        AtomicInteger renderCount = new AtomicInteger(0);
        GameLoop loop = new GameLoop(
                dt -> {
                    assert Math.abs(dt - GameConfig.FIXED_TIME_STEP) < EPSILON : "每次回调步长应严格等于 1/60 秒";
                    updateCount.incrementAndGet();
                },
                renderCount::incrementAndGet
        );

        int steps = loop.advance(GameConfig.FIXED_TIME_STEP * 3.0);
        assert steps == 3 && updateCount.get() == 3 && renderCount.get() == 1
                : "推进 3 帧时间应执行 3 次固定物理步与 1 次渲染";

        loop.pause();
        assert loop.isPaused() && loop.advance(0.1) == 0 : "暂停期间推进时间应返回 0 步";
        assert updateCount.get() == 3 : "暂停期间不应触发物理更新回调";
        loop.resume();

        // 模拟切屏 2 秒卡顿，验证死亡螺旋钳制（最多只按 MAX_FRAME_DELTA_SECONDS=0.25s 执行 15 步）。
        int clampedSteps = loop.advance(2.0);
        assert clampedSteps == 15 : "2 秒卡顿应被钳制为最多 15 步，实际步数=" + clampedSteps;

        for (double invalid : new double[]{-0.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            boolean caught = false;
            try {
                loop.advance(invalid);
            } catch (IllegalArgumentException expected) {
                caught = true;
            }
            assert caught : "GameLoop.advance 应拦截非法流逝时间: " + invalid;
        }

        // 验证后台守护线程可正常启停且不泄漏运行状态。
        loop.start();
        assert loop.isRunning() : "start() 后主循环应处于运行状态";
        loop.stop();
        assert !loop.isRunning() : "stop() 后主循环应已安全停止";
    }

    /**
     * 回归验证内直角双墙反弹、精确圆周入射命中点、三连发居中炮口事件、玩家控制器非有限步长拦截与暂停渲染回调。
     */
    private static void testEdgeCasesCornerBounceEntryHitTripleMuzzleAndPauseRender() {
        PhysicsEngine engine = new PhysicsEngine();

        // 1. 内直角双墙交汇反弹：顶墙 y in [0,40] 与右墙 x in [300,340] 组成内直角，45 度斜射应双轴反向且不穿墙。
        GameWorld cornerWorld = new GameWorld();
        cornerWorld.addWall(new Wall("corner-top", new RectBounds(0.0, 0.0, 960.0, 40.0)));
        cornerWorld.addWall(new Wall("corner-right", new RectBounds(300.0, 40.0, 40.0, 560.0)));
        Bullet cornerBullet = new Bullet(
                "b-corner", "p1", Team.BLUE, Vector2D.of(245.0, 95.0), Vector2D.of(300.0, -300.0)
        );
        cornerWorld.addBullet(cornerBullet);
        for (int frame = 0; frame < 15; frame++) {
            engine.step(cornerWorld, GameConfig.FIXED_TIME_STEP);
            assert cornerBullet.getPosition().getX() <= 300.0 - GameConfig.BULLET_RADIUS + 0.05
                    && cornerBullet.getPosition().getY() >= 40.0 + GameConfig.BULLET_RADIUS - 0.05
                    : "内直角反弹炮弹绝不能穿透任一墙体，当前位置=" + cornerBullet.getPosition();
        }
        assert cornerBullet.getVelocity().getX() < 0.0 && cornerBullet.getVelocity().getY() > 0.0
                : "内直角双墙反射后应同时反转 vx 与 vy";

        // 2. 精确圆周入射命中点与近端优先次序：tankNear(260,200) 在前，tankFar(305,200) 在后，入射点应落在 x≈240。
        GameWorld entryWorld = new GameWorld();
        Tank tankNear = new Tank("red-near", Team.RED, Vector2D.of(260.0, 200.0));
        Tank tankFar = new Tank("red-far", Team.RED, Vector2D.of(305.0, 200.0));
        entryWorld.addTank(tankNear);
        entryWorld.addTank(tankFar);
        List<GameEvent> hitEvents = new ArrayList<>();
        entryWorld.getEventBus().subscribe(GameEventType.TANK_HIT, hitEvents::add);
        entryWorld.addBullet(new Bullet(
                "b-entry", "blue-1", Team.BLUE, Vector2D.of(200.0, 200.0), Vector2D.of(GameConfig.BULLET_SPEED, 0.0)
        ));
        for (int frame = 0; frame < 15; frame++) {
            engine.step(entryWorld, GameConfig.FIXED_TIME_STEP);
        }
        assert tankNear.getHealth() == GameConfig.TANK_DEFAULT_HEALTH - 1
                && tankFar.getHealth() == GameConfig.TANK_DEFAULT_HEALTH
                : "炮弹应先命中近端坦克而不伤及后方坦克";
        assert hitEvents.size() == 1 : "应精确触发 1 次 TANK_HIT 事件";
        double expectedEntryX = 260.0 - GameConfig.TANK_RADIUS - GameConfig.BULLET_RADIUS;
        assert Math.abs(hitEvents.get(0).getPosition().getX() - expectedEntryX) <= 1.5
                : "精确入射点 X 应接近 " + expectedEntryX + "，实际为 " + hitEvents.get(0).getPosition().getX();

        // 3. 三连发开火事件炮口坐标应取居中 0° 主炮弹（Y ≈ 200.0）。
        GameWorld muzzleWorld = new GameWorld();
        PlayerController fireController = new PlayerController(new InputState(false, false, false, false, true));
        Tank tripleTank = new Tank("blue-triple", Team.BLUE, Vector2D.of(200.0, 200.0), fireController);
        tripleTank.setTurretAngle(0.0);
        tripleTank.addTripleShotAmmo(1);
        muzzleWorld.addTank(tripleTank);
        List<GameEvent> firedEvents = new ArrayList<>();
        muzzleWorld.getEventBus().subscribe(GameEventType.BULLET_FIRED, firedEvents::add);
        engine.step(muzzleWorld, GameConfig.FIXED_TIME_STEP);
        assert firedEvents.size() == 1 && Math.abs(firedEvents.get(0).getPosition().getY() - 200.0) <= 0.05
                : "三连发 BULLET_FIRED 炮口坐标应居中对齐炮管方向，实际 Y=" + firedEvents.get(0).getPosition().getY();

        // 4. PlayerController.decide 应拦截 NaN 与 Infinity 时间步长。
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            boolean caught = false;
            try {
                fireController.decide(tripleTank, muzzleWorld, invalid);
            } catch (IllegalArgumentException expected) {
                caught = true;
            }
            assert caught : "PlayerController.decide 应拦截非有限步长: " + invalid;
        }

        // 5. GameLoop 暂停时推进时间应返回 0 物理步但仍执行渲染回调以维持暂停浮层动画。
        AtomicInteger pausedUpdates = new AtomicInteger(0);
        AtomicInteger pausedRenders = new AtomicInteger(0);
        GameLoop pausedLoop = new GameLoop(dt -> pausedUpdates.incrementAndGet(), pausedRenders::incrementAndGet);
        pausedLoop.pause();
        int stepsWhilePaused = pausedLoop.advance(GameConfig.FIXED_TIME_STEP);
        assert stepsWhilePaused == 0 && pausedUpdates.get() == 0 && pausedRenders.get() == 1
                : "暂停期间应返回 0 物理步且持续触发渲染回调";
    }
}
