package com.tankarena.ai;

import com.tankarena.config.Direction;
import com.tankarena.config.GameConfig;
import com.tankarena.engine.GameWorld;
import com.tankarena.map.ArenaMap;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Tank;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * 人机 AI 战术几何、网格寻路与射线跳弹辅助工具类。
 * 集中封装最近敌方检索、统一炮弹半径口径的直线视野（LOS）判定、基于 24×15 网格的轻量 BFS 寻路
 * 以及基于网格邻域加速与二分首次接触点求精的 1 次反弹跳弹预判。
 */
final class AiTactics {

    /** 按顺时针排列的 8 个非静止移动方向，便于按角度偏转绕障。 */
    private static final Direction[] CLOCKWISE_DIRECTIONS = {
            Direction.RIGHT,
            Direction.DOWN_RIGHT,
            Direction.DOWN,
            Direction.DOWN_LEFT,
            Direction.LEFT,
            Direction.UP_LEFT,
            Direction.UP,
            Direction.UP_RIGHT
    };

    /** 绕障时尝试的角度偏转步数顺序（0°、±45°、±90°、±135°、180°）。 */
    private static final int[] DEFLECTION_OFFSETS = {0, 1, -1, 2, -2, 3, -3, 4};

    /** 网格 BFS 四方向偏移（右、下、左、上），保证路点不斜切墙角。 */
    private static final int[] BFS_COL_OFFSETS = {1, 0, -1, 0};

    /** 网格 BFS 四方向纵轴偏移（右、下、左、上）。 */
    private static final int[] BFS_ROW_OFFSETS = {0, 1, 0, -1};

    /** 直线视野（LOS）采样步进距离（像素）。 */
    private static final double LOS_STEP_PIXELS = 4.0;

    /** 跳弹试探射线粗步进距离（像素）。 */
    private static final double RICOCHET_STEP_PIXELS = 4.0;

    /** 首次接触点二分求精迭代次数（4px / 2^12，精度小于 0.001px）。 */
    private static final int CONTACT_BINARY_SEARCH_STEPS = 12;

    /** 跳弹试探射线的最大飞行距离（像素）。 */
    private static final double RICOCHET_MAX_DISTANCE = 920.0;

    /** 跳弹试探候选角度数量（每 4 度扫描一束射线）。 */
    private static final int RICOCHET_ANGLE_SAMPLES = 90;

    /** 跳弹墙角判定容差：法线水平/垂直分量差小于该值视为撞击墙角，不作为可靠跳弹点。 */
    private static final double CORNER_NORMAL_AMBIGUITY_EPSILON = 0.25;

    /**
     * 私有构造方法，禁止外部实例化工具类。
     */
    private AiTactics() {
    }

    /**
     * 在战场中查找距离当前坦克最近的存活敌方坦克。
     *
     * @param self 当前 AI 控制的坦克，不能为空
     * @param world 当前战场世界，不能为空
     * @return 最近的存活敌方坦克，不存在时返回 {@link Optional#empty()}
     * @throws NullPointerException 如果自身坦克或战场世界为 {@code null}
     */
    static Optional<Tank> findNearestEnemy(Tank self, GameWorld world) {
        Objects.requireNonNull(self, "自身坦克不能为空");
        Objects.requireNonNull(world, "战场世界不能为空");

        Tank nearest = null;
        double bestDistanceSquared = Double.POSITIVE_INFINITY;
        Vector2D selfPos = self.getPosition();

        for (Tank candidate : world.getTanks()) {
            if (candidate == null || !candidate.isActive() || candidate.getTeam() == self.getTeam()) {
                continue;
            }
            double dx = candidate.getPosition().getX() - selfPos.getX();
            double dy = candidate.getPosition().getY() - selfPos.getY();
            double distSq = dx * dx + dy * dy;
            if (distSq < bestDistanceSquared) {
                bestDistanceSquared = distSq;
                nearest = candidate;
            }
        }
        return Optional.ofNullable(nearest);
    }

