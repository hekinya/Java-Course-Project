package com.tankarena.model;

import com.tankarena.config.GameConfig;
import com.tankarena.config.Team;
import com.tankarena.controller.ControlCommand;
import com.tankarena.controller.TankController;
import com.tankarena.math.Vector2D;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 表示战场中可操控、可受击并支持多态道具增益的战斗坦克实体。
 * 继承自 {@link GameEntity}，封装生命值、护盾、加速、三连发散射弹药、
 * 车体/炮塔平滑插值转向、开火冷却与视觉表现遥测状态（后坐力、受击闪白、履带相位）。
 */
public class Tank extends GameEntity {

    /** 炮口相对坦克中心的出膛偏移距离（像素）。 */
    public static final double MUZZLE_OFFSET_PIXELS = GameConfig.TANK_RADIUS + GameConfig.BULLET_RADIUS + 2.0;

    /** 开火瞬间的炮管最大后坐力位移（像素），与渲染层快照契约对齐。 */
    private static final double MAX_RECOIL_OFFSET = 6.0;

    /** 炮管后坐力每秒恢复速度（像素/秒）。 */
    private static final double RECOIL_RECOVERY_PER_SECOND = 28.0;

    /** 受击闪白每秒衰减速度。 */
    private static final double HIT_FLASH_DECAY_PER_SECOND = 4.0;

    /** 护盾叠加上限，避免无限叠加破坏对局平衡。 */
    private static final int MAX_SHIELD_CHARGES = 2;

    /** 炮弹全局自增序号，确保 {@link #fire()} 生成唯一炮弹编号。 */
    private static final AtomicLong BULLET_SEQUENCE = new AtomicLong(1L);

    /** 坦克所属阵营。 */
    private final Team team;

    /** 坦克最大生命值。 */
    private final int maxHealth;

    /** 坦克当前剩余生命值。 */
    private int health;

    /** 车体当前朝向角度（弧度）。 */
    private double hullAngle;

    /** 炮塔当前朝向角度（弧度）。 */
    private double turretAngle;

    /** 坦克基础移动速度（像素/秒）。 */
    private final double baseMoveSpeed;

    /** 距离下一次允许开火的剩余冷却时间（秒）。 */
    private double fireCooldownSeconds;

    /** 当前持有的护盾抵挡次数。 */
    private int shieldCharges;

    /** 加速道具剩余持续时间（秒）。 */
    private double speedBoostTimerSeconds;

    /** 剩余的三连发散射强化弹药发数。 */
    private int tripleShotAmmo;

    /** 炮管后坐力视觉位移（0 到 6 像素）。 */
    private double recoilOffset;

    /** 受击闪白进度（0 到 1）。 */
    private double hitFlashProgress;

    /** 履带累计行进位移（像素），供渲染层驱动履带纹理滚动。 */
    private double treadPhase;

    /** 绑定的控制器策略（真人玩家或人机 AI），可为 {@code null}。 */
    private TankController controller;

    /**
     * 使用默认战斗参数与无控制器模式创建坦克（保持与 M0 契约及成员 B 代码完全兼容）。
     *
     * @param id 坦克唯一编号，不能为空或空白
     * @param team 所属阵营，不能为空
     * @param position 初始中心坐标，不能为空且分量有限
     * @throws NullPointerException 如果任一参数为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或坐标分量非有限
     */
    public Tank(String id, Team team, Vector2D position) {
        this(id, team, position, null);
    }

    /**
     * 使用默认战斗参数并绑定指定控制器创建坦克。
     *
     * @param id 坦克唯一编号，不能为空或空白
     * @param team 所属阵营，不能为空
     * @param position 初始中心坐标，不能为空且分量有限
     * @param controller 坦克控制器，可为 {@code null}
     * @throws NullPointerException 如果编号、阵营或坐标为 {@code null}
     * @throws IllegalArgumentException 如果编号为空白或坐标分量非有限
     */
    public Tank(String id, Team team, Vector2D position, TankController controller) {
        super(id, position, GameConfig.TANK_RADIUS);
        this.team = Objects.requireNonNull(team, "坦克阵营不能为空");
        this.maxHealth = GameConfig.TANK_DEFAULT_HEALTH;
        this.health = maxHealth;
        this.baseMoveSpeed = GameConfig.TANK_MOVE_SPEED;
        // 蓝方默认朝右（0 弧度），红方默认朝左（π 弧度），开局即面向中场。
        double initialAngle = (team == Team.RED) ? Math.PI : 0.0;
        this.hullAngle = initialAngle;
        this.turretAngle = initialAngle;
        this.fireCooldownSeconds = 0.0;
        this.shieldCharges = 0;
        this.speedBoostTimerSeconds = 0.0;
        this.tripleShotAmmo = 0;
        this.recoilOffset = 0.0;
        this.hitFlashProgress = 0.0;
        this.treadPhase = 0.0;
        this.controller = controller;
    }

