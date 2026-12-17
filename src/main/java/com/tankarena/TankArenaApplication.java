package com.tankarena;

import com.tankarena.ui.MainFrame;

import javax.swing.SwingUtilities;

/**
 * 战术跳弹坦克大战应用程序入口类。
 * 负责注册全局未捕获异常处理器，并在 Swing 事件派发线程（EDT）上启动主窗口。
 */
public final class TankArenaApplication {

    /**
     * 私有构造方法，禁止外部实例化程序入口类。
     */
    private TankArenaApplication() {
        throw new AssertionError("程序入口类不允许实例化");
    }

    /**
     * 应用程序主入口。
     * 首先安装默认未捕获异常处理器，将异常信息安全记录至标准错误流；
     * 随后在 Swing EDT 上创建并展示主窗口。
     *
     * @param args 命令行参数（当前未使用）
     */
    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            System.err.println("[TankArena] 线程 [" + thread.getName() + "] 捕获未处理异常: " + throwable.getMessage());
            throwable.printStackTrace(System.err);
        });

        SwingUtilities.invokeLater(() -> {
            MainFrame frame = new MainFrame();
            frame.setVisible(true);
        });
    }
}
