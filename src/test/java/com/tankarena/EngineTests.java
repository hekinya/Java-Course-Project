package com.tankarena;

import com.tankarena.config.Direction;
import com.tankarena.config.GameConfig;
import com.tankarena.config.PowerUpType;
import com.tankarena.config.Team;
import com.tankarena.controller.ControlCommand;
import com.tankarena.controller.InputState;
import com.tankarena.controller.PlayerController;
import com.tankarena.controller.TankController;
import com.tankarena.engine.CollisionResolver;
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
import com.tankarena.model.Tank;
import com.tankarena.model.Wall;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 成员 A 负责的核心公共契约、领域实体与引擎模块单元测试套件。
 * 覆盖 {@code config}、{@code math}、{@code event}、{@code controller} 及 {@code model} 实体（{@code Wall}、{@code Bullet}、{@code Tank}、{@code PowerUp} 等）。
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
        testWallStaticInvariantsAndCollision();
        testBulletEntityBounceTrailAndLifecycle();
        testExhaustedBulletDoesNotPublishBounce();
        testBulletDestroyedWhenWallPushOutFails();
        testStraightWallSeamBouncesOnce();
        testMuzzleInsideStraightWallSeam();
        testMuzzleInsideInnerCorner();
        testPerpendicularWallsReflectBothAxes();
        testGameLoopStopsOnCallbackPause();
        testTankCombatTurretInterpolationAndLifecycle();
        testPowerUpBaseEntityContractAndLifecycle();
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

        // 注册一个在回调中主动退订自身的一次性监听器，验证快照遍历不会触发并发修改异常。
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
     * 验证输入快照、控制指令、玩家控制器及战场世界占位契约。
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
     * 验证静态墙体实体 {@link Wall} 的几何属性、圆-矩形碰撞、静态不可破坏不变量及非法参数拦截。
     */
    private static void testWallStaticInvariantsAndCollision() {
        RectBounds bounds = new RectBounds(40.0, 80.0, 40.0, 40.0);
        Wall wall = new Wall("wall-1", bounds);

        assert wall.getId().equals("wall-1") : "墙体编号应为 wall-1";
        assert wall.getBounds().equals(bounds) : "墙体边界应与构造入参一致";
        assert wall.getPosition().equals(Vector2D.of(60.0, 100.0)) : "墙体中心坐标应为 (60, 100)";
        assert wall.isActive() : "新建墙体应处于存活状态";

        wall.update(GameConfig.FIXED_TIME_STEP);
        assert wall.getPosition().equals(Vector2D.of(60.0, 100.0)) && wall.isActive()
                : "静态墙体 update 后位置与存活状态不应改变";

        assert wall.intersectsCircle(Vector2D.of(85.0, 100.0), 5.0) : "相切圆应判定与墙体相交";
        assert !wall.intersectsCircle(Vector2D.of(86.0, 100.0), 5.0) : "相离圆不应判定与墙体相交";

        // 静态且不可破坏不变量：setPosition 与 destroy 必须抛出 UnsupportedOperationException。
        boolean caughtMove = false;
        try {
            wall.setPosition(Vector2D.of(0.0, 0.0));
        } catch (UnsupportedOperationException expected) {
            caughtMove = true;
        }
        assert caughtMove && wall.getPosition().equals(Vector2D.of(60.0, 100.0))
                : "Wall.setPosition 应抛出 UnsupportedOperationException 且不改变坐标";

        boolean caughtDestroy = false;
        try {
            wall.destroy();
        } catch (UnsupportedOperationException expected) {
            caughtDestroy = true;
        }
        assert caughtDestroy && wall.isActive()
                : "Wall.destroy 应抛出 UnsupportedOperationException 且保持 active";

        // 非法构造与检测参数拦截（包含 maxX 溢出、非有限圆心、负半径与非有限步长）。
        boolean caughtOverflow = false;
        try {
            new Wall("wall-overflow", new RectBounds(Double.MAX_VALUE, 0.0, Double.MAX_VALUE, 40.0));
        } catch (IllegalArgumentException expected) {
            caughtOverflow = true;
        }
        assert caughtOverflow : "右边界溢出为 Infinity 时应抛出 IllegalArgumentException";

        boolean caughtZeroSize = false;
        try {
            new Wall("wall-zero", new RectBounds(0.0, 0.0, 0.0, 40.0));
        } catch (IllegalArgumentException expected) {
            caughtZeroSize = true;
        }
        assert caughtZeroSize : "零宽度墙体应抛出 IllegalArgumentException";

        boolean caughtInvalidCenter = false;
        try {
            wall.intersectsCircle(Vector2D.of(Double.NaN, 100.0), 5.0);
        } catch (IllegalArgumentException expected) {
            caughtInvalidCenter = true;
        }
        assert caughtInvalidCenter : "NaN 圆心应抛出 IllegalArgumentException";

        boolean caughtNegRadius = false;
        try {
            wall.intersectsCircle(Vector2D.of(60.0, 100.0), -1.0);
        } catch (IllegalArgumentException expected) {
            caughtNegRadius = true;
        }
        assert caughtNegRadius : "负半径应抛出 IllegalArgumentException";

        boolean caughtInvalidDt = false;
        try {
            wall.update(Double.NaN);
        } catch (IllegalArgumentException expected) {
            caughtInvalidDt = true;
        }
        assert caughtInvalidDt : "Wall.update 应拦截 NaN 时间步长";
    }

    /**
     * 验证炮弹实体 {@link Bullet} 的跳弹反射、最大反弹次数销毁、TTL 寿命耗尽、有界尾迹队列与非法参数拦截。
     */
    private static void testBulletEntityBounceTrailAndLifecycle() {
        Bullet bullet = new Bullet(
                "bullet-1", "tank-1", Team.BLUE, Vector2D.of(100.0, 200.0), Vector2D.of(300.0, -150.0)
        );
        assert bullet.getOwnerId().equals("tank-1") : "发射者编号应为 tank-1";
        assert bullet.getTeam() == Team.BLUE : "炮弹阵营应为蓝方";
        assert bullet.getRemainingBounces() == GameConfig.BULLET_MAX_BOUNCES : "默认剩余反弹次数应为 4";
        assert bullet.getBounceCount() == 0 : "初始已反弹次数应为 0";
        assert Math.abs(bullet.getRemainingLifeSeconds() - GameConfig.BULLET_MAX_LIFETIME_SECONDS) < EPSILON
                : "默认剩余存活时长应为 5 秒";
        assert bullet.getTrailPoints().size() == 1 : "初始尾迹应包含发射点";

        // 1. resetSpawnPosition 应同步更新位置与初始尾迹起点。
        bullet.resetSpawnPosition(Vector2D.of(110.0, 200.0));
        assert bullet.getPosition().equals(Vector2D.of(110.0, 200.0)) : "重置出膛坐标应更新位置";
        assert bullet.getTrailPoints().equals(List.of(Vector2D.of(110.0, 200.0)))
                : "重置出膛坐标应重置尾迹起点";

        // 2. 连续执行 bounceX / bounceY / bounceCorner，验证速度翻转、计数变化与耗尽后销毁。
        bullet.setPosition(Vector2D.of(140.0, 180.0));
        assert bullet.bounceX() : "第 1 次反弹应存活";
        assert bullet.getVelocity().equals(Vector2D.of(-300.0, -150.0)) : "bounceX 应仅翻转 vx";

        bullet.setPosition(Vector2D.of(120.0, 150.0));
        assert bullet.bounceY() : "第 2 次反弹应存活";
        assert bullet.getVelocity().equals(Vector2D.of(-300.0, 150.0)) : "bounceY 应仅翻转 vy";

        bullet.setPosition(Vector2D.of(100.0, 170.0));
        assert bullet.bounceCorner() : "第 3 次反弹应存活";
        assert bullet.getVelocity().equals(Vector2D.of(300.0, -150.0)) : "bounceCorner 应同时翻转 vx 与 vy";

        bullet.setPosition(Vector2D.of(130.0, 140.0));
        assert bullet.bounceX() && bullet.getRemainingBounces() == 0 && bullet.getBounceCount() == 4
                : "第 4 次反弹后剩余反弹次数应归零且已反弹 4 次";

        Vector2D finalHitPos = Vector2D.of(150.0, 120.0);
        Vector2D velocityBeforeDestroy = bullet.getVelocity();
        bullet.setPosition(finalHitPos);
        assert !bullet.bounceY() && !bullet.isActive() : "第 5 次撞墙应耗尽次数并自动销毁";
        assert bullet.getBounceCount() == 4 && bullet.getVelocity().equals(velocityBeforeDestroy)
                : "耗尽次数销毁时不应再增加反弹计数或翻转速度";
        assert bullet.getTrailPoints().get(bullet.getTrailPoints().size() - 1).equals(finalHitPos)
                : "耗尽次数销毁前应记录末次撞墙点";

        // 已销毁炮弹不应再响应 bounce / resetSpawnPosition / recordTrailPoint / update 修改。
        int deadTrailSize = bullet.getTrailPoints().size();
        assert !bullet.bounceX() && !bullet.bounceY() && !bullet.bounceCorner()
                : "已销毁炮弹再次调用 bounce 应返回 false";
        bullet.resetSpawnPosition(Vector2D.of(1.0, 1.0));
        bullet.recordTrailPoint(Vector2D.of(2.0, 2.0));
        bullet.recordTrailPoint();
        assert bullet.getPosition().equals(finalHitPos) && bullet.getTrailPoints().size() == deadTrailSize
                : "已销毁炮弹不应被 resetSpawnPosition 或 recordTrailPoint 篡改状态";

        // 2B. 轴对齐炮弹反弹不得泄漏 IEEE 754 -0.0，且 maxBounces=0 首撞即毁。
        Bullet horizontal = new Bullet(
                "b-horiz", "tank-1", Team.BLUE, Vector2D.of(100.0, 100.0), Vector2D.of(420.0, 0.0)
        );
        assert horizontal.bounceCorner() : "轴对齐炮弹首次墙角反弹应存活";
        assert horizontal.getVelocity().equals(Vector2D.of(-420.0, 0.0))
                : "轴对齐反弹后 0.0 分量应归正为 +0.0，避免 -0.0 破坏 Vector2D.equals";

        Bullet zeroBounce = new Bullet(
                "b-zero-bounce", "tank-1", Team.BLUE, Vector2D.of(100.0, 100.0), Vector2D.of(200.0, 0.0), 0, 2.0
        );
        zeroBounce.setPosition(Vector2D.of(120.0, 100.0));
        assert !zeroBounce.bounceX() && !zeroBounce.isActive() && zeroBounce.getBounceCount() == 0
                : "maxBounces=0 的炮弹首次撞墙应立即销毁且已反弹次数保持 0";

        // 3. TTL 寿命扣减至 0 自动销毁、超步钳制为 0，且非法时间步长抛出异常。
        Bullet ttlBullet = new Bullet(
                "bullet-ttl", "tank-2", Team.RED, Vector2D.of(200.0, 200.0), Vector2D.of(100.0, 0.0), 2, 1.0
        );
        ttlBullet.update(0.0);
        ttlBullet.update(0.4);
        assert ttlBullet.isActive() && Math.abs(ttlBullet.getRemainingLifeSeconds() - 0.6) < EPSILON
                : "推进 0.4s 后应剩余 0.6s 且存活";
        ttlBullet.update(1.2);
        assert !ttlBullet.isActive() && ttlBullet.getRemainingLifeSeconds() == 0.0
                : "寿命耗尽超步时应钳制为 0 并自动销毁";
        for (double invalidDt : new double[]{-0.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            boolean caughtInvalidDt = false;
            try {
                ttlBullet.update(invalidDt);
            } catch (IllegalArgumentException expected) {
                caughtInvalidDt = true;
            }
            assert caughtInvalidDt : "Bullet.update 应拦截非法时间步长: " + invalidDt;
        }

        // 4. 有界尾迹队列 FIFO 淘汰、无参采样、1e-4 去重与不可变快照隔离验证。
        Bullet trailBullet = new Bullet(
                "bullet-trail", "tank-1", Team.BLUE, Vector2D.of(50.0, 50.0), Vector2D.of(100.0, 0.0)
        );
        trailBullet.recordTrailPoint(Vector2D.of(50.00001, 50.0));
        assert trailBullet.getTrailPoints().size() == 1 : "小于 1e-4 的极近重复尾迹点应被去重";
        trailBullet.setPosition(Vector2D.of(55.0, 50.0));
        trailBullet.recordTrailPoint();
        assert trailBullet.getTrailPoints().size() == 2 : "无参 recordTrailPoint() 应记录当前位置";

        for (int i = 1; i <= GameConfig.BULLET_MAX_TRAIL_POINTS + 10; i++) {
            trailBullet.recordTrailPoint(Vector2D.of(60.0 + i * 5.0, 50.0));
        }
        List<Vector2D> snapshot = trailBullet.getTrailPoints();
        assert snapshot.size() == GameConfig.BULLET_MAX_TRAIL_POINTS
                : "历史尾迹点数不得超过 BULLET_MAX_TRAIL_POINTS";
        Vector2D expectedNewest = Vector2D.of(60.0 + (GameConfig.BULLET_MAX_TRAIL_POINTS + 10) * 5.0, 50.0);
        assert snapshot.get(snapshot.size() - 1).equals(expectedNewest)
                : "队列尾部应保留最新轨迹点";
        assert !snapshot.get(0).equals(Vector2D.of(50.0, 50.0))
                : "超出上限时应按 FIFO 淘汰最旧轨迹点";

        boolean caughtUnmodifiableTrail = false;
        try {
            snapshot.clear();
        } catch (UnsupportedOperationException expected) {
            caughtUnmodifiableTrail = true;
        }
        assert caughtUnmodifiableTrail : "getTrailPoints() 应返回不可变列表";

        // 5. 非法构造参数拦截（空白发射者、零速度、非有限速度、负反弹次数、非正/非有限存活时长）。
        boolean caughtBlankOwner = false;
        try {
            new Bullet("b-blank", "   ", Team.BLUE, Vector2D.of(10.0, 10.0), Vector2D.of(10.0, 0.0));
        } catch (IllegalArgumentException expected) {
            caughtBlankOwner = true;
        }
        assert caughtBlankOwner : "空白发射者编号应抛出 IllegalArgumentException";

        boolean caughtZeroVelocity = false;
        try {
            new Bullet("b-zero", "t1", Team.BLUE, Vector2D.of(10.0, 10.0), Vector2D.ZERO);
        } catch (IllegalArgumentException expected) {
            caughtZeroVelocity = true;
        }
        assert caughtZeroVelocity : "零速度创建炮弹应抛出 IllegalArgumentException";

        boolean caughtNanVelocity = false;
        try {
            new Bullet("b-nan-v", "t1", Team.BLUE, Vector2D.of(10.0, 10.0), Vector2D.of(Double.NaN, 10.0));
        } catch (IllegalArgumentException expected) {
            caughtNanVelocity = true;
        }
        assert caughtNanVelocity : "非有限速度应抛出 IllegalArgumentException";

        boolean caughtNegBounces = false;
        try {
            new Bullet("b-neg", "t1", Team.BLUE, Vector2D.of(10.0, 10.0), Vector2D.of(10.0, 0.0), -1, 1.0);
        } catch (IllegalArgumentException expected) {
            caughtNegBounces = true;
        }
        assert caughtNegBounces : "负最大反弹次数应抛出 IllegalArgumentException";

        for (double invalidLife : new double[]{0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY}) {
            boolean caughtInvalidLife = false;
            try {
                new Bullet("b-life", "t1", Team.BLUE, Vector2D.of(10.0, 10.0), Vector2D.of(10.0, 0.0), 1, invalidLife);
            } catch (IllegalArgumentException expected) {
                caughtInvalidLife = true;
            }
            assert caughtInvalidLife : "非法存活时长应抛出 IllegalArgumentException: " + invalidLife;
        }
    }

    /**
     * 验证战斗坦克实体 {@link Tank} 的继承契约、血量与护盾、加速与三连发齐射、
     * 跨 ±π 炮塔平滑插值、销毁后状态不变量以及非法参数拦截。
     */
    private static void testTankCombatTurretInterpolationAndLifecycle() {
        PlayerController p1Controller = new PlayerController();
        Tank blueTank = new Tank("tank-blue", Team.BLUE, Vector2D.of(200.0, 200.0), p1Controller);
        Tank redTank = new Tank("tank-red", Team.RED, Vector2D.of(700.0, 200.0));
        assert blueTank.getController() == p1Controller : "4 参构造应正确绑定控制器";
        assert redTank.getController() == null : "3 参构造默认无控制器";
        redTank.setController(p1Controller);
        assert redTank.getController() == p1Controller : "setController 应支持动态替换控制器";
        redTank.setController(null);

        assert blueTank.getHealth() == GameConfig.TANK_DEFAULT_HEALTH : "坦克默认血量应为 3";
        assert blueTank.getMaxHealth() == GameConfig.TANK_DEFAULT_HEALTH : "坦克最大血量应为 3";
        assert Math.abs(blueTank.getHullAngle()) < EPSILON && Math.abs(blueTank.getTurretAngle()) < EPSILON
                : "蓝方车体与炮塔默认朝右（0 弧度）";
        assert Math.abs(Math.abs(redTank.getHullAngle()) - Math.PI) < EPSILON
                && Math.abs(Math.abs(redTank.getTurretAngle()) - Math.PI) < EPSILON
                : "红方车体与炮塔默认朝左（π 弧度）";
        assert blueTank.isActive() && blueTank.canFire() : "新建坦克应处于存活且可开火状态";

        // 1. 护盾上限（最多 MAX_SHIELD_CHARGES 层）与护盾抵挡伤害。
        blueTank.addShieldCharge();
        blueTank.addShieldCharge();
        blueTank.addShieldCharge();
        assert blueTank.getShieldCharges() == Tank.MAX_SHIELD_CHARGES && blueTank.hasShield()
                : "护盾最多叠加至 MAX_SHIELD_CHARGES 层";
        assert !blueTank.takeDamage(1) : "护盾抵挡时应返回 false";
        assert blueTank.getShieldCharges() == 1 && blueTank.getHealth() == 3 : "护盾抵挡不应扣除生命值";
        assert blueTank.getHitFlashProgress() == 1.0 : "受击瞬间闪白进度应为 1.0";
        assert !blueTank.takeDamage(1) && !blueTank.hasShield() : "第 2 层护盾应抵挡第二次伤害";
        assert blueTank.takeDamage(1) && blueTank.getHealth() == 2 : "无护盾后受击应扣 1 点血";

        // 2. 加速倍率、刷新取较大值及到期恢复基础移速。
        blueTank.activateSpeedBoost(3.0);
        blueTank.activateSpeedBoost(1.0);
        assert Math.abs(blueTank.getSpeedBoostRemainingSeconds() - 3.0) < EPSILON
                : "重复激活加速应保留较长剩余时长";
        assert Math.abs(blueTank.getCurrentMoveSpeed() - GameConfig.TANK_MOVE_SPEED * GameConfig.SPEED_BOOST_MULTIPLIER) < EPSILON
                : "加速状态移速应提升 1.45 倍";
        blueTank.update(3.1);
        assert !blueTank.hasSpeedBoost() && Math.abs(blueTank.getCurrentMoveSpeed() - GameConfig.TANK_MOVE_SPEED) < EPSILON
                : "加速到期后应恢复基础移速";
        assert blueTank.getHitFlashProgress() == 0.0 : "闪白衰减完成后应归零";

        // 3. 三连发 ±15° 齐射、炮口偏移、弹速、唯一编号、冷却、后坐力峰值与不可变列表验证。
        blueTank.setTurretAngle(0.0);
        blueTank.addTripleShotAmmo(1);
        List<Bullet> tripleBullets = blueTank.fire();
        assert tripleBullets.size() == 3 : "持有三连发弹药时应齐射 3 发炮弹";
        assert blueTank.getTripleShotAmmo() == 0 : "三连发开火后应消耗 1 发强化弹药";
        assert !blueTank.canFire()
                && Math.abs(blueTank.getFireCooldownSeconds() - GameConfig.TANK_FIRE_COOLDOWN_SECONDS) < EPSILON
                && Math.abs(blueTank.getRecoilOffset() - 6.0) < EPSILON
                : "开火后应立即进入完整冷却并达到最大后坐力 6px";
        assert blueTank.fire().isEmpty() : "冷却期内再次调用 fire() 应返回空列表";

        Bullet centerBullet = tripleBullets.get(1);
        assert centerBullet.getOwnerId().equals("tank-blue") && centerBullet.getTeam() == Team.BLUE
                : "炮弹归属与阵营应与发射坦克一致";
        assert Math.abs(centerBullet.getPosition().distanceTo(blueTank.getPosition()) - Tank.MUZZLE_OFFSET_PIXELS) < EPSILON
                : "炮弹出膛点距坦克中心应等于 MUZZLE_OFFSET_PIXELS";
        assert Math.abs(centerBullet.getVelocity().length() - GameConfig.BULLET_SPEED) < EPSILON
                : "炮弹速度模长应等于 BULLET_SPEED";
        assert Math.abs(centerBullet.getVelocity().angle()) < EPSILON : "居中炮弹角度应为 0 弧度";
        assert !tripleBullets.get(0).getId().equals(centerBullet.getId())
                && !centerBullet.getId().equals(tripleBullets.get(2).getId())
                : "三发炮弹应拥有互不相同的唯一编号";
        double spread = Math.abs(tripleBullets.get(2).getVelocity().angle() - tripleBullets.get(0).getVelocity().angle());
        assert Math.abs(spread - GameConfig.TRIPLE_SHOT_SPREAD_RADIANS * 2.0) < 1e-4
                : "三连发最外侧两发夹角应为 30 度";
        boolean caughtUnmodifiableFire = false;
        try {
            tripleBullets.clear();
        } catch (UnsupportedOperationException expected) {
            caughtUnmodifiableFire = true;
        }
        assert caughtUnmodifiableFire : "fire() 应返回不可变炮弹列表";

        blueTank.update(GameConfig.TANK_FIRE_COOLDOWN_SECONDS + 0.05);
        assert blueTank.getRecoilOffset() == 0.0 : "冷却结束后后坐力应完全恢复为 0";
        assert blueTank.canFire() && blueTank.fire().size() == 1 : "弹药耗尽且冷却结束后应恢复单发";

        // 4. 跨 ±π 边界多步最短弧插值（双向）、步长钳制、180° 对向不振荡及无显式瞄准跟随移动。
        blueTank.setTurretAngle(Math.toRadians(170.0));
        blueTank.updateOrientation(ControlCommand.withAim(Direction.NONE, false, Math.toRadians(-170.0)), 0.02);
        assert blueTank.getTurretAngle() < 0.0 && blueTank.getTurretAngle() > Math.toRadians(-180.0)
                : "炮塔从 170° 转向 -170° 步进 0.24rad(≈13.75°) 应真实跨过 +π 进入负半区";
        blueTank.updateOrientation(ControlCommand.withAim(Direction.NONE, false, Math.toRadians(-170.0)), 0.1);
        assert Math.abs(blueTank.getTurretAngle() - Math.toRadians(-170.0)) < EPSILON
                : "剩余角差小于最大步进时应精确钳制至目标角";

        blueTank.setTurretAngle(0.0);
        blueTank.updateOrientation(ControlCommand.withAim(Direction.NONE, false, Math.PI), 0.05);
        assert Math.abs(blueTank.getTurretAngle()) > 0.5 : "180° 对向转向应单调推进不卡住";

        // 5. 位移精确计算、车体朝向同步与履带相位累计。
        Vector2D beforeMove = blueTank.getPosition();
        double beforeTread = blueTank.getTreadPhase();
        Vector2D expectedDisp = blueTank.computeDesiredDisplacement(
                ControlCommand.of(Direction.UP_RIGHT, false), GameConfig.FIXED_TIME_STEP
        );
        double expectedStepLen = GameConfig.TANK_MOVE_SPEED * GameConfig.FIXED_TIME_STEP;
        assert Math.abs(expectedDisp.length() - expectedStepLen) < EPSILON : "斜向期望位移应归一化";
        blueTank.applyCommand(ControlCommand.of(Direction.UP_RIGHT, false), GameConfig.FIXED_TIME_STEP);
        assert blueTank.getPosition().equals(beforeMove.add(expectedDisp)) : "applyCommand 位移应精确等于期望位移";
        assert Math.abs(blueTank.getTreadPhase() - (beforeTread + expectedStepLen)) < EPSILON
                : "履带相位增量应精确等于实际移动距离";
        assert Math.abs(blueTank.getHullAngle() - expectedDisp.angle()) < EPSILON
                : "移动后车体朝向应同步为移动方向角";

        // 6. 散射弹药饱和加法防整数溢出。
        Tank ammoTank = new Tank("tank-ammo", Team.BLUE, Vector2D.of(300.0, 300.0));
        ammoTank.addTripleShotAmmo(Integer.MAX_VALUE);
        ammoTank.addTripleShotAmmo(5);
        assert ammoTank.getTripleShotAmmo() == Integer.MAX_VALUE : "散射弹药累加不得整数溢出为负数";

        // 7. 销毁后状态清零（血量/护盾/加速/弹药）与所有状态变更方法保持惰性。
        blueTank.activateSpeedBoost(5.0);
        blueTank.addTripleShotAmmo(2);
        assert blueTank.takeDamage(2) && blueTank.getHealth() == 0 && !blueTank.isActive()
                : "血量归零应自动销毁坦克";
        assert !blueTank.hasShield() && !blueTank.hasSpeedBoost() && blueTank.getTripleShotAmmo() == 0
                && Math.abs(blueTank.getCurrentMoveSpeed() - GameConfig.TANK_MOVE_SPEED) < EPSILON
                : "销毁后应同步清零护盾、加速与散射弹药增益";
        assert !blueTank.takeDamage(1) && !blueTank.canFire() && blueTank.fire().isEmpty()
                : "已销毁坦克再次受击/开火应保持惰性";

        Vector2D deadPos = blueTank.getPosition();
        double deadHull = blueTank.getHullAngle();
        double deadTurret = blueTank.getTurretAngle();
        double deadTread = blueTank.getTreadPhase();
        blueTank.setPosition(Vector2D.of(1.0, 1.0));
        blueTank.setHullAngle(1.0);
        blueTank.setTurretAngle(1.0);
        blueTank.advanceTreadPhase(20.0);
        blueTank.addShieldCharge();
        blueTank.activateSpeedBoost(5.0);
        blueTank.addTripleShotAmmo(2);
        blueTank.applyCommand(ControlCommand.of(Direction.LEFT, true), GameConfig.FIXED_TIME_STEP);
        assert blueTank.getPosition().equals(deadPos)
                && blueTank.getHullAngle() == deadHull
                && blueTank.getTurretAngle() == deadTurret
                && blueTank.getTreadPhase() == deadTread
                && !blueTank.hasShield() && !blueTank.hasSpeedBoost() && blueTank.getTripleShotAmmo() == 0
                : "已销毁坦克不应再被任意状态变更方法篡改";

        // 直接调用 destroy() 同样应清零血量与全部增益。
        redTank.addShieldCharge();
        redTank.activateSpeedBoost(4.0);
        redTank.destroy();
        assert !redTank.isActive() && redTank.getHealth() == 0 && !redTank.hasShield() && !redTank.hasSpeedBoost()
                : "直接调用 destroy() 应同步清零血量与所有增益";

        // 8. 非法参数拦截（非有限角度/时间/加速时长/履带位移，非正伤害/弹药数/加速时长，负步长/履带位移）。
        Tank guardTank = new Tank("tank-guard", Team.BLUE, Vector2D.of(400.0, 300.0));
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            boolean caughtHull = false;
            try {
                guardTank.setHullAngle(invalid);
            } catch (IllegalArgumentException expected) {
                caughtHull = true;
            }
            assert caughtHull : "setHullAngle 应拦截非有限值: " + invalid;

            boolean caughtTurret = false;
            try {
                guardTank.setTurretAngle(invalid);
            } catch (IllegalArgumentException expected) {
                caughtTurret = true;
            }
            assert caughtTurret : "setTurretAngle 应拦截非有限值: " + invalid;

            boolean caughtUpdate = false;
            try {
                guardTank.update(invalid);
            } catch (IllegalArgumentException expected) {
                caughtUpdate = true;
            }
            assert caughtUpdate : "Tank.update 应拦截非有限步长: " + invalid;

            boolean caughtBoost = false;
            try {
                guardTank.activateSpeedBoost(invalid);
            } catch (IllegalArgumentException expected) {
                caughtBoost = true;
            }
            assert caughtBoost : "activateSpeedBoost 应拦截非有限值: " + invalid;

            boolean caughtTread = false;
            try {
                guardTank.advanceTreadPhase(invalid);
            } catch (IllegalArgumentException expected) {
                caughtTread = true;
            }
            assert caughtTread : "advanceTreadPhase 应拦截非有限值: " + invalid;
        }

        boolean caughtNegDt = false;
        try {
            guardTank.update(-0.01);
        } catch (IllegalArgumentException expected) {
            caughtNegDt = true;
        }
        assert caughtNegDt : "Tank.update 应拦截负时间步长";

        boolean caughtZeroBoost = false;
        try {
            guardTank.activateSpeedBoost(0.0);
        } catch (IllegalArgumentException expected) {
            caughtZeroBoost = true;
        }
        assert caughtZeroBoost : "零加速时长应抛出 IllegalArgumentException";

        boolean caughtNegTread = false;
        try {
            guardTank.advanceTreadPhase(-0.1);
        } catch (IllegalArgumentException expected) {
            caughtNegTread = true;
        }
        assert caughtNegTread : "负履带位移应抛出 IllegalArgumentException";

        boolean caughtZeroDamage = false;
        try {
            guardTank.takeDamage(0);
        } catch (IllegalArgumentException expected) {
            caughtZeroDamage = true;
        }
        assert caughtZeroDamage : "非正伤害值应抛出 IllegalArgumentException";

        boolean caughtZeroAmmo = false;
        try {
            guardTank.addTripleShotAmmo(0);
        } catch (IllegalArgumentException expected) {
            caughtZeroAmmo = true;
        }
        assert caughtZeroAmmo : "非正散射弹药数应抛出 IllegalArgumentException";
    }

    /**
     * 验证反弹次数为零的炮弹撞墙销毁时不会发布反弹事件。
     */
    private static void testExhaustedBulletDoesNotPublishBounce() {
        GameWorld world = new GameWorld();
        List<GameEvent> events = new ArrayList<>();
        world.getEventBus().subscribe(events::add);
        world.addWall(new Wall("wall", new RectBounds(100, 100, 40, 40)));
        Bullet bullet = new Bullet("bullet", "tank", Team.BLUE,
                Vector2D.of(93, 120), Vector2D.of(420, 0), 0, GameConfig.BULLET_MAX_LIFETIME_SECONDS);
        world.addBullet(bullet);

        new PhysicsEngine(world).step(1.0 / 60);

        assert !bullet.isActive() : "反弹次数耗尽时，炮弹撞墙应销毁";
        assert bullet.getBounceCount() == 0 : "销毁不应计为反弹";
        assert events.stream().noneMatch(event -> event.getType() == GameEventType.BULLET_BOUNCED)
                : "销毁不应发布反弹事件";
    }

    /**
     * 验证极端坐标下无法推出墙体时，炮弹销毁且不会记录或发布反弹。
     */
    private static void testBulletDestroyedWhenWallPushOutFails() {
        RectBounds wall = new RectBounds(1e17, 1e17, 64, 64);
        Vector2D position = Vector2D.of(1e17, 1e17 + 32);
        double radius = 5.0;
        List<RectBounds> walls = List.of(wall);
        Vector2D candidate = CollisionResolver.pushOutOfWalls(position, radius, walls);
        assert CollisionResolver.collidesWithAnyWall(candidate, radius, walls)
                : "测试坐标下推出距离会被舍入，候选位置仍与墙体重叠";

        GameWorld world = new GameWorld();
        List<GameEvent> bounces = new ArrayList<>();
        world.getEventBus().subscribe(GameEventType.BULLET_BOUNCED, bounces::add);
        world.addWall(new Wall("wall", wall));
        Bullet bullet = new Bullet("bullet", "tank", Team.BLUE, position, Vector2D.of(420, 0));
        world.addBullet(bullet);

        new PhysicsEngine(world).step(1.0 / 60.0);

        assert !bullet.isActive() : "无法脱墙时应销毁炮弹";
        assert bullet.getBounceCount() == 0 : "无法脱墙时不应计为反弹";
        assert bounces.isEmpty() : "无法脱墙时不应发布反弹事件";
    }

    /**
     * 验证炮弹撞击共面墙体接缝时只反弹一次，并沿主墙面法线推出。
     */
    private static void testStraightWallSeamBouncesOnce() {
        Wall leftWall = new Wall("w1", new RectBounds(80, 80, 40, 40));
        Wall rightWall = new Wall("w2", new RectBounds(120, 80, 40, 40));
        for (List<Wall> walls : List.of(List.of(leftWall, rightWall), List.of(rightWall, leftWall))) {
            GameWorld world = new GameWorld();
            List<GameEvent> events = new ArrayList<>();
            world.getEventBus().subscribe(GameEventType.BULLET_BOUNCED, events::add);
            walls.forEach(world::addWall);
            Bullet nearSeam = new Bullet("near-seam", "tank", Team.BLUE,
                    Vector2D.of(122.5, 74.5), Vector2D.of(0, 420));
            Bullet fartherFromSeam = new Bullet("farther-from-seam", "tank", Team.BLUE,
                    Vector2D.of(123.5, 74.5), Vector2D.of(0, 420));
            world.addBullet(nearSeam);
            world.addBullet(fartherFromSeam);

            new PhysicsEngine(world).step(1.0 / 60);

            for (Bullet bullet : List.of(nearSeam, fartherFromSeam)) {
                assert bullet.isActive() : "直墙接缝反弹后炮弹应保持存活";
                assert bullet.getBounceCount() == 1 : "撞击直墙接缝应只计一次反弹";
                assert bullet.getVelocity().getY() < 0 : "炮弹应向上反弹";
                assert world.getWallBounds().stream()
                        .noneMatch(wall -> wall.intersectsCircle(bullet.getPosition(), bullet.getRadius()))
                        : "反弹后的炮弹应离开所有墙体";
            }
            assert Math.abs(nearSeam.getPosition().getX() - 122.5) < EPSILON : "直墙接缝不应将炮弹横向推出";
            assert Math.abs(fartherFromSeam.getPosition().getX() - 123.5) < EPSILON : "直墙接缝不应将炮弹横向推出";
            assert events.size() == 2 : "两颗炮弹各反弹一次应共发布两个事件";
        }
    }

    /**
     * 验证炮口位于直墙内部接缝时能从外侧出膛，并在首个固定步内安全反弹。
     */
    private static void testMuzzleInsideStraightWallSeam() {
        RectBounds leftWall = new RectBounds(80.0, 80.0, 40.0, 40.0);
        RectBounds rightWall = new RectBounds(120.0, 80.0, 40.0, 40.0);
        Vector2D muzzle = Vector2D.of(120.0, 85.89081818461976);
        double radius = 5.0;
        Vector2D velocity = Vector2D.of(41.79156198881955, 417.9156198881955);

        for (List<RectBounds> walls : List.of(List.of(leftWall, rightWall), List.of(rightWall, leftWall))) {
            Vector2D spawn = CollisionResolver.pushOutOfWalls(muzzle, radius, walls);
            assert !CollisionResolver.collidesWithAnyWall(spawn, radius, walls) : "出膛位置必须脱离两堵墙";
            assert Math.abs(spawn.getX() - muzzle.getX()) < EPSILON && spawn.getY() < 75.0
                    : "炮口应沿最近的共面外边缘向上推出";

            GameWorld world = new GameWorld();
            world.addWall(new Wall("w1", walls.get(0)));
            world.addWall(new Wall("w2", walls.get(1)));
            Bullet bullet = new Bullet("bullet", "tank", Team.BLUE, spawn, velocity);
            world.addBullet(bullet);

            new PhysicsEngine(world).step(1.0 / 60.0);

            assert !CollisionResolver.collidesWithAnyWall(bullet.getPosition(), radius, walls)
                    : "推进后炮弹必须脱离两堵墙";
            assert bullet.getBounceCount() <= 1 : "首个固定步内最多反弹一次";
        }
    }

    /**
     * 验证内拐角的炮口同时与两面墙重叠时，能沿双轴推出到邻近空地。
     */
    private static void testMuzzleInsideInnerCorner() {
        List<RectBounds> walls = List.of(
                new RectBounds(100.0, 60.0, 40.0, 40.0),
                new RectBounds(60.0, 100.0, 80.0, 40.0));
        Vector2D muzzle = Vector2D.of(98.0, 98.0);
        double radius = 5.0;

        assert walls.stream().allMatch(wall -> wall.intersectsCircle(muzzle, radius))
                : "炮口应同时与两面墙重叠";
        Vector2D spawn = CollisionResolver.pushOutOfWalls(muzzle, radius, walls);
        assert !CollisionResolver.collidesWithAnyWall(spawn, radius, walls) : "推出后应脱离两面墙";
        assert spawn.getX() < 95.0 && spawn.getY() < 95.0 && muzzle.distanceTo(spawn) < 5.0
                : "炮口应推出到相邻的内拐角空地";
    }

    /**
     * 验证同一子步撞击互相垂直的墙面时同时翻转两个速度分量。
     */
    private static void testPerpendicularWallsReflectBothAxes() {
        GameWorld world = new GameWorld();
        world.addWall(new Wall("vertical-wall", new RectBounds(100, 60, 40, 40)));
        world.addWall(new Wall("horizontal-wall", new RectBounds(60, 100, 80, 40)));
        Bullet bullet = new Bullet("bullet", "tank", Team.BLUE,
                Vector2D.of(94, 94), Vector2D.of(420, 420));
        world.addBullet(bullet);

        new PhysicsEngine(world).step(1.0 / 60);

        assert bullet.getBounceCount() == 1 : "同时撞击两面墙应计为一次拐角反弹";
        assert bullet.getVelocity().equals(Vector2D.of(-420, -420)) : "拐角反弹应同时翻转两个速度分量";
        assert world.getWallBounds().stream()
                .noneMatch(wall -> wall.intersectsCircle(bullet.getPosition(), bullet.getRadius()))
                : "拐角反弹后的炮弹应离开两个墙面";
    }

    /**
     * 验证固定步回调暂停主循环后，本帧立即停止剩余步进。
     */
    private static void testGameLoopStopsOnCallbackPause() {
        GameLoop loop = new GameLoop();
        loop.start();
        loop.advance(0L, deltaSeconds -> { });

        int steps = loop.advance(100_000_000L, deltaSeconds -> loop.pause());

        assert steps == 1 : "暂停本帧应只执行一个固定步";
        assert !loop.isRunning() : "回调执行后主循环应暂停";
    }

    /**
     * 验证抽象道具基类 {@link PowerUp} 的多态契约、悬浮相位推进与防溢出、销毁后惰性不变量及非法参数拦截。
     */
    private static void testPowerUpBaseEntityContractAndLifecycle() {
        PowerUp stubPowerUp = new PowerUp("powerup-1", PowerUpType.SHIELD, Vector2D.of(320.0, 240.0)) {
            /**
             * 为目标坦克增加一次护盾充能。
             *
             * @param tank 接收护盾的坦克
             * @throws NullPointerException 如果目标坦克为空
             */
            @Override
            public void applyTo(Tank tank) {
                Objects.requireNonNull(tank, "目标坦克不能为空");
                tank.addShieldCharge();
            }
        };

        assert stubPowerUp.getId().equals("powerup-1") : "道具编号应为 powerup-1";
        assert stubPowerUp.getType() == PowerUpType.SHIELD : "道具类型应为 SHIELD";
        assert Math.abs(stubPowerUp.getRadius() - GameConfig.POWER_UP_RADIUS) < EPSILON
                : "道具碰撞半径应等于 GameConfig.POWER_UP_RADIUS";
        assert stubPowerUp.isActive() && stubPowerUp.getPulsePhase() == 0.0 : "新建道具应存活且初始相位为 0";

        // 1. 相位正常推进、完整 2π 周期回绕、-0.0 归正与极大步长不溢出为 NaN。
        stubPowerUp.update(-0.0);
        assert Double.doubleToRawLongBits(stubPowerUp.getPulsePhase()) == 0L : "-0.0 步长应保持 +0.0 相位";
        stubPowerUp.update(0.5);
        assert Math.abs(stubPowerUp.getPulsePhase() - 1.6) < EPSILON : "0.5 秒后相位应为 1.6 弧度";
        stubPowerUp.update(2.0);
        double expectedWrapped = (1.6 + 6.4) % (Math.PI * 2.0);
        assert Math.abs(stubPowerUp.getPulsePhase() - expectedWrapped) < EPSILON
                : "跨越 2π 后相位应按模 2π 精确回绕";
        stubPowerUp.update(Double.MAX_VALUE);
        assert Double.isFinite(stubPowerUp.getPulsePhase())
                && stubPowerUp.getPulsePhase() >= 0.0
                && stubPowerUp.getPulsePhase() < Math.PI * 2.0
                : "极大有限步长推进后相位仍应有限并位于 [0, 2π)";

        // 2. 存活态 setPosition、圆形拾取边界（29px 相切 / 29.01px 相离）与多态 applyTo。
        stubPowerUp.setPosition(Vector2D.of(340.0, 260.0));
        assert stubPowerUp.getPosition().equals(Vector2D.of(340.0, 260.0)) : "存活道具 setPosition 应更新坐标";

        double pickupDistance = GameConfig.POWER_UP_RADIUS + GameConfig.TANK_RADIUS;
        Tank tangentTank = new Tank("tank-tangent", Team.BLUE, Vector2D.of(340.0 + pickupDistance, 260.0));
        Tank separatedTank = new Tank("tank-far", Team.BLUE, Vector2D.of(340.0 + pickupDistance + 0.01, 260.0));
        assert stubPowerUp.overlapsCircle(tangentTank) : "相切坦克应触发道具拾取碰撞";
        assert !stubPowerUp.overlapsCircle(separatedTank) : "超出半径之和的坦克不应触发拾取碰撞";

        stubPowerUp.applyTo(tangentTank);
        assert tangentTank.getShieldCharges() == 1 : "多态 applyTo 应为坦克施加增益";

        // 存活态非法步长与坐标应抛出异常且不篡改状态。
        double phaseBeforeInvalid = stubPowerUp.getPulsePhase();
        for (double invalidDt : new double[]{-0.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            boolean caughtActiveDt = false;
            try {
                stubPowerUp.update(invalidDt);
            } catch (IllegalArgumentException expected) {
                caughtActiveDt = true;
            }
            assert caughtActiveDt && stubPowerUp.getPulsePhase() == phaseBeforeInvalid
                    : "存活道具 update 应拦截非法步长且不改变相位: " + invalidDt;
        }
        boolean caughtActiveNullPos = false;
        try {
            stubPowerUp.setPosition(null);
        } catch (NullPointerException expected) {
            caughtActiveNullPos = true;
        }
        assert caughtActiveNullPos : "存活道具 setPosition(null) 应抛出 NullPointerException";
        boolean caughtActiveNanPos = false;
        try {
            stubPowerUp.setPosition(Vector2D.of(Double.NaN, 10.0));
        } catch (IllegalArgumentException expected) {
            caughtActiveNanPos = true;
        }
        assert caughtActiveNanPos : "存活道具 setPosition(NaN) 应抛出 IllegalArgumentException";

        // 3. 销毁后状态惰性不变量（仍先校验参数合法性，再保持坐标与相位不变）。
        Vector2D posBeforeDestroy = stubPowerUp.getPosition();
        double phaseBeforeDestroy = stubPowerUp.getPulsePhase();
        stubPowerUp.destroy();
        assert !stubPowerUp.isActive() : "destroy 后道具应处于失效状态";
        stubPowerUp.update(1.0);
        stubPowerUp.setPosition(Vector2D.of(10.0, 10.0));
        assert stubPowerUp.getPosition().equals(posBeforeDestroy)
                && stubPowerUp.getPulsePhase() == phaseBeforeDestroy
                : "已销毁道具不应再被 update 或 setPosition 篡改状态";

        boolean caughtDeadNullPos = false;
        try {
            stubPowerUp.setPosition(null);
        } catch (NullPointerException expected) {
            caughtDeadNullPos = true;
        }
        assert caughtDeadNullPos : "已销毁道具 setPosition(null) 仍应抛出 NullPointerException";
        boolean caughtDeadNanPos = false;
        try {
            stubPowerUp.setPosition(Vector2D.of(10.0, Double.POSITIVE_INFINITY));
        } catch (IllegalArgumentException expected) {
            caughtDeadNanPos = true;
        }
        assert caughtDeadNanPos && stubPowerUp.getPosition().equals(posBeforeDestroy)
                : "已销毁道具 setPosition(Infinity) 仍应抛出 IllegalArgumentException";

        // 4. 非法构造参数与销毁态非法时间步长拦截（空类型、空白编号、空/非有限坐标、非法步长）。
        boolean caughtNullType = false;
        try {
            new PowerUp("p-null", null, Vector2D.of(10.0, 10.0)) {
                /**
                 * 提供空的道具效果以测试构造参数校验。
                 *
                 * @param tank 道具的目标坦克
                 */
                @Override
                public void applyTo(Tank tank) {
                }
            };
        } catch (NullPointerException expected) {
            caughtNullType = true;
        }
        assert caughtNullType : "道具类型为 null 应抛出 NullPointerException";

        boolean caughtBlankId = false;
        try {
            new PowerUp("  ", PowerUpType.SHIELD, Vector2D.of(10.0, 10.0)) {
                /**
                 * 提供空的道具效果以测试构造参数校验。
                 *
                 * @param tank 道具的目标坦克
                 */
                @Override
                public void applyTo(Tank tank) {
                }
            };
        } catch (IllegalArgumentException expected) {
            caughtBlankId = true;
        }
        assert caughtBlankId : "空白道具编号应抛出 IllegalArgumentException";

        boolean caughtNullPos = false;
        try {
            new PowerUp("p-null-pos", PowerUpType.SHIELD, null) {
                /**
                 * 提供空的道具效果以测试构造参数校验。
                 *
                 * @param tank 道具的目标坦克
                 */
                @Override
                public void applyTo(Tank tank) {
                }
            };
        } catch (NullPointerException expected) {
            caughtNullPos = true;
        }
        assert caughtNullPos : "道具初始坐标为 null 应抛出 NullPointerException";

        for (Vector2D badPos : List.of(
                Vector2D.of(Double.NaN, 10.0),
                Vector2D.of(10.0, Double.POSITIVE_INFINITY)
        )) {
            boolean caughtBadPos = false;
            try {
                new PowerUp("p-bad-pos", PowerUpType.SHIELD, badPos) {
                    /**
                     * 提供空的道具效果以测试构造参数校验。
                     *
                     * @param tank 道具的目标坦克
                     */
                    @Override
                    public void applyTo(Tank tank) {
                    }
                };
            } catch (IllegalArgumentException expected) {
                caughtBadPos = true;
            }
            assert caughtBadPos : "道具非有限初始坐标应抛出 IllegalArgumentException: " + badPos;
        }

        for (double invalidDt : new double[]{-0.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            boolean caughtInvalidDt = false;
            try {
                stubPowerUp.update(invalidDt);
            } catch (IllegalArgumentException expected) {
                caughtInvalidDt = true;
            }
            assert caughtInvalidDt : "已销毁道具 update 仍应拦截非法时间步长: " + invalidDt;
        }
    }
}