    /**
     * 推进坦克内部计时器与视觉反馈衰减（开火冷却、加速时长、后坐力与受击闪白）。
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
        fireCooldownSeconds = Math.max(0.0, fireCooldownSeconds - deltaSeconds);
        speedBoostTimerSeconds = Math.max(0.0, speedBoostTimerSeconds - deltaSeconds);
        recoilOffset = Math.max(0.0, recoilOffset - RECOIL_RECOVERY_PER_SECOND * deltaSeconds);
        hitFlashProgress = Math.max(0.0, hitFlashProgress - HIT_FLASH_DECAY_PER_SECOND * deltaSeconds);
    }

    /**
     * 根据单帧控制指令更新车体朝向与炮塔平滑插值转向，并直接按位移推进位置（无墙体约束的纯实体推进）。
     * 含障碍墙体滑动碰撞的场景由 {@code PhysicsEngine} 结合 {@link #updateOrientation(ControlCommand, double)}
     * 与 {@link #computeDesiredDisplacement(ControlCommand, double)} 协同处理。
     *
     * @param command 本帧控制指令，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @throws NullPointerException 如果控制指令为 {@code null}
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    public void applyCommand(ControlCommand command, double deltaSeconds) {
        Objects.requireNonNull(command, "控制指令不能为空");
        requireValidDeltaSeconds(deltaSeconds);
        if (!active) {
            return;
        }
        updateOrientation(command, deltaSeconds);
        Vector2D displacement = computeDesiredDisplacement(command, deltaSeconds);
        if (!displacement.isZero()) {
            setPosition(position.add(displacement));
            advanceTreadPhase(displacement.length());
        }
    }

    /**
     * 按控制指令更新车体朝向与炮塔平滑插值角度。
     * 若指令携带显式瞄准角则炮塔向该角度平滑插值，否则跟随移动方向平滑转向。
     *
     * @param command 本帧控制指令，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @throws NullPointerException 如果控制指令为 {@code null}
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    public void updateOrientation(ControlCommand command, double deltaSeconds) {
        Objects.requireNonNull(command, "控制指令不能为空");
        requireValidDeltaSeconds(deltaSeconds);
        if (!active) {
            return;
        }

        Vector2D moveVector = command.getMoveVector();
        if (!moveVector.isZero()) {
            hullAngle = normalizeAngle(moveVector.angle());
        }

        Double desiredTurretAngle = command.hasExplicitAimAngle()
                ? command.getAimAngleRadians()
                : (!moveVector.isZero() ? moveVector.angle() : null);

        if (desiredTurretAngle != null) {
            double maxStep = GameConfig.TANK_TURRET_TURN_SPEED * deltaSeconds;
            turretAngle = interpolateAngle(turretAngle, desiredTurretAngle, maxStep);
        }
    }

    /**
     * 计算本帧在无障碍情况下的期望位移向量（已融合 8 方向归一化与加速道具倍率）。
     *
     * @param command 本帧控制指令，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @return 期望位移向量
     * @throws NullPointerException 如果控制指令为 {@code null}
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    public Vector2D computeDesiredDisplacement(ControlCommand command, double deltaSeconds) {
        Objects.requireNonNull(command, "控制指令不能为空");
        requireValidDeltaSeconds(deltaSeconds);
        if (!active) {
            return Vector2D.ZERO;
        }
        Vector2D unitMove = command.getMoveVector();
        if (unitMove.isZero()) {
            return Vector2D.ZERO;
        }
        return unitMove.scale(getCurrentMoveSpeed() * deltaSeconds);
    }

    /**
     * 按实际移动距离推进履带纹理相位。
     *
     * @param movedPixels 本帧实际移动的像素距离，必须为非负有限数值
     * @throws IllegalArgumentException 如果移动距离为负数或非有限数值
     */
    public void advanceTreadPhase(double movedPixels) {
        if (!Double.isFinite(movedPixels) || movedPixels < 0.0) {
            throw new IllegalArgumentException("履带移动距离必须为非负有限数值");
        }
        treadPhase += movedPixels;
    }

