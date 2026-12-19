package com.tankarena.ai;

import com.tankarena.config.Direction;
import com.tankarena.config.GameConfig;
import com.tankarena.engine.CollisionResolver;
import com.tankarena.engine.GameWorld;
import com.tankarena.map.ArenaMap;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;
import com.tankarena.model.Tank;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * 人机 AI 战术几何、网格寻路与射线跳弹辅助工具类。
 * 集中封装最近敌方检索、统一炮弹半径口径的直线视野（LOS）判定、基于 24×15 网格的轻量 BFS 寻路
 * 以及按实弹物理子步模拟、用网格筛选墙体接触的一次反弹预判。
 */
final class AiTactics {

    /** 按顺时针排列的八个候选方向，用于角度量化、导航选向和随机游走。 */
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

    /** 网格 BFS 四方向偏移（右、下、左、上），保证路点不斜切墙角。 */
    private static final int[] BFS_COL_OFFSETS = {1, 0, -1, 0};

    /** 网格 BFS 四方向纵轴偏移（右、下、左、上）。 */
    private static final int[] BFS_ROW_OFFSETS = {0, 1, 0, -1};

    /** 直线视野（LOS）采样步进距离（像素）。 */
    private static final double LOS_STEP_PIXELS = 4.0;

    /** 正常对局中炮弹单个物理子步的时长（秒）。 */
    private static final double BULLET_SUB_STEP_SECONDS = GameConfig.FIXED_TIME_STEP / GameConfig.BULLET_SUB_STEPS;

    /** 炮弹寿命内允许推进的物理子步数。 */
    private static final int BULLET_LIFETIME_SUB_STEPS =
            (int) Math.ceil(GameConfig.BULLET_MAX_LIFETIME_SECONDS / GameConfig.FIXED_TIME_STEP)
                    * GameConfig.BULLET_SUB_STEPS;

    /** 炮弹与坦克的碰撞半径之和。 */
    private static final double TANK_HIT_RADIUS = GameConfig.TANK_RADIUS + GameConfig.BULLET_RADIUS;

    /** 炮弹与坦克的碰撞距离阈值平方。 */
    private static final double TANK_HIT_RADIUS_SQUARED = TANK_HIT_RADIUS * TANK_HIT_RADIUS;

