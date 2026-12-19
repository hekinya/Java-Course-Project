package com.tankarena.match;

import com.tankarena.config.GameState;
import com.tankarena.config.Team;
import com.tankarena.event.GameEvent;
import com.tankarena.event.GameEventBus;
import com.tankarena.map.ArenaMap;
import com.tankarena.model.Tank;

import java.util.List;
import java.util.Objects;

/**
 * 三局两胜对局流程有限状态机。
 * 负责维护 {@link GameState} 状态流转、蓝红双方回合比分、单回合与整场计时，
 * 并在回合结束或整场分出胜负时通过 {@link GameEventBus} 广播领域事件。
 */
public final class MatchSession {

    /** 本场对局采用的规则配置。 */
    private final MatchRule rule;

    /** 本场对局加载的战术地图。 */
    private final ArenaMap map;

    /** 用于广播回合与整场结算事件的领域事件总线。 */
    private final GameEventBus eventBus;

    /** 当前对局所处状态。 */
    private GameState state;

    /** 当前回合序号（未开赛时为 0，开赛后从 1 递增）。 */
    private int roundNumber;

    /** 蓝方已赢下的回合数。 */
    private int blueWins;

    /** 红方已赢下的回合数。 */
    private int redWins;

    /** 最近一回合的获胜阵营（平局或尚未结束时为 {@code null}）。 */
    private Team lastRoundWinner;

    /** 整场对局的最终获胜阵营（未结束时为 {@code null}）。 */
    private Team matchWinner;

    /** 当前回合已进行的有效战斗时长（秒，暂停期间不累加）。 */
    private double roundElapsedSeconds;

    /** 整场对局累计的有效战斗时长（秒，暂停期间不累加）。 */
    private double matchElapsedSeconds;

    /** 当前是否正处于结算事件同步广播期间（用于阻止跨回调重入结算）。 */
    private boolean publishingResults;

    /**
     * 创建新的对局会话，初始状态为 {@link GameState#MENU}。
     *
     * @param rule 对局规则配置，不能为空
     * @param map 本场使用的战术地图，不能为空
     * @param eventBus 领域事件总线，不能为空
     * @throws NullPointerException 如果任一参数为 {@code null}
     */
    public MatchSession(MatchRule rule, ArenaMap map, GameEventBus eventBus) {
        this.rule = Objects.requireNonNull(rule, "对局规则不能为空");
        this.map = Objects.requireNonNull(map, "战术地图不能为空");
        this.eventBus = Objects.requireNonNull(eventBus, "领域事件总线不能为空");
        this.state = GameState.MENU;
        this.roundNumber = 0;
        this.blueWins = 0;
        this.redWins = 0;
        this.lastRoundWinner = null;
        this.matchWinner = null;
        this.roundElapsedSeconds = 0.0;
        this.matchElapsedSeconds = 0.0;
        this.publishingResults = false;
    }

    /**
     * 开启一场全新对局：重置比分与计时器，进入第 1 回合的 {@link GameState#PLAYING} 状态。
     */
    public void startMatch() {
        this.blueWins = 0;
        this.redWins = 0;
        this.roundNumber = 1;
        this.lastRoundWinner = null;
        this.matchWinner = null;
        this.roundElapsedSeconds = 0.0;
        this.matchElapsedSeconds = 0.0;
        this.state = GameState.PLAYING;
    }

    /**
     * 暂停当前正在进行的战斗回合（仅在 {@link GameState#PLAYING} 状态下生效）。
     *
     * @return 成功切换为暂停状态返回 {@code true}，否则返回 {@code false}
     */
    public boolean pause() {
        if (state != GameState.PLAYING) {
            return false;
        }
        state = GameState.PAUSED;
        return true;
    }

    /**
     * 恢复已暂停的战斗回合（仅在 {@link GameState#PAUSED} 状态下生效）。
     *
     * @return 成功恢复战斗返回 {@code true}，否则返回 {@code false}
     */
    public boolean resume() {
        if (state != GameState.PAUSED) {
            return false;
        }
        state = GameState.PLAYING;
        return true;
    }

