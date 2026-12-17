package com.tankarena.engine;

import com.tankarena.config.GameConfig;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Bullet;
import com.tankarena.model.Tank;
import com.tankarena.model.Wall;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 战场碰撞检测与几何求解器。
 * 负责处理坦克贴墙分轴平滑滑动、坦克间弹性分离、炮口贴墙防穿墙修正、
 * 以及炮弹子步进 + 二分首次接触点求精 + 镜像跳弹反射 + 连续扫掠坦克命中判定。
 */
public final class CollisionResolver {

    /** 首次接触点二分求精迭代次数（精度小于 0.001 像素）。 */
    private static final int CONTACT_BINARY_SEARCH_STEPS = 12;

    /** 判定严格 45 度墙角撞击的法线分量差阈值（像素）。 */
    private static final double CORNER_EPSILON = 0.05;

    /** 炮弹直线飞行时向轨迹队列追加采样点的最小间距（像素）。 */
    private static final double TRAIL_SAMPLE_DISTANCE = 14.0;

    /**
     * 封装单颗炮弹在一帧物理步进中的跳弹折点与坦克命中结果，供物理引擎在状态更新后统一发布事件。
     */
    public static final class BulletStepOutcome {

        /** 本帧内产生的所有墙面反弹接触点坐标（按发生顺序排列）。 */
        private final List<Vector2D> bouncePoints;

        /** 本帧内命中的坦克实体，未命中时为 {@code null}。 */
        private final Tank hitTank;

        /** 命中发生时的逻辑坐标，未命中时为 {@code null}。 */
        private final Vector2D hitPosition;

        /**
         * 创建单帧炮弹步进结果对象。
         *
         * @param bouncePoints 墙面反弹点列表，不能为空
         * @param hitTank 命中的坦克，未命中可为 {@code null}
         * @param hitPosition 命中坐标，未命中可为 {@code null}
         * @throws NullPointerException 如果反弹点列表为 {@code null}
         */
        public BulletStepOutcome(List<Vector2D> bouncePoints, Tank hitTank, Vector2D hitPosition) {
            this.bouncePoints = List.copyOf(Objects.requireNonNull(bouncePoints, "反弹点列表不能为空"));
            this.hitTank = hitTank;
            this.hitPosition = hitPosition;
        }

        /**
         * 获取本帧记录的全部反弹点坐标。
         *
         * @return 不可变的反弹点列表
         */
        public List<Vector2D> getBouncePoints() {
            return bouncePoints;
        }

        /**
         * 获取本帧命中的坦克实体。
         *
         * @return 命中的坦克，未命中返回 {@code null}
         */
        public Tank getHitTank() {
            return hitTank;
        }

        /**
         * 获取本帧命中的逻辑坐标。
         *
         * @return 命中坐标，未命中返回 {@code null}
         */
        public Vector2D getHitPosition() {
            return hitPosition;
        }
    }

    /**
     * 创建默认碰撞求解器实例。
     */
    public CollisionResolver() {
    }

    /**
     * 分轴求解坦克在障碍墙体与战场边界约束下的平滑滑动目标位置。
     * 先尝试横向移动再尝试纵向移动，使斜向贴墙输入沿切线顺滑滑动而不卡死。
     *
     * @param currentPosition 坦克当前中心坐标，不能为空
     * @param displacement 本帧期望位移向量，不能为空
     * @param tankRadius 坦克碰撞半径，必须为正有限数值
     * @param walls 战场墙体列表，不能为空
     * @return 合法且不与墙体重叠的新位置坐标
     * @throws NullPointerException 如果坐标、位移或墙体列表为 {@code null}
     * @throws IllegalArgumentException 如果坦克半径非正或非有限数值
     */
    public Vector2D resolveTankMovement(
            Vector2D currentPosition,
            Vector2D displacement,
            double tankRadius,
            List<Wall> walls
    ) {
        Objects.requireNonNull(currentPosition, "坦克当前坐标不能为空");
        Objects.requireNonNull(displacement, "期望位移向量不能为空");
        Objects.requireNonNull(walls, "墙体列表不能为空");
        if (!Double.isFinite(tankRadius) || tankRadius <= 0.0) {
            throw new IllegalArgumentException("坦克半径必须为正有限数值");
        }

        double x = clampArenaX(currentPosition.getX(), tankRadius);
        double y = clampArenaY(currentPosition.getY(), tankRadius);

        // 第一轴：沿 X 方向推进，遇墙则二分贴紧墙面，保留 Y 方向自由度实现贴墙滑动。
        double targetX = clampArenaX(x + displacement.getX(), tankRadius);
        if (!intersectsAnyWall(walls, targetX, y, tankRadius)) {
            x = targetX;
        } else if (Math.abs(targetX - x) > 1e-6) {
            x = binarySearchClearAxis(walls, x, y, targetX, y, tankRadius)[0];
        }

        // 第二轴：在已求解的 X 位置上沿 Y 方向推进，遇墙则二分贴紧墙面。
        double targetY = clampArenaY(y + displacement.getY(), tankRadius);
        if (!intersectsAnyWall(walls, x, targetY, tankRadius)) {
            y = targetY;
        } else if (Math.abs(targetY - y) > 1e-6) {
            y = binarySearchClearAxis(walls, x, y, x, targetY, tankRadius)[1];
        }

        return Vector2D.of(x, y);
    }