    /** 跳弹试探候选角度数量（每 4 度扫描一束射线）。 */
    private static final int RICOCHET_ANGLE_SAMPLES = 90;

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
     * 判断坦克沿给定方向移动一段距离时，沿途采样点是否会与附近 3×3 网格墙体发生碰撞。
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
        return !isSegmentClearForCircle(map, from, direction, probeDistance, GameConfig.TANK_RADIUS);
    }

    /**
     * 判断从起点沿某方向移动 {@code distance} 像素的路径上，指定半径的圆是否全程不碰墙。
     * 通过分段采样防止仅查终点时漏判墙角擦碰导致穿墙。
     *
     * @param map 战术地图
     * @param from 起点坐标
     * @param direction 移动方向
     * @param distance 检测距离（像素）
     * @param radius 圆形检测半径（像素）
     * @return 全程不碰墙返回 {@code true}
     */
    private static boolean isSegmentClearForCircle(
            ArenaMap map,
            Vector2D from,
            Direction direction,
            double distance,
            double radius
    ) {
        if (!direction.isMoving() || distance <= 0.0) {
            return true;
        }
        int samples = Math.max(2, (int) Math.ceil(distance / 3.0));
        double step = distance / samples;
        double ux = direction.getUnitX();
        double uy = direction.getUnitY();
        for (int i = 1; i <= samples; i++) {
            double sampleX = from.getX() + ux * (step * i);
            double sampleY = from.getY() + uy * (step * i);
            if (intersectsAnyWall(map, sampleX, sampleY, radius)) {
                return false;
            }
        }
        return true;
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

        Vector2D waypoint = findNextBfsWaypoint(map, from, target);
        return chooseNavigableDirection(map, from, waypoint, probeDistance);
    }

    /**
     * 在 24×15 网格上校验起点能否通过四方向 BFS 到达目标点所在的可通行格子。
     *
     * @param map 当前战术地图，不能为空
     * @param from 起点逻辑坐标，不能为空
     * @param target 目标逻辑坐标，不能为空
     * @return 网格连通且目标不在墙内时返回 {@code true}
     * @throws NullPointerException 如果任一参数为 {@code null}
     */
    static boolean isReachable(ArenaMap map, Vector2D from, Vector2D target) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(from, "起点坐标不能为空");
        Objects.requireNonNull(target, "目标坐标不能为空");

        int cols = map.getColumns();
        int rows = map.getRows();
        int tileSize = map.getTileSize();
        int startCol = clampIndex((int) Math.floor(from.getX() / tileSize), cols);
        int startRow = clampIndex((int) Math.floor(from.getY() / tileSize), rows);
        int goalCol = clampIndex((int) Math.floor(target.getX() / tileSize), cols);
        int goalRow = clampIndex((int) Math.floor(target.getY() / tileSize), rows);

        if (map.isWallAtTile(goalCol, goalRow)) {
            return false;
        }
        if (startCol == goalCol && startRow == goalRow) {
            return true;
        }

        int totalCells = cols * rows;
        int startIdx = startRow * cols + startCol;
        int goalIdx = goalRow * cols + goalCol;
        int[] queue = new int[totalCells];
        boolean[] visited = new boolean[totalCells];
        int head = 0;
        int tail = 0;
        queue[tail++] = startIdx;
        visited[startIdx] = true;

        while (head < tail) {
            int current = queue[head++];
            if (current == goalIdx) {
                return true;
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
                if (!visited[nextIdx]) {
                    visited[nextIdx] = true;
                    queue[tail++] = nextIdx;
                }
            }
        }
        return false;
    }

    /**
     * 在真实半径 {@link GameConfig#TANK_RADIUS} 合法的八方向中，选择移动后最接近路点的方向。
     * 将 {@code TANK_RADIUS + 2px} 安全余量与长距离探测作为软优先层级而非硬拒绝条件，
     * 既防止穿角侵入，也避免单格窄通道误判封死，并消除固定偏转顺序引起的局部两帧振荡。
     *
     * @param map 当前战术地图，不能为空
     * @param from 自身坐标，不能为空
     * @param target 局部路点坐标，不能为空
     * @param probeDistance 前向探测距离（像素）
     * @return 最优可通行八方向枚举，四周均无法迈出合法一步时返回 {@link Direction#NONE}
     * @throws NullPointerException 如果地图、自身坐标或路点为空
     */
    static Direction chooseNavigableDirection(ArenaMap map, Vector2D from, Vector2D target, double probeDistance) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(from, "自身坐标不能为空");
        Objects.requireNonNull(target, "目标坐标不能为空");

        if (from.distanceTo(target) < 1e-6) {
            return Direction.NONE;
        }

        double stepDistance = Math.min(
                Math.max(1.0, probeDistance),
                Math.max(3.5, GameConfig.TANK_MOVE_SPEED * GameConfig.FIXED_TIME_STEP * 1.5)
        );
        double realRadius = GameConfig.TANK_RADIUS;
        double softRadius = GameConfig.TANK_RADIUS + 2.0;

        Direction bestDirection = Direction.NONE;
        double bestScore = Double.POSITIVE_INFINITY;

        for (Direction candidate : CLOCKWISE_DIRECTIONS) {
            // 硬约束：单步位移全程满足真实 15px 碰撞半径不碰墙，杜绝穿角侵入。
            if (!isSegmentClearForCircle(map, from, candidate, stepDistance, realRadius)) {
                continue;
            }
            double nextX = from.getX() + candidate.getUnitX() * stepDistance;
            double nextY = from.getY() + candidate.getUnitY() * stepDistance;
            double distToTarget = Math.hypot(target.getX() - nextX, target.getY() - nextY);

            // 17px 安全余量与长距前瞻仅作为温和软惩罚，既鼓励居中远离墙角，又绝不迫使坦克背离路点来回振荡。
            double penalty = 0.0;
            if (!isSegmentClearForCircle(map, from, candidate, probeDistance, softRadius)) {
                penalty = isSegmentClearForCircle(map, from, candidate, probeDistance, realRadius) ? 1.2 : 2.8;
            }
            double score = distToTarget + penalty;
            if (score < bestScore) {
                bestScore = score;
                bestDirection = candidate;
            }
        }
        return bestDirection;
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
     * 扫描 90 个发射角，选出一次反弹后最接近目标中心且能命中的角度。
     * 发射起点、墙体反射和命中顺序按固定帧物理子步模拟。
     *
     * @param map 当前战术地图，不能为空
     * @param origin 发射坦克中心坐标，不能为空
     * @param target 敌方坦克中心坐标，不能为空
     * @return 命中角（弧度），无解时返回 {@link OptionalDouble#empty()}
     * @throws NullPointerException 如果地图、起点或目标为空
     */
    static OptionalDouble findOneBounceAimAngle(ArenaMap map, Vector2D origin, Vector2D target) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(origin, "起点坐标不能为空");
        Objects.requireNonNull(target, "目标坐标不能为空");

        boolean gridAlignedWalls = hasGridAlignedWalls(map);
        double bestMissDistanceSquared = Double.POSITIVE_INFINITY;
        double bestAngle = Double.NaN;

        for (int sample = 0; sample < RICOCHET_ANGLE_SAMPLES; sample++) {
            double candidateAngle = (Math.PI * 2.0 * sample) / RICOCHET_ANGLE_SAMPLES;
            double missDistanceSquared = simulateOneBounceMinDistanceSquared(
                    map, gridAlignedWalls, origin, target, candidateAngle);
            if (missDistanceSquared <= TANK_HIT_RADIUS_SQUARED && missDistanceSquared < bestMissDistanceSquared) {
                bestMissDistanceSquared = missDistanceSquared;
                bestAngle = candidateAngle;
            }
        }
        return Double.isFinite(bestAngle) ? OptionalDouble.of(bestAngle) : OptionalDouble.empty();
    }

    /**
     * 以当前双方坐标重新模拟缓存角，确认炮弹能在一次反弹后命中。
     *
     * @param map 战术地图，不能为空
     * @param origin 发射坦克中心坐标，不能为空
     * @param target 敌方坦克中心坐标，不能为空
     * @param aimAngle 待复核瞄准角（弧度）
     * @return 一次反弹后命中目标返回 {@code true}
     * @throws NullPointerException 如果地图、起点或目标为空
     */
    static boolean isOneBounceAngleHittingTarget(ArenaMap map, Vector2D origin, Vector2D target, double aimAngle) {
        Objects.requireNonNull(map, "战术地图不能为空");
        Objects.requireNonNull(origin, "发射起点不能为空");
        Objects.requireNonNull(target, "目标坐标不能为空");
        return Double.isFinite(aimAngle) && simulateOneBounceMinDistanceSquared(
                map, hasGridAlignedWalls(map), origin, target, aimAngle) <= TANK_HIT_RADIUS_SQUARED;
    }

    /**
     * 从安全炮口推进炮弹子步，到二次反弹或寿命结束为止，以离散命中点给候选角评分。
     * 开启自伤时，排除在命中敌方之前先击中射手的弹道。
     *
     * @param map 战术地图
     * @param gridAlignedWalls 墙体能否用网格进行宽相位筛选
     * @param origin 发射坦克中心坐标
     * @param target 敌方坦克中心坐标
     * @param angleRadians 发射角（弧度）
     * @return 一次反弹后子步落点到目标中心的最小距离平方，无有效反弹或先命中射手时返回正无穷
     */
    private static double simulateOneBounceMinDistanceSquared(
            ArenaMap map, boolean gridAlignedWalls, Vector2D origin, Vector2D target, double angleRadians
    ) {
        // Tank 会将炮塔角归一化到 (-π, π]，确保炮口与子步方向采用相同的三角函数输入。
        double wrapped = (angleRadians + Math.PI) % (Math.PI * 2.0);
        double turretAngle = (wrapped <= 0.0 ? wrapped + Math.PI * 2.0 : wrapped) - Math.PI;
        Vector2D direction = Vector2D.fromAngle(turretAngle);
        List<RectBounds> walls = map.getWallBounds();
        Vector2D spawn = origin.add(direction.scale(Tank.MUZZLE_OFFSET_PIXELS));
        if (!gridAlignedWalls || mightTouchGridWall(map, spawn.getX(), spawn.getY())) {
            spawn = CollisionResolver.pushOutOfWalls(spawn, GameConfig.BULLET_RADIUS, walls);
            if (CollisionResolver.collidesWithAnyWall(spawn, GameConfig.BULLET_RADIUS, walls)) {
                return Double.POSITIVE_INFINITY;
            }
        }

        double velocityX = direction.getX() * GameConfig.BULLET_SPEED;
        double velocityY = direction.getY() * GameConfig.BULLET_SPEED;
        double stepX = velocityX * BULLET_SUB_STEP_SECONDS;
        double stepY = velocityY * BULLET_SUB_STEP_SECONDS;
        double x = spawn.getX();
        double y = spawn.getY();
        boolean hasBounced = false;
        boolean selfDamageEnabled = GameConfig.isSelfDamageEnabled();
        double bestDistanceSquared = Double.POSITIVE_INFINITY;

        for (int subStep = 0; subStep < BULLET_LIFETIME_SUB_STEPS; subStep++) {
            x += stepX;
            y += stepY;

            if (!gridAlignedWalls || mightTouchGridWall(map, x, y)) {
                // 与 PhysicsEngine 一样在子步落点汇总接触，用最深的入射面作主法线。
                Vector2D position = Vector2D.of(x, y);
                Vector2D corrected = position;
                Vector2D primaryNormal = null;
                double deepestPush = -1.0;
                boolean overlapping = false;
                boolean hitsVerticalFace = false;
                boolean hitsHorizontalFace = false;
                for (RectBounds wall : walls) {
                    if (!wall.intersectsCircle(position, GameConfig.BULLET_RADIUS)) {
                        continue;
                    }
                    overlapping = true;
                    Vector2D normal = CollisionResolver.collisionNormal(position, wall);
                    if (velocityX * normal.getX() + velocityY * normal.getY() >= 0.0) {
                        continue;
                    }
                    hitsVerticalFace |= normal.getY() == 0.0;
                    hitsHorizontalFace |= normal.getX() == 0.0;
                    Vector2D candidate = CollisionResolver.depenetrate(position, GameConfig.BULLET_RADIUS, wall);
                    double push = position.distanceTo(candidate);
                    if (push > deepestPush) {
                        deepestPush = push;
                        primaryNormal = normal;
                        corrected = candidate;
                    }
                }
                if (overlapping) {
                    Vector2D safe = CollisionResolver.pushOutOfWalls(corrected, GameConfig.BULLET_RADIUS, walls);
                    if (CollisionResolver.collidesWithAnyWall(safe, GameConfig.BULLET_RADIUS, walls)) {
                        break;
                    }
                    x = safe.getX();
                    y = safe.getY();
                }
                if (primaryNormal != null) {
                    if (hasBounced) {
                        break;
                    }
                    double absX = Math.abs(primaryNormal.getX());
                    double absY = Math.abs(primaryNormal.getY());
                    boolean corner = (hitsVerticalFace && hitsHorizontalFace) || absX == absY;
                    if (corner || absX > absY) {
                        velocityX = -velocityX;
                        stepX = -stepX;
                    }
                    if (corner || absY > absX) {
                        velocityY = -velocityY;
                        stepY = -stepY;
                    }
                    hasBounced = true;
                }
            }

            // 先前已命中敌方的炮弹会被销毁，之后的子步只用于计算瞄准评分。
            if (hasBounced && selfDamageEnabled && bestDistanceSquared > TANK_HIT_RADIUS_SQUARED) {
                double shooterDx = x - origin.getX();
                double shooterDy = y - origin.getY();
                if (shooterDx * shooterDx + shooterDy * shooterDy <= TANK_HIT_RADIUS_SQUARED) {
                    return Double.POSITIVE_INFINITY;
                }
            }

            double dx = x - target.getX();
            double dy = y - target.getY();
            double distanceSquared = dx * dx + dy * dy;
            if (hasBounced) {
                bestDistanceSquared = Math.min(bestDistanceSquared, distanceSquared);
            } else if (distanceSquared <= TANK_HIT_RADIUS_SQUARED) {
                // 先直击目标会销毁炮弹，后续不再有一次反弹命中。
                break;
            }
        }
        return bestDistanceSquared;
    }

    /**
     * 检查实际墙体边界是否都对应完整的墙体网格，确保用网格加速时不会漏掉自定义边界。
     *
     * @param map 战术地图
     * @return 所有墙体边界均与网格匹配时返回 {@code true}
     */
    private static boolean hasGridAlignedWalls(ArenaMap map) {
        int tileSize = map.getTileSize();
        for (RectBounds wall : map.getWallBounds()) {
            int col = (int) Math.floor(wall.getMinX() / tileSize);
            int row = (int) Math.floor(wall.getMinY() / tileSize);
            if (!map.isWallAtTile(col, row)
                    || wall.getMinX() != (double) col * tileSize || wall.getMaxX() != (col + 1.0) * tileSize
                    || wall.getMinY() != (double) row * tileSize || wall.getMaxY() != (row + 1.0) * tileSize) {
                return false;
            }
        }
        return true;
    }

    /**
     * 检查炮弹外接方框覆盖的网格中是否有墙，以跳过空地子步的逐墙检测。
     *
     * @param map 战术地图
     * @param x 炮弹中心横坐标
     * @param y 炮弹中心纵坐标
     * @return 外接方框可能触及墙体时返回 {@code true}
     */
    private static boolean mightTouchGridWall(ArenaMap map, double x, double y) {
        double radius = GameConfig.BULLET_RADIUS;
        int tileSize = map.getTileSize();
        // 左边与上边恰好相切时，也要检查边界另一侧的格子。
        int minCol = (int) Math.ceil((x - radius) / tileSize) - 1;
        int maxCol = (int) Math.floor((x + radius) / tileSize);
        int minRow = (int) Math.ceil((y - radius) / tileSize) - 1;
        int maxRow = (int) Math.floor((y + radius) / tileSize);
        for (int row = minRow; row <= maxRow; row++) {
            for (int col = minCol; col <= maxCol; col++) {
                if (map.isWallAtTile(col, row)) {
                    return true;
                }
            }
        }
        return false;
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
     * 返回包含全部 8 个非静止方向的数组副本，供简单 AI 随机游走选向使用。
     *
     * @return 八方向数组
     */
    static Direction[] allMovingDirections() {
        return CLOCKWISE_DIRECTIONS.clone();
    }
}