    /**
     * 判断从起点到终点之间是否存在满足炮弹半径净空的清晰直线视野。
     * 与炮弹碰撞检测统一使用 {@link GameConfig#BULLET_RADIUS} 口径，避免贴墙误判可直射。
     *
     * @param map 当前战术地图，不能为空
     * @param from 起点逻辑坐标，不能为空
     * @param to 终点逻辑坐标，不能为空
     * @return 沿连线以炮弹半径检测无墙体遮挡返回 {@code true}，否则返回 {@code false}
     * @throws NullPointerException 如果地图、起点或终点为 {@code null}
     */
    static boolean hasClearLineOfSight(ArenaMap map, Vector2D from, Vector2D to) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(from, "起点坐标不能为空");
        Objects.requireNonNull(to, "终点坐标不能为空");

        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double distance = Math.hypot(dx, dy);
        if (distance <= LOS_STEP_PIXELS) {
            return !intersectsAnyWall(map, to.getX(), to.getY(), GameConfig.BULLET_RADIUS);
        }

        double stepX = (dx / distance) * LOS_STEP_PIXELS;
        double stepY = (dy / distance) * LOS_STEP_PIXELS;
        int steps = (int) Math.ceil(distance / LOS_STEP_PIXELS);
        double px = from.getX();
        double py = from.getY();
        for (int i = 1; i < steps; i++) {
            px += stepX;
            py += stepY;
            if (intersectsAnyWall(map, px, py, GameConfig.BULLET_RADIUS)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 计算从起点指向目标的最接近八方向枚举。
     *
     * @param from 起点坐标，不能为空
     * @param to 目标坐标，不能为空
     * @return 最接近的八方向枚举，重合时返回 {@link Direction#NONE}
     * @throws NullPointerException 如果起点或目标为空
     */
    static Direction directionToward(Vector2D from, Vector2D to) {
        Objects.requireNonNull(from, "起点坐标不能为空");
        Objects.requireNonNull(to, "目标坐标不能为空");
        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        if (dx * dx + dy * dy <= 1e-12) {
            return Direction.NONE;
        }
        return directionFromAngle(Math.atan2(dy, dx));
    }

    /**
     * 将任意弧度角量化到最接近的 8 方向枚举。
     *
     * @param angleRadians 方向角（弧度）
     * @return 最接近的八方向枚举
     */
    static Direction directionFromAngle(double angleRadians) {
        double normalized = angleRadians % (Math.PI * 2.0);
        if (normalized < 0.0) {
            normalized += Math.PI * 2.0;
        }
        int octant = (int) Math.round(normalized / (Math.PI / 4.0)) % CLOCKWISE_DIRECTIONS.length;
        return CLOCKWISE_DIRECTIONS[octant];
    }

    /**
     * 判断坦克沿给定方向探测一段距离时是否会与附近 3×3 网格墙体碰撞。
     *
     * @param map 当前战术地图，不能为空
     * @param from 坦克当前中心坐标，不能为空
     * @param direction 待检测移动方向，不能为空
     * @param probeDistance 前向探测距离（像素）
     * @return 前方被墙体阻挡返回 {@code true}
     * @throws NullPointerException 如果地图、坐标或方向为空
     */
    static boolean isDirectionBlocked(ArenaMap map, Vector2D from, Direction direction, double probeDistance) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(from, "起点坐标不能为空");
        Objects.requireNonNull(direction, "移动方向不能为空");
        if (!direction.isMoving()) {
            return false;
        }
        double futureX = from.getX() + direction.getUnitX() * probeDistance;
        double futureY = from.getY() + direction.getUnitY() * probeDistance;
        double checkRadius = GameConfig.TANK_RADIUS + 2.0;
        return intersectsAnyWall(map, futureX, futureY, checkRadius);
    }

    /**
     * 基于 24×15 网格轻量 BFS 计算前往目标的下一无障碍路点，并输出可通行的八方向。
     * 相比无记忆局部偏转，网格 BFS 可彻底消除柱体/掩体两侧的两帧往返振荡。
     *
     * @param map 当前战术地图，不能为空
     * @param from 自身当前坐标，不能为空
     * @param target 最终目标坐标，不能为空
     * @param probeDistance 前向障碍探测距离（像素）
     * @return 前往下一路点的可通行八方向枚举，四周完全封死时返回 {@link Direction#NONE}
     * @throws NullPointerException 如果地图、自身坐标或目标坐标为空
     */
    static Direction choosePathDirection(ArenaMap map, Vector2D from, Vector2D target, double probeDistance) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(from, "自身坐标不能为空");
        Objects.requireNonNull(target, "目标坐标不能为空");

        // 若直线可达且目标近在眼前，直接朝目标机动；否则先经网格 BFS 绕过掩体。
        Vector2D waypoint = findNextBfsWaypoint(map, from, target);
        return chooseNavigableDirection(map, from, waypoint, probeDistance);
    }

    /**
     * 选择朝向给定局部目标且前方无墙体阻挡的最佳八方向（遇墙角时按 45° 递增偏转）。
     *
     * @param map 当前战术地图，不能为空
     * @param from 自身坐标，不能为空
     * @param target 局部路点坐标，不能为空
     * @param probeDistance 前向探测距离（像素）
     * @return 可通行的八方向枚举，四周均被堵死时返回 {@link Direction#NONE}
     * @throws NullPointerException 如果地图、自身坐标或路点为空
     */
    static Direction chooseNavigableDirection(ArenaMap map, Vector2D from, Vector2D target, double probeDistance) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(from, "自身坐标不能为空");
        Objects.requireNonNull(target, "目标坐标不能为空");

        Direction ideal = directionToward(from, target);
        if (!ideal.isMoving()) {
            return Direction.NONE;
        }
        int baseIndex = indexOfDirection(ideal);
        for (int offset : DEFLECTION_OFFSETS) {
            int candidateIndex = Math.floorMod(baseIndex + offset, CLOCKWISE_DIRECTIONS.length);
            Direction candidate = CLOCKWISE_DIRECTIONS[candidateIndex];
            if (!isDirectionBlocked(map, from, candidate, probeDistance)) {
                return candidate;
            }
        }
        return Direction.NONE;
    }