    /**
     * 对战场中相互重叠的存活坦克执行对称推离，防止多辆坦克重合成一点；
     * 推离后的位置仍受墙体与战场边界约束。
     *
     * @param tanks 当前战场坦克列表，不能为空
     * @param walls 当前战场墙体列表，不能为空
     * @throws NullPointerException 如果坦克列表或墙体列表为 {@code null}
     */
    public void resolveTankOverlaps(List<Tank> tanks, List<Wall> walls) {
        Objects.requireNonNull(tanks, "坦克列表不能为空");
        Objects.requireNonNull(walls, "墙体列表不能为空");

        int count = tanks.size();
        for (int i = 0; i < count; i++) {
            Tank first = tanks.get(i);
            if (first == null || !first.isActive()) {
                continue;
            }
            for (int j = i + 1; j < count; j++) {
                Tank second = tanks.get(j);
                if (second == null || !second.isActive()) {
                    continue;
                }
                double dx = second.getPosition().getX() - first.getPosition().getX();
                double dy = second.getPosition().getY() - first.getPosition().getY();
                double minDist = first.getRadius() + second.getRadius();
                double distSq = dx * dx + dy * dy;
                if (distSq >= minDist * minDist) {
                    continue;
                }

                double dist = Math.sqrt(distSq);
                double nx = dist > 1e-6 ? dx / dist : 1.0;
                double ny = dist > 1e-6 ? dy / dist : 0.0;
                double push = (minDist - dist) * 0.5 + 0.05;

                Vector2D firstResolved = resolveTankMovement(
                        first.getPosition(), Vector2D.of(-nx * push, -ny * push), first.getRadius(), walls
                );
                Vector2D secondResolved = resolveTankMovement(
                        second.getPosition(), Vector2D.of(nx * push, ny * push), second.getRadius(), walls
                );
                first.setPosition(firstResolved);
                second.setPosition(secondResolved);
            }
        }
    }

    /**
     * 修正贴墙开火时的炮弹出膛坐标，防止炮口直接伸入墙体内部导致炮弹穿墙或卡死。
     *
     * @param tankCenter 发射坦克中心坐标，不能为空
     * @param desiredMuzzle 期望的炮口出膛坐标，不能为空
     * @param bulletRadius 炮弹碰撞半径，必须为正有限数值
     * @param walls 战场墙体列表，不能为空
     * @return 安全的出膛坐标（不与墙体重叠）
     * @throws NullPointerException 如果任一对象参数为 {@code null}
     * @throws IllegalArgumentException 如果炮弹半径非正或非有限数值
     */
    public Vector2D resolveSafeBulletSpawn(
            Vector2D tankCenter,
            Vector2D desiredMuzzle,
            double bulletRadius,
            List<Wall> walls
    ) {
        Objects.requireNonNull(tankCenter, "坦克中心坐标不能为空");
        Objects.requireNonNull(desiredMuzzle, "期望出膛坐标不能为空");
        Objects.requireNonNull(walls, "墙体列表不能为空");
        if (!Double.isFinite(bulletRadius) || bulletRadius <= 0.0) {
            throw new IllegalArgumentException("炮弹半径必须为正有限数值");
        }

        // 检查从坦克中心到炮口沿线是否畅通，避免窄墙被炮口直接跨过。
        double x0 = tankCenter.getX();
        double y0 = tankCenter.getY();
        double x1 = desiredMuzzle.getX();
        double y1 = desiredMuzzle.getY();
        int samples = 4;
        for (int i = 1; i <= samples; i++) {
            double t = (double) i / samples;
            double sx = x0 + (x1 - x0) * t;
            double sy = y0 + (y1 - y0) * t;
            if (intersectsAnyWall(walls, sx, sy, bulletRadius) || isOutsideArena(sx, sy, bulletRadius)) {
                double[] safe = binarySearchClearAxis(walls, x0, y0, sx, sy, bulletRadius);
                return Vector2D.of(safe[0], safe[1]);
            }
        }
        return desiredMuzzle;
    }

