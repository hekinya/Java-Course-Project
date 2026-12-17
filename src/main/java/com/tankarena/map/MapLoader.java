package com.tankarena.map;

import java.nio.file.Path;
import java.util.List;

/**
 * 战术战场地图加载器接口。
 * 通过接口隔离地图存储介质与上层对局逻辑，支持纯文本外部文件与内置默认地图的透明切换。
 */
public interface MapLoader {

    /**
     * 按地图标识加载地图（遵循外部文件优先、类路径内置资源回退的双阶段策略）。
     *
     * @param mapId 地图唯一标识（不含 {@code .txt} 后缀，例如 {@code 01_crossfire}）
     * @return 解析后的不可变战场地图对象
     * @throws MapParseException 如果地图不存在、读取失败或格式不合法
     */
    ArenaMap loadById(String mapId) throws MapParseException;

    /**
     * 从指定的本地纯文本文件路径解析加载地图。
     *
     * @param filePath 地图文件路径
     * @return 解析后的不可变战场地图对象
     * @throws MapParseException 如果文件无法读取或地图格式不合法
     */
    ArenaMap loadFromFile(Path filePath) throws MapParseException;

    /**
     * 列出当前所有可加载的地图标识列表（合并外部目录与内置地图并按名称排序去重）。
     *
     * @return 不可变的地图标识列表
     */
    List<String> listAvailableMapIds();
}