    /**
     * 在 24×15 网格上执行四方向广度优先搜索，返回从起点格子前往终点格子的下一跳中心路点。
     *
     * @param map 战术地图
     * @param from 起点逻辑坐标
     * @param target 终点逻辑坐标
     * @return 下一跳网格中心坐标；若同格或不可达则返回原目标坐标
     */
    private static Vector2D findNextBfsWaypoint(ArenaMap map, Vector2D from, Vector2D target) {
        int cols = map.getColumns();
        int rows = map.getRows();
        int tileSize = map.getTileSize();

        int startCol = clampIndex((int) Math.floor(from.getX() / tileSize), cols);
        int startRow = clampIndex((int) Math.floor(from.getY() / tileSize), rows);
        int goalCol = clampIndex((int) Math.floor(target.getX() / tileSize), cols);
        int goalRow = clampIndex((int) Math.floor(target.getY() / tileSize), rows);

        if (startCol == goalCol && startRow == goalRow) {
            return target;
        }

        // 若目标落在墙体内（如临时切线偏移点），回退为距离目标最近的相邻非墙格作为 BFS 终点。
        if (map.isWallAtTile(goalCol, goalRow)) {
            int[] nearestOpen = findNearestOpenTile(map, goalCol, goalRow);
            if (nearestOpen == null) {
                return target;
            }
            goalCol = nearestOpen[0];
            goalRow = nearestOpen[1];
            if (startCol == goalCol && startRow == goalRow) {
                return ArenaMap.tileCenter(goalCol, goalRow, tileSize);
            }
        }

        int totalCells = cols * rows;
        int startIdx = startRow * cols + startCol;
        int goalIdx = goalRow * cols + goalCol;

        int[] queue = new int[totalCells];
        int[] parent = new int[totalCells];
        Arrays.fill(parent, -1);

        int head = 0;
        int tail = 0;
        queue[tail++] = startIdx;
        parent[startIdx] = startIdx;

        boolean found = false;
        while (head < tail) {
            int current = queue[head++];
            if (current == goalIdx) {
                found = true;
                break;
            }
            int curCol = current % cols;
            int curRow = current / cols;
            for (int d = 0; d < 4; d++) {
                int nextCol = curCol + BFS_COL_OFFSETS[d];
                int nextRow = curRow + BFS_ROW_OFFSETS[d];
                if (map.isWallAtTile(nextCol, nextRow)) {
                    continue;
                }
                int nextIdx = nextRow * cols + nextCol;
                if (parent[nextIdx] != -1) {
                    continue;
                }
                parent[nextIdx] = current;
                queue[tail++] = nextIdx;
            }
        }

        if (!found) {
            return target;
        }

        // 从终点回溯至起点后的第一步格子；若自身尚未完全居中且当前格中心与一步格构成直角，先平滑转向一步格中心。
        int stepIdx = goalIdx;
        while (parent[stepIdx] != startIdx && parent[stepIdx] != -1) {
            stepIdx = parent[stepIdx];
        }
        int nextCol = stepIdx % cols;
        int nextRow = stepIdx / cols;
        return ArenaMap.tileCenter(nextCol, nextRow, tileSize);
    }

