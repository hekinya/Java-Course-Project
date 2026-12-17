package com.tankarena.map;

/**
 * 地图解析或加载失败时抛出的自定义受检异常。
 * 当地图文件缺失、行列尺寸不符、存在非法字符、外圈未封墙或缺少玩家出生点时抛出，
 * 以便调用方优雅捕获并提示用户或回退至默认地图。
 */
public class MapParseException extends Exception {

    /**
     * 使用指定的中文错误说明创建地图解析异常。
     *
     * @param message 错误说明文本
     */
    public MapParseException(String message) {
        super(message);
    }

    /**
     * 使用指定的中文错误说明与底层原因异常创建地图解析异常。
     *
     * @param message 错误说明文本
     * @param cause 触发本异常的原始原因
     */
    public MapParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
