package com.tankarena.match;

import com.tankarena.config.AiDifficulty;
import com.tankarena.config.GameConfig;
import com.tankarena.config.GameMode;

import java.util.Objects;

/**
 * 表示一场对局的不可变规则配置。
 * 集中封装对战模式、人机难度、获胜所需回合数、额外敌方数量以及道具刷新节奏参数。
 */
public final class MatchRule {

    /** 默认的战场道具刷新间隔（秒）。 */
    public static final double DEFAULT_POWER_UP_SPAWN_INTERVAL_SECONDS = 8.0;

    /** 默认的场上同时存在道具数量上限。 */
    public static final int DEFAULT_MAX_ACTIVE_POWER_UPS = 2;

    /** 1v多 人机模式默认额外敌方坦克数量。 */
    public static final int DEFAULT_EXTRA_ENEMY_COUNT = 2;

    /** 对战模式（1v1 人机、1v多 人机或双人同屏）。 */
    private final GameMode gameMode;

    /** 人机 AI 难度等级（双人同屏模式下作为保留默认值）。 */
    private final AiDifficulty aiDifficulty;

    /** 赢得整场对局所需的回合胜场数（默认三局两胜，即 2 胜）。 */
    private final int roundsToWin;

    /** 除主敌人外额外生成的 AI 敌方数量。 */
    private final int extraEnemyCount;

    /** 道具定时刷新的冷却间隔（秒）。 */
    private final double powerUpSpawnIntervalSeconds;

    /** 战场上允许同时存在的道具数量上限。 */
    private final int maxActivePowerUps;

    /**
     * 创建自定义对局规则配置。
     *
     * @param gameMode 对战模式，不能为空
     * @param aiDifficulty 人机难度，不能为空
     * @param roundsToWin 获胜所需回合数，必须大于零
     * @param extraEnemyCount 额外敌方数量，不能为负数
     * @param powerUpSpawnIntervalSeconds 道具刷新间隔（秒），必须为正有限数值
     * @param maxActivePowerUps 场上同时存在道具上限，不能为负数
     * @throws NullPointerException 如果对战模式或人机难度为 {@code null}
     * @throws IllegalArgumentException 如果数值参数超出合法范围
     */
    public MatchRule(
            GameMode gameMode,
            AiDifficulty aiDifficulty,
            int roundsToWin,
            int extraEnemyCount,
            double powerUpSpawnIntervalSeconds,
            int maxActivePowerUps
    ) {
        this.gameMode = Objects.requireNonNull(gameMode, "对战模式不能为空");
        this.aiDifficulty = Objects.requireNonNull(aiDifficulty, "人机难度不能为空");
        if (roundsToWin <= 0) {
            throw new IllegalArgumentException("获胜所需回合数必须大于零");
        }
        if (extraEnemyCount < 0) {
            throw new IllegalArgumentException("额外敌方数量不能为负数");
        }
        if (!Double.isFinite(powerUpSpawnIntervalSeconds) || powerUpSpawnIntervalSeconds <= 0.0) {
            throw new IllegalArgumentException("道具刷新间隔必须为正有限数值");
        }
        if (maxActivePowerUps < 0) {
            throw new IllegalArgumentException("场上道具上限不能为负数");
        }
        this.roundsToWin = roundsToWin;
        this.extraEnemyCount = extraEnemyCount;
        this.powerUpSpawnIntervalSeconds = powerUpSpawnIntervalSeconds;
        this.maxActivePowerUps = maxActivePowerUps;
    }

    /**
     * 创建标准的 1v1 人机对战三局两胜规则。
     *
     * @param difficulty 人机难度，不能为空
     * @return 1v1 人机对战规则
     * @throws NullPointerException 如果人机难度为 {@code null}
     */
    public static MatchRule oneVsOne(AiDifficulty difficulty) {
        return new MatchRule(
                GameMode.PVE_ONE_VS_ONE,
                difficulty,
                GameConfig.ROUNDS_TO_WIN,
                0,
                DEFAULT_POWER_UP_SPAWN_INTERVAL_SECONDS,
                DEFAULT_MAX_ACTIVE_POWER_UPS
        );
    }

