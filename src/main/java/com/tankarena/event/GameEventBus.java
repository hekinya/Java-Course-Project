package com.tankarena.event;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 同步领域事件总线（观察者模式实现）。
 * 负责维护事件订阅者并将逻辑层产生的 {@link GameEvent} 解耦分发给音效、粒子渲染等模块，
 * 确保物理引擎与表现层之间零直接依赖。
 */
public final class GameEventBus {

    /** 订阅全部事件类型的全局监听器列表。 */
    private final List<GameEventListener> globalListeners;

    /** 按事件类型分类存储的定向监听器映射表。 */
    private final Map<GameEventType, List<GameEventListener>> typedListeners;

    /**
     * 创建一个空的领域事件总线实例。
     */
    public GameEventBus() {
        this.globalListeners = new ArrayList<>();
        this.typedListeners = new EnumMap<>(GameEventType.class);
    }

    /**
     * 注册一个接收所有类型事件的全局监听器。
     * 若同一监听器已在全局列表中注册，则忽略重复订阅；
     * 注意全局订阅列表与定向订阅列表相互独立，不会跨列表去重——若同一监听器同时订阅了全局和某具体类型，
     * 发布该类型事件时会被分别通知两次。
     *
     * @param listener 待注册的监听器，不能为空
     * @throws NullPointerException 如果监听器为 {@code null}
     */
    public void subscribe(GameEventListener listener) {
        Objects.requireNonNull(listener, "事件监听器不能为空");
        if (!globalListeners.contains(listener)) {
            globalListeners.add(listener);
        }
    }

    /**
     * 注册一个仅接收指定事件类型的定向监听器。
     * 若同一监听器已订阅该类型，则忽略重复订阅；
     * 注意定向订阅列表与全局订阅列表相互独立，不会跨列表去重——若同一监听器同时订阅了全局和该类型，
     * 发布该类型事件时会被分别通知两次。
     *
     * @param type 要监听的事件类型，不能为空
     * @param listener 待注册的监听器，不能为空
     * @throws NullPointerException 如果事件类型或监听器为 {@code null}
     */
    public void subscribe(GameEventType type, GameEventListener listener) {
        Objects.requireNonNull(type, "事件类型不能为空");
        Objects.requireNonNull(listener, "事件监听器不能为空");

        List<GameEventListener> listeners = typedListeners.computeIfAbsent(type, key -> new ArrayList<>());
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    /**
     * 取消指定监听器的全部订阅（同时从全局订阅列表与所有按类型订阅列表中移除）。
     *
     * @param listener 待移除的监听器，不能为空
     * @throws NullPointerException 如果监听器为 {@code null}
     */
    public void unsubscribe(GameEventListener listener) {
        Objects.requireNonNull(listener, "事件监听器不能为空");
        globalListeners.remove(listener);
        for (List<GameEventListener> listeners : typedListeners.values()) {
            listeners.remove(listener);
        }
    }

    /**
     * 仅取消指定监听器对某一事件类型的定向订阅。
     *
     * @param type 要取消监听的事件类型，不能为空
     * @param listener 待移除的监听器，不能为空
     * @throws NullPointerException 如果事件类型或监听器为 {@code null}
     */
    public void unsubscribe(GameEventType type, GameEventListener listener) {
        Objects.requireNonNull(type, "事件类型不能为空");
        Objects.requireNonNull(listener, "事件监听器不能为空");

        List<GameEventListener> listeners = typedListeners.get(type);
        if (listeners != null) {
            listeners.remove(listener);
        }
    }

    /**
     * 同步发布一条领域事件，依次通知订阅了该类型的定向监听器与全部全局监听器。
     * 遍历前先复制快照，避免监听器在回调期间动态订阅或取消订阅引发 {@code ConcurrentModificationException}；
     * 单个监听器回调抛出运行时异常时会被隔离并记录错误，不会中断其余监听器执行或导致主循环崩溃。
     *
     * @param event 待发布的领域事件，不能为空
     * @throws NullPointerException 如果事件对象为 {@code null}
     */
    public void publish(GameEvent event) {
        Objects.requireNonNull(event, "发布的领域事件不能为空");

        // 复制定向监听器快照，保证回调期间增删订阅不会破坏遍历安全。
        List<GameEventListener> matchedListeners = typedListeners.get(event.getType());
        if (matchedListeners != null && !matchedListeners.isEmpty()) {
            List<GameEventListener> typedSnapshot = new ArrayList<>(matchedListeners);
            for (GameEventListener listener : typedSnapshot) {
                notifyListenerSafely(listener, event);
            }
        }

        // 复制全局监听器快照，依次通知所有全局订阅者。
        if (!globalListeners.isEmpty()) {
            List<GameEventListener> globalSnapshot = new ArrayList<>(globalListeners);
            for (GameEventListener listener : globalSnapshot) {
                notifyListenerSafely(listener, event);
            }
        }
    }

    /**
     * 安全调用单个监听器回调，隔离其运行时异常以保护其余监听器与主循环稳定运行。
     *
     * @param listener 待通知的监听器
     * @param event 正在分发的领域事件
     */
    private void notifyListenerSafely(GameEventListener listener, GameEvent event) {
        try {
            listener.onEvent(event);
        } catch (RuntimeException ex) {
            System.err.println("[GameEventBus] 监听器处理事件 " + event.getType()
                    + " 时发生异常，已隔离保护主循环: " + ex.getMessage());
        }
    }

    /**
     * 清空总线中的所有全局监听器与定向监听器。
     */
    public void clear() {
        globalListeners.clear();
        typedListeners.clear();
    }

    /**
     * 获取当前注册的全局监听器数量。
     *
     * @return 全局监听器数量
     */
    public int getGlobalListenerCount() {
        return globalListeners.size();
    }

    /**
     * 获取当前订阅指定事件类型的定向监听器数量（不含全局监听器）。
     *
     * @param type 事件类型，不能为空
     * @return 该事件类型的定向监听器数量
     * @throws NullPointerException 如果事件类型为 {@code null}
     */
    public int getTypedListenerCount(GameEventType type) {
        Objects.requireNonNull(type, "事件类型不能为空");
        List<GameEventListener> listeners = typedListeners.get(type);
        return listeners == null ? 0 : listeners.size();
    }
}