    /**
     * 使用自适应子步进推进炮弹位置，执行精确首次接触点镜像反射与连续扫掠坦克命中检测。
     * 炮弹的所有位置、速度、反弹次数、尾迹点与销毁状态均在本方法内完成更新，
     * 返回的 {@link BulletStepOutcome} 供物理引擎在状态更新后发布领域事件。
     *
     * @param bullet 待推进的炮弹实体，不能为空
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @param walls 战场墙体列表，不能为空
     * @param tanks 战场坦克列表，不能为空
     * @param selfDamageEnabled 当前是否允许反弹后的炮弹击中发射者自身
     * @return 本帧反弹与命中结果对象
     * @throws NullPointerException 如果炮弹、墙体列表或坦克列表为 {@code null}
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    public BulletStepOutcome advanceBullet(
            Bullet bullet,
            double deltaSeconds,
            List<Wall> walls,
            List<Tank> tanks,
            boolean selfDamageEnabled
    ) {
        Objects.requireNonNull(bullet, "炮弹实体不能为空");
        Objects.requireNonNull(walls, "墙体列表不能为空");
        Objects.requireNonNull(tanks, "坦克列表不能为空");
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间步长必须为非负有限数值");
        }

        List<Vector2D> bouncePoints = new ArrayList<>();
        if (!bullet.isActive() || deltaSeconds == 0.0) {
            return new BulletStepOutcome(bouncePoints, null, null);
        }

        double speed = bullet.getVelocity().length();
        double totalDistance = speed * deltaSeconds;
        // 至少拆分 GameConfig.BULLET_SUB_STEPS 步，且保证单步位移不超过炮弹半径的 0.8 倍，彻底杜绝穿墙。
        int adaptiveSteps = (int) Math.ceil(totalDistance / (bullet.getRadius() * 0.8));
        int subSteps = Math.max(GameConfig.BULLET_SUB_STEPS, adaptiveSteps);
        double subDt = deltaSeconds / subSteps;

        for (int step = 0; step < subSteps && bullet.isActive(); step++) {
            double remainingDt = subDt;
            int reflections = 0;
            // 单子步内允许最多 2 次连续反射，确保内直角墙角（双墙交汇）在同一步内完整折返而不丢失余量。
            while (remainingDt > 1e-9 && reflections < 2 && bullet.isActive()) {
                double x0 = bullet.getPosition().getX();
                double y0 = bullet.getPosition().getY();
                double vx = bullet.getVelocity().getX();
                double vy = bullet.getVelocity().getY();
                double x1 = x0 + vx * remainingDt;
                double y1 = y0 + vy * remainingDt;

                boolean hitWallOrBorder = intersectsAnyWall(walls, x1, y1, bullet.getRadius())
                        || isOutsideArena(x1, y1, bullet.getRadius());

                if (!hitWallOrBorder) {
                    TankHitResult tankHit = findClosestTankHitOnSegment(
                            bullet, x0, y0, x1, y1, tanks, selfDamageEnabled
                    );
                    if (tankHit != null) {
                        bullet.setPosition(tankHit.hitPoint);
                        bullet.recordTrailPoint(tankHit.hitPoint);
                        bullet.destroy();
                        return new BulletStepOutcome(bouncePoints, tankHit.tank, tankHit.hitPoint);
                    }
                    bullet.setPosition(Vector2D.of(x1, y1));
                    break;
                }

                // 二分求精首次接触墙面/边界的精确比例，误差小于 0.001 像素。
                double tLow = 0.0;
                double tHigh = 1.0;
                for (int iter = 0; iter < CONTACT_BINARY_SEARCH_STEPS; iter++) {
                    double mid = 0.5 * (tLow + tHigh);
                    double mx = x0 + (x1 - x0) * mid;
                    double my = y0 + (y1 - y0) * mid;
                    if (intersectsAnyWall(walls, mx, my, bullet.getRadius())
                            || isOutsideArena(mx, my, bullet.getRadius())) {
                        tHigh = mid;
                    } else {
                        tLow = mid;
                    }
                }

                double contactX = x0 + (x1 - x0) * tLow;
                double contactY = y0 + (y1 - y0) * tLow;
                double probeX = x0 + (x1 - x0) * tHigh;
                double probeY = y0 + (y1 - y0) * tHigh;

                // 检查在抵达墙面之前的入射段上是否已先命中坦克。
                TankHitResult preBounceHit = findClosestTankHitOnSegment(
                        bullet, x0, y0, contactX, contactY, tanks, selfDamageEnabled
                );
                if (preBounceHit != null) {
                    bullet.setPosition(preBounceHit.hitPoint);
                    bullet.recordTrailPoint(preBounceHit.hitPoint);
                    bullet.destroy();
                    return new BulletStepOutcome(bouncePoints, preBounceHit.tank, preBounceHit.hitPoint);
                }

                Vector2D contactPoint = Vector2D.of(contactX, contactY);
                bullet.setPosition(contactPoint);

                int axis = resolveCollisionAxis(walls, contactX, contactY, probeX, probeY, bullet.getRadius());
                boolean survivedBounce = switch (axis) {
                    case 1 -> bullet.bounceX();
                    case 2 -> bullet.bounceY();
                    default -> bullet.bounceCorner();
                };

                if (!survivedBounce) {
                    return new BulletStepOutcome(bouncePoints, null, null);
                }
                bouncePoints.add(contactPoint);

                // 保留本子步剩余时间继续沿反射速度推进，处理内直角二次反射或反射后命中。
                remainingDt *= (1.0 - tLow);
                reflections++;
            }
        }

        // 直线飞行段按间距采样记录尾迹点，兼顾平滑尾迹与队列长度上限。
        if (bullet.isActive()) {
            List<Vector2D> trail = bullet.getTrailPoints();
            if (trail.isEmpty() || trail.get(trail.size() - 1).distanceTo(bullet.getPosition()) >= TRAIL_SAMPLE_DISTANCE) {
                bullet.recordTrailPoint();
            }
        }
        return new BulletStepOutcome(bouncePoints, null, null);
    }

    /**
     * 沿单段位移求解炮弹最先进入目标坦克碰撞圆（{@code TANK_RADIUS + BULLET_RADIUS}）的精确入射点，
     * 避免最近点投影误差导致多坦克命中次序偏移或受击特效落在坦克中心。
     *
     * @param bullet 当前炮弹
     * @param x0 线段起点横坐标
     * @param y0 线段起点纵坐标
     * @param x1 线段终点横坐标
     * @param y1 线段终点纵坐标
     * @param tanks 战场坦克列表
     * @param selfDamageEnabled 是否开启跳弹自伤开关
     * @return 最先命中的坦克与精确入射点，未命中返回 {@code null}
     */
    private static TankHitResult findClosestTankHitOnSegment(
            Bullet bullet,
            double x0,
            double y0,
            double x1,
            double y1,
            List<Tank> tanks,
            boolean selfDamageEnabled
    ) {
        Tank bestTank = null;
        double bestT = Double.POSITIVE_INFINITY;
        double bestHitX = x0;
        double bestHitY = y0;

        double segX = x1 - x0;
        double segY = y1 - y0;
        double a = segX * segX + segY * segY;

        for (Tank tank : tanks) {
            if (tank == null || !tank.isActive() || !canBulletDamageTank(bullet, tank, selfDamageEnabled)) {
                continue;
            }
            double hitRadius = tank.getRadius() + bullet.getRadius();
            double fx = x0 - tank.getPosition().getX();
            double fy = y0 - tank.getPosition().getY();
            double c = fx * fx + fy * fy - hitRadius * hitRadius;

            double tEntry;
            if (c <= 0.0) {
                // 线段起点已位于碰撞圆内或圆周上，立即于 t = 0 命中。
                tEntry = 0.0;
            } else if (a <= 1e-12) {
                continue;
            } else {
                double b = 2.0 * (fx * segX + fy * segY);
                double disc = b * b - 4.0 * a * c;
                if (disc < 0.0) {
                    continue;
                }
                tEntry = (-b - Math.sqrt(disc)) / (2.0 * a);
                if (tEntry < 0.0 || tEntry > 1.0) {
                    continue;
                }
            }

            if (tEntry < bestT) {
                bestT = tEntry;
                bestTank = tank;
                bestHitX = x0 + segX * tEntry;
                bestHitY = y0 + segY * tEntry;
            }
        }

        return bestTank == null ? null : new TankHitResult(bestTank, Vector2D.of(bestHitX, bestHitY));
    }