    /**
     * 对坦克施加伤害。若当前持有护盾则消耗 1 层护盾完全抵挡本次伤害；
     * 否则扣除生命值并在生命值归零时自动调用 {@link #destroy()}。
     *
     * @param amount 伤害点数，必须大于零
     * @return 实际造成生命值扣减时返回 {@code true}；被护盾抵挡或坦克已销毁时返回 {@code false}
     * @throws IllegalArgumentException 如果伤害点数不大于零
     */
    public boolean takeDamage(int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("伤害点数必须大于零");
        }
        if (!active) {
            return false;
        }
        hitFlashProgress = 1.0;
        if (shieldCharges > 0) {
            shieldCharges--;
            return false;
        }
        health = Math.max(0, health - amount);
        if (health == 0) {
            destroy();
        }
        return true;
    }

    /**
     * 尝试按当前炮塔朝向开火发射炮弹。
     * 若处于冷却中或坦克已销毁则返回空列表；若持有三连发弹药则按 ±15° 扇形齐射 3 发炮弹并消耗 1 发强化弹药。
     *
     * @return 本次发射产生的不可变炮弹列表（未开火时为空列表）
     */
    public List<Bullet> fire() {
        if (!active || !canFire()) {
            return List.of();
        }

        boolean useTripleShot = tripleShotAmmo > 0;
        double[] spreadOffsets = useTripleShot
                ? new double[]{-GameConfig.TRIPLE_SHOT_SPREAD_RADIANS, 0.0, GameConfig.TRIPLE_SHOT_SPREAD_RADIANS}
                : new double[]{0.0};

        if (useTripleShot) {
            tripleShotAmmo--;
        }
        fireCooldownSeconds = GameConfig.TANK_FIRE_COOLDOWN_SECONDS;
        recoilOffset = MAX_RECOIL_OFFSET;

        List<Bullet> spawned = new ArrayList<>(spreadOffsets.length);
        for (double offset : spreadOffsets) {
            double shotAngle = turretAngle + offset;
            Vector2D direction = Vector2D.fromAngle(shotAngle);
            Vector2D muzzlePos = position.add(direction.scale(MUZZLE_OFFSET_PIXELS));
            Vector2D bulletVelocity = direction.scale(GameConfig.BULLET_SPEED);
            String bulletId = "bullet-" + id + "-" + BULLET_SEQUENCE.getAndIncrement();
            spawned.add(new Bullet(bulletId, id, team, muzzlePos, bulletVelocity));
        }
        return List.copyOf(spawned);
    }

    /**
     * 为坦克增加 1 层护盾（不超过上限 {@value #MAX_SHIELD_CHARGES}）。
     */
    public void addShieldCharge() {
        if (active && shieldCharges < MAX_SHIELD_CHARGES) {
            shieldCharges++;
        }
    }

    /**
     * 激活或刷新坦克的加速增益时长（取剩余时长与新时长中的较大值）。
     *
     * @param durationSeconds 加速持续时长（秒），必须为正有限数值
     * @throws IllegalArgumentException 如果时长不大于零或非有限数值
     */
    public void activateSpeedBoost(double durationSeconds) {
        if (!Double.isFinite(durationSeconds) || durationSeconds <= 0.0) {
            throw new IllegalArgumentException("加速持续时间必须为正有限数值");
        }
        if (active) {
            speedBoostTimerSeconds = Math.max(speedBoostTimerSeconds, durationSeconds);
        }
    }

    /**
     * 为坦克补充三连发散射强化弹药数量。
     *
     * @param ammoCount 补充弹药发数，必须大于零
     * @throws IllegalArgumentException 如果补充发数不大于零
     */
    public void addTripleShotAmmo(int ammoCount) {
        if (ammoCount <= 0) {
            throw new IllegalArgumentException("散射弹药补充数量必须大于零");
        }
        if (active) {
            tripleShotAmmo += ammoCount;
        }
    }

    /**
     * 获取坦克所属阵营。
     *
     * @return 所属阵营
     */
    public Team getTeam() {
        return team;
    }

    /**
     * 获取坦克当前剩余生命值。
     *
     * @return 当前生命值
     */
    public int getHealth() {
        return health;
    }

    /**
     * 获取坦克最大生命值。
     *
     * @return 最大生命值
     */
    public int getMaxHealth() {
        return maxHealth;
    }

    /**
     * 获取车体当前朝向角度（弧度）。
     *
     * @return 车体朝向弧度
     */
    public double getHullAngle() {
        return hullAngle;
    }

    /**
     * 设置车体朝向角度（弧度）。
     *
     * @param hullAngle 新的车体朝向弧度，必须为有限数值
     * @throws IllegalArgumentException 如果朝向角度为 {@code NaN} 或无穷大
     */
    public void setHullAngle(double hullAngle) {
        if (!Double.isFinite(hullAngle)) {
            throw new IllegalArgumentException("车体朝向角度必须为有限数值");
        }
        this.hullAngle = normalizeAngle(hullAngle);
    }

    /**
     * 获取炮塔当前朝向角度（弧度）。
     *
     * @return 炮塔朝向弧度
     */
    public double getTurretAngle() {
        return turretAngle;
    }

    /**
     * 设置炮塔朝向角度（弧度）。
     *
     * @param turretAngle 新的炮塔朝向弧度，必须为有限数值
     * @throws IllegalArgumentException 如果朝向角度为 {@code NaN} 或无穷大
     */
    public void setTurretAngle(double turretAngle) {
        if (!Double.isFinite(turretAngle)) {
            throw new IllegalArgumentException("炮塔朝向角度必须为有限数值");
        }
        this.turretAngle = normalizeAngle(turretAngle);
    }

    /**
     * 获取坦克基础移动速度（像素/秒）。
     *
     * @return 基础移动速度
     */
    public double getBaseMoveSpeed() {
        return baseMoveSpeed;
    }

    /**
     * 获取坦克当前实际移动速度（像素/秒，处于加速状态时叠加 {@link GameConfig#SPEED_BOOST_MULTIPLIER}）。
     *
     * @return 当前实际移动速度
     */
    public double getCurrentMoveSpeed() {
        return hasSpeedBoost() ? baseMoveSpeed * GameConfig.SPEED_BOOST_MULTIPLIER : baseMoveSpeed;
    }

    /**
     * 获取距离下一次开火的剩余冷却时间（秒）。
     *
     * @return 剩余开火冷却秒数
     */
    public double getFireCooldownSeconds() {
        return fireCooldownSeconds;
    }

    /**
     * 判断坦克当前是否满足开火条件（存活且冷却归零）。
     *
     * @return 可立即开火返回 {@code true}
     */
    public boolean canFire() {
        return active && fireCooldownSeconds <= 0.0;
    }

    /**
     * 获取当前剩余护盾层数。
     *
     * @return 剩余护盾层数
     */
    public int getShieldCharges() {
        return shieldCharges;
    }

    /**
     * 判断坦克当前是否拥有护盾。
     *
     * @return 持有至少 1 层护盾返回 {@code true}
     */
    public boolean hasShield() {
        return shieldCharges > 0;
    }

    /**
     * 获取加速增益剩余持续时间（秒）。
     *
     * @return 剩余加速秒数
     */
    public double getSpeedBoostRemainingSeconds() {
        return speedBoostTimerSeconds;
    }

    /**
     * 判断坦克当前是否处于加速增益状态。
     *
     * @return 处于加速状态返回 {@code true}
     */
    public boolean hasSpeedBoost() {
        return speedBoostTimerSeconds > 0.0;
    }

    /**
     * 获取剩余的三连发散射强化弹药发数。
     *
     * @return 剩余三连发弹药数
     */
    public int getTripleShotAmmo() {
        return tripleShotAmmo;
    }

    /**
     * 获取当前炮管后坐力视觉位移（0 到 6 像素）。
     *
     * @return 后坐力位移像素数
     */
    public double getRecoilOffset() {
        return recoilOffset;
    }

    /**
     * 获取当前受击闪白强度（0 到 1）。
     *
     * @return 受击闪白强度
     */
    public double getHitFlashProgress() {
        return hitFlashProgress;
    }

    /**
     * 获取履带累计滚动相位（像素）。
     *
     * @return 履带相位像素值
     */
    public double getTreadPhase() {
        return treadPhase;
    }

    /**
     * 获取绑定在坦克上的控制器策略。
     *
     * @return 坦克控制器，未绑定时返回 {@code null}
     */
    public TankController getController() {
        return controller;
    }

    /**
     * 为坦克绑定或替换控制器策略。
     *
     * @param controller 新的控制器策略，可为 {@code null}
     */
    public void setController(TankController controller) {
        this.controller = controller;
    }

    /**
     * 按最短角差将当前角度平滑插值向目标角度旋转，单步旋转量不超过 {@code maxStep}。
     *
     * @param current 当前角度（弧度）
     * @param target 目标角度（弧度）
     * @param maxStep 本帧允许的最大旋转弧度
     * @return 插值后的规范化角度（范围负 π 到正 π）
     */
    private static double interpolateAngle(double current, double target, double maxStep) {
        double delta = normalizeAngle(target - current);
        if (Math.abs(delta) <= maxStep) {
            return normalizeAngle(target);
        }
        return normalizeAngle(current + Math.copySign(maxStep, delta));
    }

    /**
     * 将任意弧度角归一化至 {@code (-π, π]} 区间，避免角度持续累加导致精度漂移。
     *
     * @param angle 原始弧度角
     * @return 归一化后的弧度角
     */
    private static double normalizeAngle(double angle) {
        double twoPi = Math.PI * 2.0;
        double wrapped = (angle + Math.PI) % twoPi;
        if (wrapped <= 0.0) {
            wrapped += twoPi;
        }
        return wrapped - Math.PI;
    }
}