    /**
     * 在给定网格坐标周围按曼哈顿半径查找最近的可通行非墙格。
     *
     * @param map 战术地图
     * @param originCol 原始列索引
     * @param originRow 原始行索引
     * @return {@code [col, row]} 二元数组，无可用格时返回 {@code null}
     */
    private static int[] findNearestOpenTile(ArenaMap map, int originCol, int originRow) {
        int maxRadius = Math.max(map.getColumns(), map.getRows());
        for (int radius = 1; radius <= maxRadius; radius++) {
            for (int dr = -radius; dr <= radius; dr++) {
                for (int dc = -radius; dc <= radius; dc++) {
                    if (Math.abs(dr) + Math.abs(dc) != radius) {
                        continue;
                    }
                    int col = originCol + dc;
                    int row = originRow + dr;
                    if (!map.isWallAtTile(col, row)) {
                        return new int[]{col, row};
                    }
                }
            }
        }
        return null;
    }

    /**
     * 将网格索引钳制在 {@code [0, limit - 1]} 范围内。
     *
     * @param index 原始索引
     * @param limit 上界（不含）
     * @return 合法索引
     */
    private static int clampIndex(int index, int limit) {
        return Math.max(0, Math.min(index, limit - 1));
    }

    /**
     * 计算两个角度之间的最小绝对夹角（范围 0 到 π）。
     *
     * @param angleA 角度 A（弧度）
     * @param angleB 角度 B（弧度）
     * @return 最小夹角绝对值（弧度）
     */
    static double smallestAngleDifference(double angleA, double angleB) {
        double diff = (angleA - angleB) % (Math.PI * 2.0);
        if (diff > Math.PI) {
            diff -= Math.PI * 2.0;
        } else if (diff < -Math.PI) {
            diff += Math.PI * 2.0;
        }
        return Math.abs(diff);
    }

    /**
     * 判断当前坦克炮塔朝向是否已基本对准期望瞄准角，避免背向目标首帧开火浪费冷却。
     *
     * @param self 当前坦克，不能为空
     * @param targetAngleRadians 期望瞄准角（弧度）
     * @param toleranceRadians 允许的最大角度误差（弧度）
     * @return 夹角在容差范围内时返回 {@code true}
     * @throws NullPointerException 如果坦克为 {@code null}
     */
    static boolean isTurretAligned(Tank self, double targetAngleRadians, double toleranceRadians) {
        Objects.requireNonNull(self, "自身坦克不能为空");
        return smallestAngleDifference(self.getTurretAngle(), targetAngleRadians) <= toleranceRadians;
    }

    /**
     * 困难 AI 专用：发射 90 束试探射线并基于精确首次接触点与法线模拟 1 次墙面镜像反弹，
     * 返回能命中掩体后目标且最接近目标中心的跳弹射击角。
     * <p>
     * 碰撞检测使用 3×3 网格邻域查询与二分首次接触点求精（保留步内剩余位移），
     * 命中判定半径统一为 {@code TANK_RADIUS + BULLET_RADIUS}（20px）。
     *
     * @param map 当前战术地图，不能为空
     * @param origin 发射起点坐标，不能为空
     * @param target 敌方目标坐标，不能为空
     * @return 若存在有效的一次反弹命中路径，返回最精准的发射角（弧度）；否则返回 {@link OptionalDouble#empty()}
     * @throws NullPointerException 如果地图、起点或目标为空
     */
    static OptionalDouble findOneBounceAimAngle(ArenaMap map, Vector2D origin, Vector2D target) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(origin, "起点坐标不能为空");
        Objects.requireNonNull(target, "目标坐标不能为空");