    /**
     * 判断指定炮弹是否允许对目标坦克造成伤害。
     * 敌方阵营始终可被命中；开启跳弹自伤开关时，仅允许至少经过 1 次墙面反弹的炮弹击中发射者自身，
     * 防止出膛瞬间误伤自己。
     *
     * @param bullet 当前炮弹
     * @param tank 目标坦克
     * @param selfDamageEnabled 是否开启跳弹自伤规则
     * @return 允许造成伤害返回 {@code true}
     */
    private static boolean canBulletDamageTank(Bullet bullet, Tank tank, boolean selfDamageEnabled) {
        if (bullet.getTeam() != tank.getTeam()) {
            return true;
        }
        return selfDamageEnabled
                && bullet.getOwnerId().equals(tank.getId())
                && bullet.getBounceCount() > 0;
    }

    /**
     * 汇总探针点处所有相交战场边界与活动墙体的法线轴向：{@code 1} 为竖直面（翻转 vx），
     * {@code 2} 为水平面（翻转 vy），{@code 3} 为双轴墙角（同时翻转 vx 与 vy）。
     *
     * @param walls 墙体列表
     * @param contactX 接触前圆心横坐标
     * @param contactY 接触前圆心纵坐标
     * @param probeX 侵入点圆心横坐标
     * @param probeY 侵入点圆心纵坐标
     * @param radius 炮弹半径
     * @return 反射轴向编码
     */
    private static int resolveCollisionAxis(
            List<Wall> walls,
            double contactX,
            double contactY,
            double probeX,
            double probeY,
            double radius
    ) {
        boolean hitX = probeX - radius < 0.0 || probeX + radius > GameConfig.ARENA_WIDTH;
        boolean hitY = probeY - radius < 0.0 || probeY + radius > GameConfig.ARENA_HEIGHT;

        double radiusSquared = radius * radius;
        double bestDistSq = Double.POSITIVE_INFINITY;
        double bestAbsNx = 0.0;
        double bestAbsNy = 0.0;

        for (Wall wall : walls) {
            if (wall == null || !wall.isActive()) {
                continue;
            }
            RectBounds bounds = wall.getBounds();
            double closestProbeX = Math.max(bounds.getMinX(), Math.min(probeX, bounds.getMaxX()));
            double closestProbeY = Math.max(bounds.getMinY(), Math.min(probeY, bounds.getMaxY()));
            double pdx = probeX - closestProbeX;
            double pdy = probeY - closestProbeY;
            double distSq = pdx * pdx + pdy * pdy;

            double closestContactX = Math.max(bounds.getMinX(), Math.min(contactX, bounds.getMaxX()));
            double closestContactY = Math.max(bounds.getMinY(), Math.min(contactY, bounds.getMaxY()));
            double absNx = Math.abs(contactX - closestContactX);
            double absNy = Math.abs(contactY - closestContactY);
            if (absNx <= 1e-9 && absNy <= 1e-9) {
                absNx = Math.abs(probeX - contactX);
                absNy = Math.abs(probeY - contactY);
            }

            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                bestAbsNx = absNx;
                bestAbsNy = absNy;
            }
            // 累加所有与探针圆相交的墙体法线轴，避免内直角双墙交汇时漏判第二堵墙。
            if (distSq <= radiusSquared) {
                if (Math.abs(absNx - absNy) <= CORNER_EPSILON) {
                    hitX = true;
                    hitY = true;
                } else if (absNx > absNy) {
                    hitX = true;
                } else {
                    hitY = true;
                }
            }
        }

