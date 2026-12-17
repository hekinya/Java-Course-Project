package com.tankarena.match;

import com.tankarena.config.GameConfig;
import com.tankarena.config.PowerUpType;
import com.tankarena.map.ArenaMap;
import com.tankarena.math.Vector2D;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;

/**
 * 战场道具定时刷新调度器。
 * 按固定间隔从 {@link ArenaMap#getEffectivePowerUpSpawns()} 中挑选未被坦克或现有道具占据的安全位置，
 * 随机生成护盾、加速或散射道具的刷新请求。
 */
public final class PowerUpSpawner {

    /** 刷新点与现有实体之间需保持的最小安全净距（像素）。 */
    private static final double MIN_CLEARANCE_DISTANCE = GameConfig.TILE_SIZE * 0.9;

    /** 当前对局使用的战术地图。 */
    private final ArenaMap map;

    /** 两次道具刷新之间的冷却间隔（秒）。 */
    private final double spawnIntervalSeconds;

    /** 战场上允许同时存在的最大道具数量。 */
    private final int maxActivePowerUps;

    /** 随机数生成器（支持单元测试注入固定种子以实现确定性验证）。 */
    private final Random random;

    /** 距离上一次成功刷新已累积的时间（秒）。 */
    private double elapsedSeconds;

    /**
     * 使用默认随机源创建道具刷新调度器。
     *
     * @param map 当前战场地图，不能为空
     * @param spawnIntervalSeconds 刷新间隔（秒），必须为正有限数值
     * @param maxActivePowerUps 场上同时存在道具上限，不能为负数
     * @throws NullPointerException 如果地图为 {@code null}
     * @throws IllegalArgumentException 如果刷新间隔不大于零、非有限或道具上限为负数
     */
    public PowerUpSpawner(ArenaMap map, double spawnIntervalSeconds, int maxActivePowerUps) {
        this(map, spawnIntervalSeconds, maxActivePowerUps, new Random());
    }

    /**
     * 使用指定随机源创建道具刷新调度器，便于单元测试验证确定性刷新逻辑。
     *
     * @param map 当前战场地图，不能为空
     * @param spawnIntervalSeconds 刷新间隔（秒），必须为正有限数值
     * @param maxActivePowerUps 场上同时存在道具上限，不能为负数
     * @param random 随机数生成器，不能为空
     * @throws NullPointerException 如果地图或随机源为 {@code null}
     * @throws IllegalArgumentException 如果刷新间隔不大于零或道具上限为负数
     */
    public PowerUpSpawner(ArenaMap map, double spawnIntervalSeconds, int maxActivePowerUps, Random random) {
        this.map = Objects.requireNonNull(map, "战场地图不能为空");
        this.random = Objects.requireNonNull(random, "随机数生成器不能为空");
        if (!Double.isFinite(spawnIntervalSeconds) || spawnIntervalSeconds <= 0.0) {
            throw new IllegalArgumentException("道具刷新间隔必须为正有限数值");
        }
        if (maxActivePowerUps < 0) {
            throw new IllegalArgumentException("场上道具上限不能为负数");
        }
        this.spawnIntervalSeconds = spawnIntervalSeconds;
        this.maxActivePowerUps = maxActivePowerUps;
        this.elapsedSeconds = 0.0;
    }

    /**
     * 推进一帧道具刷新计时，满足冷却条件且存在可用空位时返回一条刷新请求。
     *
     * @param deltaSeconds 本帧时间步长（秒），必须为非负有限数值
     * @param currentActivePowerUps 当前场上尚未被拾取的道具数量，不能为负数
     * @param occupiedPositions 当前已被坦克或已有道具占据的坐标集合，不能为空
     * @return 若本帧触发刷新则返回包含类型与坐标的 {@link PowerUpSpawnRequest}，否则返回 {@link Optional#empty()}
     * @throws NullPointerException 如果占据坐标集合为 {@code null}
     * @throws IllegalArgumentException 如果时间步长或当前道具数量非法
     */
    public Optional<PowerUpSpawnRequest> update(
            double deltaSeconds,
            int currentActivePowerUps,
            Collection<Vector2D> occupiedPositions
    ) {
        Objects.requireNonNull(occupiedPositions, "占据坐标集合不能为空");
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间步长必须为非负有限数值");
        }
        if (currentActivePowerUps < 0) {
            throw new IllegalArgumentException("当前场上道具数量不能为负数");
        }

        // 场上道具数量达到上限时暂停计时，避免玩家刚捡完就瞬间连续刷出。
        if (currentActivePowerUps >= maxActivePowerUps) {
            return Optional.empty();
        }

        elapsedSeconds += deltaSeconds;
        if (elapsedSeconds < spawnIntervalSeconds) {
            return Optional.empty();
        }

        List<Vector2D> freeCandidates = findFreeCandidates(occupiedPositions);
        if (freeCandidates.isEmpty()) {
            // 若所有候选点暂时都被占据，保持就绪状态待下一帧重试。
            elapsedSeconds = spawnIntervalSeconds;
            return Optional.empty();
        }

        Vector2D chosenPosition = freeCandidates.get(random.nextInt(freeCandidates.size()));
        PowerUpType[] allTypes = PowerUpType.values();
        PowerUpType chosenType = allTypes[random.nextInt(allTypes.length)];
        elapsedSeconds = 0.0;
        return Optional.of(new PowerUpSpawnRequest(chosenType, chosenPosition));
    }

    /**
     * 重置刷新计时器（适用于新回合开始时）。
     */
    public void reset() {
        elapsedSeconds = 0.0;
    }

    /**
     * 获取距离下一次尝试刷新的剩余冷却时间（秒）。
     *
     * @return 剩余冷却秒数（最小为 0.0）
     */
    public double getRemainingCooldownSeconds() {
        return Math.max(0.0, spawnIntervalSeconds - elapsedSeconds);
    }

    /**
     * 从地图候选刷新点中筛选与所有已占据位置保持安全净距的可用坐标。
     *
     * @param occupiedPositions 已被占据的坐标集合
     * @return 可用于本次刷新的安全坐标列表
     */
    private List<Vector2D> findFreeCandidates(Collection<Vector2D> occupiedPositions) {
        List<Vector2D> candidates = map.getEffectivePowerUpSpawns();
        List<Vector2D> freePoints = new ArrayList<>();
        double minDistanceSquared = MIN_CLEARANCE_DISTANCE * MIN_CLEARANCE_DISTANCE;

        for (Vector2D candidate : candidates) {
            boolean blocked = false;
            for (Vector2D occupied : occupiedPositions) {
                if (occupied == null) {
                    continue;
                }
                double dx = candidate.getX() - occupied.getX();
                double dy = candidate.getY() - occupied.getY();
                if (dx * dx + dy * dy < minDistanceSquared) {
                    blocked = true;
                    break;
                }
            }
            if (!blocked) {
                freePoints.add(candidate);
            }
        }
        return freePoints;
    }
}
