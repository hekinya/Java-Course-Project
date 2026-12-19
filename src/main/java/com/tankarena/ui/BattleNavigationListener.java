package com.tankarena.ui;

/**
 * 供战斗画布向主窗口发送导航请求的回调接口，
 * 使战斗画面不需要直接持有或依赖主窗口具体类型。
 */
public interface BattleNavigationListener {

    /**
     * 请求结束当前对局并返回主菜单。
     */
    void onReturnToMenuRequested();

    /**
     * 请求打开战绩排行榜界面。
     */
    void onLeaderboardRequested();

    /**
     * 请求打开操作说明界面。
     */
    void onControlsRequested();
}
