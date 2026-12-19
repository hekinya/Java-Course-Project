package com.tankarena;

import com.tankarena.ui.MainFrame;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Tactical Tank Arena 的程序入口。
 * 在 Swing 事件分发线程上创建并显示主窗口，启动失败时以对话框提示而不让进程静默崩溃。
 */
public final class TankArenaApplication {

    /**
     * 私有构造方法，禁止外部实例化程序入口类。
     */
    private TankArenaApplication() {
    }

    /**
     * 启动战术跳弹坦克大战图形界面。
     *
     * @param args 命令行参数（当前未使用）
     */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                MainFrame frame = new MainFrame();
                frame.setVisible(true);
            } catch (RuntimeException exception) {
                System.err.println("[TankArenaApplication] 启动失败: " + exception.getMessage());
                JOptionPane.showMessageDialog(
                        null,
                        "游戏启动失败: " + exception.getMessage(),
                        "战术跳弹坦克大战",
                        JOptionPane.ERROR_MESSAGE
                );
            }
        });
    }
}