    /**
     * 重开当前回合，清除本回合计时和胜方记录，并从整场用时中扣除本次未完成的战斗时长。
     * 保留回合编号和双方胜场，重新进入战斗状态。
     *
     * @throws IllegalStateException 如果当前不处于 {@link GameState#PLAYING} 或 {@link GameState#PAUSED} 状态
     */
    public void restartCurrentRound() {
        if (state != GameState.PLAYING && state != GameState.PAUSED) {
            throw new IllegalStateException("仅允许在 PLAYING 或 PAUSED 状态下重开回合，当前状态: " + state);
        }
        matchElapsedSeconds = Math.max(0.0, matchElapsedSeconds - roundElapsedSeconds);
        roundElapsedSeconds = 0.0;
        lastRoundWinner = null;
        state = GameState.PLAYING;
    }

    /**
     * 返回主菜单状态。
     */
    public void returnToMenu() {
        state = GameState.MENU;
    }

    /**
     * 推进一帧对局计时（仅在 {@link GameState#PLAYING} 状态下累加有效战斗时长）。
     *
     * @param deltaSeconds 本帧固定时间步长（秒），必须为非负有限数值
     * @throws IllegalArgumentException 如果时间步长为负数、{@code NaN} 或无穷大
     */
    public void tick(double deltaSeconds) {
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间步长必须为非负有限数值");
        }
        if (state == GameState.PLAYING) {
            roundElapsedSeconds += deltaSeconds;
            matchElapsedSeconds += deltaSeconds;
        }
    }

    /**
     * 根据当前战场存活坦克列表自动判定是否达成回合胜负。
     * 若仅剩单一阵营存活则判定该阵营胜出；若双方同时全灭则判定本回合平局；
     * 若双方均有存活坦克则保持战斗继续。
     *
     * @param tanks 当前战场中的坦克列表，不能为空
     * @return 若本次评估触发了回合结束返回 {@code true}，否则返回 {@code false}
     * @throws NullPointerException 如果坦克列表为 {@code null}
     */
    public boolean evaluateRoundOutcome(List<Tank> tanks) {
        Objects.requireNonNull(tanks, "坦克列表不能为空");
        if (state != GameState.PLAYING || publishingResults) {
            return false;
        }

        boolean blueAlive = false;
        boolean redAlive = false;
        for (Tank tank : tanks) {
            if (tank == null || !tank.isActive()) {
                continue;
            }
            if (tank.getTeam() == Team.BLUE) {
                blueAlive = true;
            } else if (tank.getTeam() == Team.RED) {
                redAlive = true;
            }
        }

        if (blueAlive && redAlive) {
            return false;
        }
        if (blueAlive) {
            finishRound(Team.BLUE);
        } else if (redAlive) {
            finishRound(Team.RED);
        } else {
            finishRound(null);
        }
        return true;
    }

    /**
     * 结算当前回合，先完成胜场、获胜方与状态机跃迁（{@link GameState#ROUND_OVER} 或 {@link GameState#MATCH_OVER}），
     * 再同步广播 {@code ROUND_ENDED} 与 {@code MATCH_ENDED} 领域事件，确保监听器读到最新状态且防重入重复计分。
     * <p>
     * 平局约定：当 {@code winnerTeam} 为 {@code null} 时不增加任何一方胜场，本回合结束并进入加赛（回合序号可大于 3），
     * 直至某一方率先达到 {@link MatchRule#getRoundsToWin()} 胜场。
     *
     * @param winnerTeam 本回合获胜阵营，平局时传 {@code null}
     * @throws IllegalStateException 如果当前不处于 {@link GameState#PLAYING} 状态，或在结算事件广播期间重入调用本方法
     */
    public void finishRound(Team winnerTeam) {
        if (publishingResults) {
            throw new IllegalStateException("结算事件广播期间禁止重入调用 finishRound");
        }
        if (state != GameState.PLAYING) {
            throw new IllegalStateException("仅允许在 PLAYING 状态下结算回合，当前状态: " + state);
        }

        // 先完成全部内部状态更新，并预先构造不可变事件快照，再同步分发事件，
        // 防止监听器回调中调用 startMatch()/startNextRound() 篡改后续事件载荷或重入计分。
        this.lastRoundWinner = winnerTeam;
        if (winnerTeam == Team.BLUE) {
            blueWins++;
        } else if (winnerTeam == Team.RED) {
            redWins++;
        }

        boolean reachedMatchWin = blueWins >= rule.getRoundsToWin() || redWins >= rule.getRoundsToWin();
        String roundDetail = buildRoundSummary(winnerTeam);
        GameEvent roundEvent = GameEvent.roundEnded(winnerTeam, roundDetail);
        GameEvent matchEvent = null;
        if (reachedMatchWin) {
            Team resolvedMatchWinner = blueWins >= rule.getRoundsToWin() ? Team.BLUE : Team.RED;
            this.matchWinner = resolvedMatchWinner;
            this.state = GameState.MATCH_OVER;
            String matchDetail = resolvedMatchWinner.getDisplayName() + "以 " + blueWins + ":" + redWins + " 赢得整场对局";
            matchEvent = GameEvent.matchEnded(resolvedMatchWinner, matchDetail);
        } else {
            this.state = GameState.ROUND_OVER;
        }

        publishingResults = true;
        try {
            eventBus.publish(roundEvent);
            if (matchEvent != null) {
                eventBus.publish(matchEvent);
            }
        } finally {
            publishingResults = false;
        }
    }

    /**
     * 从回合结算状态进入下一回合战斗（平局时允许进入第 4 及以上加赛回合）。
     *
     * @throws IllegalStateException 如果当前不处于 {@link GameState#ROUND_OVER} 状态
     */
    public void startNextRound() {
        if (state != GameState.ROUND_OVER) {
            throw new IllegalStateException("仅允许在 ROUND_OVER 状态下开启下一回合，当前状态: " + state);
        }
        this.roundNumber++;
        this.roundElapsedSeconds = 0.0;
        this.lastRoundWinner = null;
        this.state = GameState.PLAYING;
    }

    /**
     * 将秒数格式化为底部战术 HUD 使用的 {@code MM:SS.ms}（分:秒.百分秒）计时文本。
     *
     * @param elapsedSeconds 经过的秒数，负数按 0 处理
     * @return 格式化后的计时字符串
     */
    public static String formatElapsedTime(double elapsedSeconds) {
        double safeSeconds = (!Double.isFinite(elapsedSeconds) || elapsedSeconds < 0.0) ? 0.0 : elapsedSeconds;
        long totalCentiseconds = Math.round(safeSeconds * 100.0);
        long minutes = totalCentiseconds / 6000;
        long seconds = (totalCentiseconds / 100) % 60;
        long centiseconds = totalCentiseconds % 100;
        return String.format("%02d:%02d.%02d", minutes, seconds, centiseconds);
    }

    /**
     * 获取对局规则配置。
     *
     * @return 对局规则
     */
    public MatchRule getRule() {
        return rule;
    }

    /**
     * 获取当前对局使用的战术地图。
     *
     * @return 战术地图
     */
    public ArenaMap getMap() {
        return map;
    }

    /**
     * 获取当前对局状态。
     *
     * @return 当前游戏状态枚举
     */
    public GameState getState() {
        return state;
    }

    /**
     * 获取当前回合编号（从 1 开始）。
     *
     * @return 当前回合编号
     */
    public int getRoundNumber() {
        return roundNumber;
    }

    /**
     * 获取蓝方已获得的回合胜场数。
     *
     * @return 蓝方胜场数
     */
    public int getBlueWins() {
        return blueWins;
    }

    /**
     * 获取红方已获得的回合胜场数。
     *
     * @return 红方胜场数
     */
    public int getRedWins() {
        return redWins;
    }

    /**
     * 获取最近结束回合的获胜阵营。
     *
     * @return 获胜阵营，平局或尚未结算时返回 {@code null}
     */
    public Team getLastRoundWinner() {
        return lastRoundWinner;
    }

    /**
     * 获取整场对局的最终获胜阵营。
     *
     * @return 最终获胜阵营，对局未结束时返回 {@code null}
     */
    public Team getMatchWinner() {
        return matchWinner;
    }

    /**
     * 获取当前回合已进行的有效战斗时长（秒）。
     *
     * @return 当前回合时长（秒）
     */
    public double getRoundElapsedSeconds() {
        return roundElapsedSeconds;
    }

    /**
     * 获取整场对局累计的有效战斗时长（秒）。
     *
     * @return 整场累计时长（秒）
     */
    public double getMatchElapsedSeconds() {
        return matchElapsedSeconds;
    }

    /**
     * 构造人类可读的回合结算摘要文本。
     *
     * @param winnerTeam 本回合获胜阵营，平局为 {@code null}
     * @return 回合结算摘要
     */
    private String buildRoundSummary(Team winnerTeam) {
        if (winnerTeam == null) {
            return "第 " + roundNumber + " 回合平局，当前比分 " + blueWins + ":" + redWins;
        }
        return "第 " + roundNumber + " 回合" + winnerTeam.getDisplayName() + "获胜，当前比分 " + blueWins + ":" + redWins;
    }
}
