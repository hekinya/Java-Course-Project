package com.tankarena.storage;

import com.tankarena.config.AiDifficulty;
import com.tankarena.config.GameMode;
import com.tankarena.config.Team;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 保存一场已结束对局的不可变战绩，并提供单行 CSV 转换。 */
public final class ScoreRecord {
    /** 按胜局差、胜方局数和用时依次比较战绩。 */
    public static final Comparator<ScoreRecord> RANKING_ORDER =
            Comparator.comparingInt(ScoreRecord::getWinMargin).reversed()
                    .thenComparing(Comparator.comparingInt(ScoreRecord::getWinnerRounds).reversed())
                    .thenComparingDouble(ScoreRecord::getDurationSeconds);

    private static final Pattern CSV_FIELD = Pattern.compile("\"((?:[^\"\\r\\n]|\"\")*+)\"|([^\",\\r\\n]*)");

    private final String playerName;
    private final GameMode mode;
    private final AiDifficulty difficulty;
    private final String mapName;
    private final Team winner;
    private final int blueRounds;
    private final int redRounds;
    private final double durationSeconds;
    private final String recordedAt;

    /**
     * 创建一条战绩。
     * @param playerName 玩家名称，必须包含非空白字符
     * @param mode 对战模式
     * @param difficulty 人机难度，本地双人模式可传空
     * @param mapName 地图名称，必须包含非空白字符
     * @param winner 获胜阵营
     * @param blueRounds 蓝方胜局数
     * @param redRounds 红方胜局数
     * @param durationSeconds 对局时长，单位为秒
     * @param recordedAt 记录时间的显示文本，必须包含非空白字符
     * @throws NullPointerException 任一必填字段为空引用
     * @throws IllegalArgumentException 必填文本为空或全为空白、局数或时长无效、胜方局数低于负方，或人机模式缺少难度
     */
    public ScoreRecord(String playerName, GameMode mode, AiDifficulty difficulty, String mapName,
                       Team winner, int blueRounds, int redRounds, double durationSeconds, String recordedAt) {
        this.playerName = Objects.requireNonNull(playerName, "playerName");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.mapName = Objects.requireNonNull(mapName, "mapName");
        this.winner = Objects.requireNonNull(winner, "winner");
        this.recordedAt = Objects.requireNonNull(recordedAt, "recordedAt");
        if (playerName.isBlank() || mapName.isBlank() || recordedAt.isBlank()) {
            throw new IllegalArgumentException("玩家名称、地图名称与记录时间必须包含非空白字符");
        }
        if (difficulty == null && mode != GameMode.PVP_LOCAL) {
            throw new IllegalArgumentException("人机战绩必须提供难度");
        }
        if (blueRounds < 0 || redRounds < 0 || !Double.isFinite(durationSeconds) || durationSeconds < 0) {
            throw new IllegalArgumentException("局数和时长必须为非负有效数值");
        }
        int winnerRounds = winner == Team.BLUE ? blueRounds : redRounds;
        int loserRounds = winner == Team.BLUE ? redRounds : blueRounds;
        if (winnerRounds < loserRounds) {
            throw new IllegalArgumentException("胜方局数不能低于负方局数");
        }
        this.difficulty = difficulty;
        this.blueRounds = blueRounds;
        this.redRounds = redRounds;
        this.durationSeconds = durationSeconds;
    }

    /**
     * 获取玩家名称。
     * @return 玩家名称
     */
    public String getPlayerName() {
        return playerName;
    }

    /**
     * 获取对战模式。
     * @return 对战模式
     */
    public GameMode getMode() {
        return mode;
    }

    /**
     * 获取人机难度。
     * @return 人机难度，本地双人模式可能返回空
     */
    public AiDifficulty getDifficulty() {
        return difficulty;
    }

    /**
     * 获取地图名称。
     * @return 地图名称
     */
    public String getMapName() {
        return mapName;
    }

    /**
     * 获取获胜阵营。
     * @return 获胜阵营
     */
    public Team getWinner() {
        return winner;
    }

    /**
     * 获取蓝方胜局数。
     * @return 蓝方胜局数
     */
    public int getBlueRounds() {
        return blueRounds;
    }

    /**
     * 获取红方胜局数。
     * @return 红方胜局数
     */
    public int getRedRounds() {
        return redRounds;
    }

    /**
     * 获取对局时长。
     * @return 对局时长，单位为秒
     */
    public double getDurationSeconds() {
        return durationSeconds;
    }

    /**
     * 获取记录时间。
     * @return 记录时间的显示文本
     */
    public String getRecordedAt() {
        return recordedAt;
    }

    /**
     * 计算双方胜局数的绝对差值。
     * @return 胜局差
     */
    public int getWinMargin() {
        return Math.abs(blueRounds - redRounds);
    }

    /**
     * 获取获胜阵营的胜局数。
     * @return 胜方局数
     */
    private int getWinnerRounds() {
        return winner == Team.BLUE ? blueRounds : redRounds;
    }

    /**
     * 将战绩编码为一行 CSV，文本字段加双引号，字段内双引号加倍，CRLF、CR 或 LF 各转换成一个空格。
     * @return 不带行结束符的 CSV 战绩
     */
    public String toCsvLine() {
        return String.join(",", quote(playerName), mode.name(), difficulty == null ? "" : difficulty.name(),
                quote(mapName), winner.name(), Integer.toString(blueRounds), Integer.toString(redRounds),
                Double.toString(durationSeconds), quote(recordedAt));
    }

    /**
     * 解码一行战绩，支持带逗号和双引号的文本字段。
     * @param line CSV 文本行
     * @return 解码后的战绩，空行、表头、必填文本为空白或其他无效的行返回 {@code null}
     */
    public static ScoreRecord fromCsvLine(String line) {
        if (line == null || line.isBlank()) {
            return null;
        }
        List<String> fields = new ArrayList<>(9);
        Matcher matcher = CSV_FIELD.matcher(line);
        int start = 0;
        for (int index = 0; index < 9; index++) {
            matcher.region(start, line.length());
            if (!matcher.lookingAt()) {
                return null;
            }
            String quoted = matcher.group(1);
            fields.add(quoted == null ? matcher.group(2) : quoted.replace("\"\"", "\""));
            int end = matcher.end();
            if (index == 8) {
                if (end != line.length()) {
                    return null;
                }
            } else if (end == line.length() || line.charAt(end) != ',') {
                return null;
            }
            start = end + 1;
        }
        try {
            String difficulty = fields.get(2);
            return new ScoreRecord(fields.get(0), GameMode.valueOf(fields.get(1)),
                    difficulty.isEmpty() ? null : AiDifficulty.valueOf(difficulty), fields.get(3),
                    Team.valueOf(fields.get(4)), Integer.parseInt(fields.get(5)), Integer.parseInt(fields.get(6)),
                    Double.parseDouble(fields.get(7)), fields.get(8));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * 将文本放入单行 CSV 引号字段，并转义字段内的双引号。
     * @param value 原始文本
     * @return 编码后的字段
     */
    private static String quote(String value) {
        return "\"" + value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ')
                .replace("\"", "\"\"") + "\"";
    }
}