    /**
     * 创建标准的 1v多 人机对战三局两胜规则。
     *
     * @param difficulty 人机难度，不能为空
     * @param extraEnemyCount 额外敌方 AI 数量，不能为负数
     * @return 1v多 人机对战规则
     * @throws NullPointerException 如果人机难度为 {@code null}
     * @throws IllegalArgumentException 如果额外敌方数量为负数
     */
    public static MatchRule oneVsMany(AiDifficulty difficulty, int extraEnemyCount) {
        return new MatchRule(
                GameMode.PVE_ONE_VS_MANY,
                difficulty,
                GameConfig.ROUNDS_TO_WIN,
                extraEnemyCount,
                DEFAULT_POWER_UP_SPAWN_INTERVAL_SECONDS,
                DEFAULT_MAX_ACTIVE_POWER_UPS
        );
    }

    /**
     * 创建标准的双人同屏对战三局两胜规则。
     *
     * @return 双人同屏对战规则
     */
    public static MatchRule localTwoPlayer() {
        return new MatchRule(
                GameMode.PVP_LOCAL,
                AiDifficulty.NORMAL,
                GameConfig.ROUNDS_TO_WIN,
                0,
                DEFAULT_POWER_UP_SPAWN_INTERVAL_SECONDS,
                DEFAULT_MAX_ACTIVE_POWER_UPS
        );
    }

    /**
     * 获取对战模式。
     *
     * @return 对战模式
     */
    public GameMode getGameMode() {
        return gameMode;
    }

    /**
     * 获取人机难度等级。
     *
     * @return 人机难度
     */
    public AiDifficulty getAiDifficulty() {
        return aiDifficulty;
    }

    /**
     * 获取赢得整场对局所需的回合胜场数。
     *
     * @return 获胜所需回合数
     */
    public int getRoundsToWin() {
        return roundsToWin;
    }

    /**
     * 获取额外敌方 AI 数量。
     *
     * @return 额外敌方数量
     */
    public int getExtraEnemyCount() {
        return extraEnemyCount;
    }

    /**
     * 获取道具刷新冷却间隔（秒）。
     *
     * @return 道具刷新间隔
     */
    public double getPowerUpSpawnIntervalSeconds() {
        return powerUpSpawnIntervalSeconds;
    }

    /**
     * 获取战场上允许同时存在的道具数量上限。
     *
     * @return 场上道具上限
     */
    public int getMaxActivePowerUps() {
        return maxActivePowerUps;
    }

    /**
     * 按全部规则参数判断两份对局规则是否等价。
     *
     * @param obj 待比较对象，可为 {@code null}
     * @return 全部参数一致时返回 {@code true}
     */
    @Override
    public boolean equals(Object obj) {
        return obj instanceof MatchRule other
                && gameMode == other.gameMode
                && aiDifficulty == other.aiDifficulty
                && roundsToWin == other.roundsToWin
                && extraEnemyCount == other.extraEnemyCount
                && Double.compare(powerUpSpawnIntervalSeconds, other.powerUpSpawnIntervalSeconds) == 0
                && maxActivePowerUps == other.maxActivePowerUps;
    }

    /**
     * 根据规则参数计算哈希值。
     *
     * @return 与相等性判断一致的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hash(
                gameMode,
                aiDifficulty,
                roundsToWin,
                extraEnemyCount,
                powerUpSpawnIntervalSeconds,
                maxActivePowerUps
        );
    }

    /**
     * 生成对局规则的调试文本。
     *
     * @return 对局规则字符串表示
     */
    @Override
    public String toString() {
        return "MatchRule{"
                + "gameMode=" + gameMode
                + ", aiDifficulty=" + aiDifficulty
                + ", roundsToWin=" + roundsToWin
                + ", extraEnemyCount=" + extraEnemyCount
                + ", powerUpSpawnIntervalSeconds=" + powerUpSpawnIntervalSeconds
                + ", maxActivePowerUps=" + maxActivePowerUps
                + '}';
    }
}