        if (!hitX && !hitY) {
            if (Math.abs(bestAbsNx - bestAbsNy) <= CORNER_EPSILON) {
                return 3;
            }
            return bestAbsNx > bestAbsNy ? 1 : 2;
        }
        return (hitX && hitY) ? 3 : (hitX ? 1 : 2);
    }

    /**
     * 沿单段位移二分求得不与墙体重叠的最远合法位置，供贴墙滑动与炮口修正复用。
     *
     * @param walls 墙体列表
     * @param clearX 已知合法起点 X
     * @param clearY 已知合法起点 Y
     * @param blockedX 被阻挡终点 X
     * @param blockedY 被阻挡终点 Y
     * @param radius 圆形半径
     * @return {@code [safeX, safeY]} 二元数组
     */
    private static double[] binarySearchClearAxis(
            List<Wall> walls,
            double clearX,
            double clearY,
            double blockedX,
            double blockedY,
            double radius
    ) {
        double low = 0.0;
        double high = 1.0;
        for (int i = 0; i < CONTACT_BINARY_SEARCH_STEPS; i++) {
            double mid = 0.5 * (low + high);
            double mx = clearX + (blockedX - clearX) * mid;
            double my = clearY + (blockedY - clearY) * mid;
            if (intersectsAnyWall(walls, mx, my, radius) || isOutsideArena(mx, my, radius)) {
                high = mid;
            } else {
                low = mid;
            }
        }
        return new double[]{
                clearX + (blockedX - clearX) * low,
                clearY + (blockedY - clearY) * low
        };
    }

    /**
     * 零临时对象判断指定圆是否与任意存活墙体相交或相切。
     *
     * @param walls 墙体列表
     * @param cx 圆心横坐标
     * @param cy 圆心纵坐标
     * @param radius 圆半径
     * @return 与任一墙体相交或相切返回 {@code true}
     */
    public static boolean intersectsAnyWall(List<Wall> walls, double cx, double cy, double radius) {
        double radiusSquared = radius * radius;
        for (Wall wall : walls) {
            if (wall == null || !wall.isActive()) {
                continue;
            }
            RectBounds bounds = wall.getBounds();
            double closestX = Math.max(bounds.getMinX(), Math.min(cx, bounds.getMaxX()));
            double closestY = Math.max(bounds.getMinY(), Math.min(cy, bounds.getMaxY()));
            double dx = cx - closestX;
            double dy = cy - closestY;
            if (dx * dx + dy * dy <= radiusSquared) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断给定圆是否超出逻辑战场矩形边界。
     *
     * @param cx 圆心横坐标
     * @param cy 圆心纵坐标
     * @param radius 圆半径
     * @return 超出战场边界返回 {@code true}
     */
    private static boolean isOutsideArena(double cx, double cy, double radius) {
        return cx - radius < 0.0
                || cx + radius > GameConfig.ARENA_WIDTH
                || cy - radius < 0.0
                || cy + radius > GameConfig.ARENA_HEIGHT;
    }

    /**
     * 将横坐标钳制在允许半径停留的战场宽度范围内。
     *
     * @param x 原始横坐标
     * @param radius 实体半径
     * @return 钳制后的横坐标
     */
    private static double clampArenaX(double x, double radius) {
        return Math.max(radius, Math.min(x, GameConfig.ARENA_WIDTH - radius));
    }

    /**
     * 将纵坐标钳制在允许半径停留的战场高度范围内。
     *
     * @param y 原始纵坐标
     * @param radius 实体半径
     * @return 钳制后的纵坐标
     */
    private static double clampArenaY(double y, double radius) {
        return Math.max(radius, Math.min(y, GameConfig.ARENA_HEIGHT - radius));
    }

    /**
     * 内部不可变记录：封装单次炮弹扫掠命中的坦克及其精确命中点。
     */
    private static final class TankHitResult {

        /** 被命中的坦克实体。 */
        private final Tank tank;

        /** 精确命中点坐标。 */
        private final Vector2D hitPoint;

        /**
         * 创建坦克命中结果记录。
         *
         * @param tank 被命中的坦克
         * @param hitPoint 精确命中坐标
         */
        private TankHitResult(Tank tank, Vector2D hitPoint) {
            this.tank = tank;
            this.hitPoint = hitPoint;
        }
    }
}