        double hitRadius = GameConfig.TANK_RADIUS + GameConfig.BULLET_RADIUS;
        double hitRadiusSquared = hitRadius * hitRadius;
        double bestMissDistanceSquared = Double.POSITIVE_INFINITY;
        double bestAngle = Double.NaN;

        for (int sample = 0; sample < RICOCHET_ANGLE_SAMPLES; sample++) {
            double candidateAngle = (Math.PI * 2.0 * sample) / RICOCHET_ANGLE_SAMPLES;
            double missDistSq = simulateOneBounceMinDistanceSquared(
                    map,
                    origin.getX(),
                    origin.getY(),
                    target.getX(),
                    target.getY(),
                    candidateAngle,
                    hitRadiusSquared
            );
            if (missDistSq <= hitRadiusSquared && missDistSq < bestMissDistanceSquared) {
                bestMissDistanceSquared = missDistSq;
                bestAngle = candidateAngle;
            }
        }
        return Double.isFinite(bestAngle) ? OptionalDouble.of(bestAngle) : OptionalDouble.empty();
    }

    /**
     * 模拟单束射线沿指定角度推进并在首次撞墙处二分求得精确接触点、反射法线与剩余位移，
     * 返回反射后弹道线段到目标中心的最小距离平方（未命中或发生二次撞墙前未命中返回正无穷）。
     *
     * @param map 战术地图
     * @param originX 起点横坐标
     * @param originY 起点纵坐标
     * @param targetX 目标横坐标
     * @param targetY 目标纵坐标
     * @param angleRadians 初始发射角（弧度）
     * @param hitRadiusSquared 判定命中的距离平方阈值
     * @return 反射段距离目标的最小距离平方；未发生有效一跳命中时返回 {@link Double#POSITIVE_INFINITY}
     */
    private static double simulateOneBounceMinDistanceSquared(
            ArenaMap map,
            double originX,
            double originY,
            double targetX,
            double targetY,
            double angleRadians,
            double hitRadiusSquared
    ) {
        double bulletRadius = GameConfig.BULLET_RADIUS;
        if (intersectsAnyWall(map, originX, originY, bulletRadius)) {
            return Double.POSITIVE_INFINITY;
        }

        double vx = Math.cos(angleRadians);
        double vy = Math.sin(angleRadians);
        double x = originX;
        double y = originY;
        boolean hasBounced = false;
        double traveled = 0.0;
        double bestDistSq = Double.POSITIVE_INFINITY;

        while (traveled < RICOCHET_MAX_DISTANCE) {
            double step = Math.min(RICOCHET_STEP_PIXELS, RICOCHET_MAX_DISTANCE - traveled);
            double nextX = x + vx * step;
            double nextY = y + vy * step;

            if (intersectsAnyWall(map, nextX, nextY, bulletRadius)) {
                if (hasBounced) {
                    // 仅预测 1 次反弹路径，第二次撞墙前先检查到接触点的末尾线段后结束。
                    double tHit = refineFirstContactRatio(map, x, y, nextX, nextY, bulletRadius);
                    double endX = x + (nextX - x) * tHit;
                    double endY = y + (nextY - y) * tHit;
                    double tailDistSq = distanceSquaredPointToSegment(x, y, endX, endY, targetX, targetY);
                    if (tailDistSq < bestDistSq) {
                        bestDistSq = tailDistSq;
                    }
                    break;
                }

                // 二分定位精确首次接触比例 tLow（未碰撞）与 tHigh（刚碰撞），误差小于 0.001 像素。
                double tLow = 0.0;
                double tHigh = 1.0;
                for (int iter = 0; iter < CONTACT_BINARY_SEARCH_STEPS; iter++) {
                    double mid = 0.5 * (tLow + tHigh);
                    double mx = x + (nextX - x) * mid;
                    double my = y + (nextY - y) * mid;
                    if (intersectsAnyWall(map, mx, my, bulletRadius)) {
                        tHigh = mid;
                    } else {
                        tLow = mid;
                    }
                }

                double contactX = x + (nextX - x) * tLow;
                double contactY = y + (nextY - y) * tLow;
                double probeHitX = x + (nextX - x) * tHigh;
                double probeHitY = y + (nextY - y) * tHigh;

                int reflectionAxis = resolveWallReflectionAxis(map, contactX, contactY, probeHitX, probeHitY);
                if (reflectionAxis == 0) {
                    // 撞到模糊墙角时反射方向不可靠，放弃该候选角。
                    return Double.POSITIVE_INFINITY;
                }
                if (reflectionAxis == 1) {
                    vx = -vx;
                } else {
                    vy = -vy;
                }

                // 保留本步剩余位移，从精确接触点沿反射方向继续推进，避免丢失位移造成落点偏移。
                double remaining = step * (1.0 - tLow);
                double afterX = contactX + vx * remaining;
                double afterY = contactY + vy * remaining;
                traveled += step;
                hasBounced = true;

                if (intersectsAnyWall(map, afterX, afterY, bulletRadius)) {
                    // 反弹后立即撞击紧邻的第二面墙（如内拐角），放弃该路径。
                    return Double.POSITIVE_INFINITY;
                }

                double segDistSq = distanceSquaredPointToSegment(contactX, contactY, afterX, afterY, targetX, targetY);
                if (segDistSq < bestDistSq) {
                    bestDistSq = segDistSq;
                }
                x = afterX;
                y = afterY;
                continue;
            }

            if (hasBounced) {
                double segDistSq = distanceSquaredPointToSegment(x, y, nextX, nextY, targetX, targetY);
                if (segDistSq < bestDistSq) {
                    bestDistSq = segDistSq;
                }
                if (bestDistSq <= hitRadiusSquared) {
                    // 已确认穿过命中圆后可继续看是否能找到更近点，但当前射线已经命中。
                    return bestDistSq;
                }
            }

            x = nextX;
            y = nextY;
            traveled += step;
        }
        return bestDistSq;
    }

    /**
     * 使用二分查找定位线段上首次触碰墙体的比例（用于二跳前截断末尾检测段）。
     *
     * @param map 战术地图
     * @param x0 起点横坐标
     * @param y0 起点纵坐标
     * @param x1 终点横坐标
     * @param y1 终点纵坐标
     * @param radius 检测半径
     * @return 首次接触前夕的比例 {@code [0, 1]}
     */
    private static double refineFirstContactRatio(
            ArenaMap map,
            double x0,
            double y0,
            double x1,
            double y1,
            double radius
    ) {
        double low = 0.0;
        double high = 1.0;
        for (int iter = 0; iter < CONTACT_BINARY_SEARCH_STEPS; iter++) {
            double mid = 0.5 * (low + high);
            double mx = x0 + (x1 - x0) * mid;
            double my = y0 + (y1 - y0) * mid;
            if (intersectsAnyWall(map, mx, my, radius)) {
                high = mid;
            } else {
                low = mid;
            }
        }
        return low;
    }

    /**
     * 在接触点的 3×3 网格邻域内查找实际碰撞墙面并返回反射轴：
     * {@code 1} 表示撞击竖墙（翻转 vx），{@code 2} 表示撞击横墙（翻转 vy），{@code 0} 表示墙角模糊。
     *
     * @param map 战术地图
     * @param contactX 接触前瞬间圆心横坐标
     * @param contactY 接触前瞬间圆心纵坐标
     * @param probeHitX 刚侵入墙体的圆心横坐标
     * @param probeHitY 刚侵入墙体的圆心纵坐标
     * @return 反射轴编码（1=竖墙翻转vx，2=横墙翻转vy，0=不可靠墙角）
     */
    private static int resolveWallReflectionAxis(
            ArenaMap map,
            double contactX,
            double contactY,
            double probeHitX,
            double probeHitY
    ) {
        int tileSize = map.getTileSize();
        int centerCol = (int) Math.floor(probeHitX / tileSize);
        int centerRow = (int) Math.floor(probeHitY / tileSize);

        double bestDistSq = Double.POSITIVE_INFINITY;
        double bestAbsNx = 0.0;
        double bestAbsNy = 0.0;

        for (int row = centerRow - 1; row <= centerRow + 1; row++) {
            for (int col = centerCol - 1; col <= centerCol + 1; col++) {
                if (!map.isWallAtTile(col, row)) {
                    continue;
                }
                double minX = col * (double) tileSize;
                double minY = row * (double) tileSize;
                double maxX = minX + tileSize;
                double maxY = minY + tileSize;

                double closestHitX = Math.max(minX, Math.min(probeHitX, maxX));
                double closestHitY = Math.max(minY, Math.min(probeHitY, maxY));
                double hdx = probeHitX - closestHitX;
                double hdy = probeHitY - closestHitY;
                double distSq = hdx * hdx + hdy * hdy;

                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    double closestContactX = Math.max(minX, Math.min(contactX, maxX));
                    double closestContactY = Math.max(minY, Math.min(contactY, maxY));
                    bestAbsNx = Math.abs(contactX - closestContactX);
                    bestAbsNy = Math.abs(contactY - closestContactY);
                }
            }
        }

        if (!Double.isFinite(bestDistSq)) {
            return 0;
        }
        if (Math.abs(bestAbsNx - bestAbsNy) < CORNER_NORMAL_AMBIGUITY_EPSILON) {
            return 0;
        }
        return bestAbsNx > bestAbsNy ? 1 : 2;
    }

    /**
     * 使用 3×3 网格邻域判定给定圆（零临时对象分配）是否与地图任意墙体相交或相切。
     *
     * @param map 战术地图
     * @param cx 圆心横坐标
     * @param cy 圆心纵坐标
     * @param radius 圆半径
     * @return 与任一墙体相交或相切返回 {@code true}
     */
    static boolean intersectsAnyWall(ArenaMap map, double cx, double cy, double radius) {
        int tileSize = map.getTileSize();
        int centerCol = (int) Math.floor(cx / tileSize);
        int centerRow = (int) Math.floor(cy / tileSize);
        double radiusSquared = radius * radius;

        for (int row = centerRow - 1; row <= centerRow + 1; row++) {
            for (int col = centerCol - 1; col <= centerCol + 1; col++) {
                if (!map.isWallAtTile(col, row)) {
                    continue;
                }
                double minX = col * (double) tileSize;
                double minY = row * (double) tileSize;
                double maxX = minX + tileSize;
                double maxY = minY + tileSize;

                double closestX = Math.max(minX, Math.min(cx, maxX));
                double closestY = Math.max(minY, Math.min(cy, maxY));
                double dx = cx - closestX;
                double dy = cy - closestY;
                if (dx * dx + dy * dy <= radiusSquared) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 计算点 {@code (px, py)} 到线段 {@code (ax, ay) -> (bx, by)} 的最短距离平方。
     *
     * @param ax 线段起点横坐标
     * @param ay 线段起点纵坐标
     * @param bx 线段终点横坐标
     * @param by 线段终点纵坐标
     * @param px 目标点横坐标
     * @param py 目标点纵坐标
     * @return 最短距离的平方
     */
    private static double distanceSquaredPointToSegment(
            double ax,
            double ay,
            double bx,
            double by,
            double px,
            double py
    ) {
        double abx = bx - ax;
        double aby = by - ay;
        double abLenSq = abx * abx + aby * aby;
        if (abLenSq <= 1e-12) {
            double dx = px - ax;
            double dy = py - ay;
            return dx * dx + dy * dy;
        }
        double t = ((px - ax) * abx + (py - ay) * aby) / abLenSq;
        t = Math.max(0.0, Math.min(1.0, t));
        double projX = ax + abx * t;
        double projY = ay + aby * t;
        double dx = px - projX;
        double dy = py - projY;
        return dx * dx + dy * dy;
    }

    /**
     * 获取非静止八方向在顺时针数组中的索引位置。
     *
     * @param direction 目标方向
     * @return 数组索引，未找到时返回 0
     */
    private static int indexOfDirection(Direction direction) {
        for (int i = 0; i < CLOCKWISE_DIRECTIONS.length; i++) {
            if (CLOCKWISE_DIRECTIONS[i] == direction) {
                return i;
            }
        }
        return 0;
    }

    /**
     * 返回包含全部 8 个非静止方向的数组副本，供简单 AI 随机游走选向使用。
     *
     * @return 八方向数组
     */
    static Direction[] allMovingDirections() {
        return CLOCKWISE_DIRECTIONS.clone();
    }
}
