package com.tankarena.map;

import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;

import java.util.List;
import java.util.Objects;

/**
 * 表示解析完成后的不可变战术战场地图模型。
 * 包含字符网格、所有墙体的 AABB 碰撞边界、蓝红双方及额外 AI 出生点、道具刷新点与可通行空地中心坐标。
 */
public final class ArenaMap {

    /** 地图唯一标识（例如 {@code 01_crossfire}）。 */
    private final String mapId;

    /** 面向界面展示的地图名称。 */
    private final String displayName;

    /** 地图网格列数。 */
    private final int columns;

    /** 地图网格行数。 */
    private final int rows;

    /** 单个网格瓦片的逻辑像素边长。 */
    private final int tileSize;

    /** 规范化后的不可变字符网格行列表（每行长度等于列数）。 */
    private final List<String> gridRows;

    /** 全部墙体格子的不可变 AABB 边界列表。 */
    private final List<RectBounds> wallBounds;

    /** 玩家 1（蓝方）出生点逻辑坐标。 */
    private final Vector2D playerOneSpawn;

    /** 玩家 2 或主敌人（红方）出生点逻辑坐标。 */
    private final Vector2D playerTwoSpawn;

    /** 1v多 人机模式使用的额外敌方出生点列表。 */
    private final List<Vector2D> extraEnemySpawns;

    /** 地图中显式配置的道具推荐刷新点列表（符号 {@code P}）。 */
    private final List<Vector2D> powerUpSpawns;

    /** 地图中全部可通行普通空地中心点列表（符号 {@code .}）。 */
    private final List<Vector2D> openFloorCenters;

    /**
     * 创建不可变的战术战场地图实例。
     *
     * @param mapId 地图唯一标识，不能为空
     * @param displayName 地图展示名称，不能为空
     * @param columns 网格列数，必须大于零
     * @param rows 网格行数，必须大于零
     * @param tileSize 单个瓦片像素边长，必须大于零
     * @param gridRows 字符网格行列表，必须恰有指定行数，每行非空引用且长度等于列数
     * @param wallBounds 墙体边界列表，不能为空
     * @param playerOneSpawn 玩家 1 出生点坐标，不能为空
     * @param playerTwoSpawn 玩家 2 / 主敌人出生点坐标，不能为空
     * @param extraEnemySpawns 额外敌方出生点列表，不能为空
     * @param powerUpSpawns 道具推荐刷新点列表，不能为空
     * @param openFloorCenters 可通行空地中心点列表，不能为空
     * @throws NullPointerException 如果任一对象参数为 {@code null}
     * @throws IllegalArgumentException 如果列数、行数或瓦片尺寸不大于零，或字符网格的行数、列宽不符或包含空引用行
     */
    public ArenaMap(
            String mapId,
            String displayName,
            int columns,
            int rows,
            int tileSize,
            List<String> gridRows,
            List<RectBounds> wallBounds,
            Vector2D playerOneSpawn,
            Vector2D playerTwoSpawn,
            List<Vector2D> extraEnemySpawns,
            List<Vector2D> powerUpSpawns,
            List<Vector2D> openFloorCenters
    ) {
        if (columns <= 0 || rows <= 0 || tileSize <= 0) {
            throw new IllegalArgumentException("地图列数、行数与瓦片尺寸必须大于零");
        }
        Objects.requireNonNull(gridRows, "字符网格不能为空");
        if (gridRows.size() != rows) {
            throw new IllegalArgumentException("字符网格行数必须等于地图行数");
        }
        for (String row : gridRows) {
            if (row == null || row.length() != columns) {
                throw new IllegalArgumentException("字符网格每行必须存在且长度等于地图列数");
            }
        }
        this.mapId = Objects.requireNonNull(mapId, "地图标识不能为空");
        this.displayName = Objects.requireNonNull(displayName, "地图展示名称不能为空");
        this.columns = columns;
        this.rows = rows;
        this.tileSize = tileSize;
        this.gridRows = List.copyOf(gridRows);
        this.wallBounds = List.copyOf(Objects.requireNonNull(wallBounds, "墙体边界列表不能为空"));
        this.playerOneSpawn = Objects.requireNonNull(playerOneSpawn, "玩家 1 出生点不能为空");
        this.playerTwoSpawn = Objects.requireNonNull(playerTwoSpawn, "玩家 2 出生点不能为空");
        this.extraEnemySpawns = List.copyOf(Objects.requireNonNull(extraEnemySpawns, "额外敌方出生点列表不能为空"));
        this.powerUpSpawns = List.copyOf(Objects.requireNonNull(powerUpSpawns, "道具刷新点列表不能为空"));
        this.openFloorCenters = List.copyOf(Objects.requireNonNull(openFloorCenters, "可通行空地列表不能为空"));
    }

    /**
     * 计算指定网格行列对应的逻辑像素中心坐标。
     *
     * @param column 网格列索引（从 0 开始）
     * @param row 网格行索引（从 0 开始）
     * @param tileSize 单个瓦片的像素边长
     * @return 该网格中心的逻辑坐标
     */
    public static Vector2D tileCenter(int column, int row, int tileSize) {
        return Vector2D.of((column + 0.5) * tileSize, (row + 0.5) * tileSize);
    }

    /**
     * 获取地图唯一标识。
     *
     * @return 地图标识
     */
    public String getMapId() {
        return mapId;
    }

    /**
     * 获取地图展示名称。
     *
     * @return 地图展示名称
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * 获取地图网格列数。
     *
     * @return 网格列数
     */
    public int getColumns() {
        return columns;
    }

    /**
     * 获取地图网格行数。
     *
     * @return 网格行数
     */
    public int getRows() {
        return rows;
    }

    /**
     * 获取单个网格瓦片的像素边长。
     *
     * @return 瓦片像素边长
     */
    public int getTileSize() {
        return tileSize;
    }

    /**
     * 获取地图总逻辑宽度（像素）。
     *
     * @return 地图逻辑宽度
     */
    public int getPixelWidth() {
        return columns * tileSize;
    }

    /**
     * 获取地图总逻辑高度（像素）。
     *
     * @return 地图逻辑高度
     */
    public int getPixelHeight() {
        return rows * tileSize;
    }

    /**
     * 获取不可变的规范化字符网格行列表。
     *
     * @return 字符网格行列表
     */
    public List<String> getGridRows() {
        return gridRows;
    }

    /**
     * 获取不可变的墙体 AABB 边界列表。
     *
     * @return 墙体边界列表
     */
    public List<RectBounds> getWallBounds() {
        return wallBounds;
    }

    /**
     * 获取玩家 1（蓝方）出生点坐标。
     *
     * @return 玩家 1 出生点坐标
     */
    public Vector2D getPlayerOneSpawn() {
        return playerOneSpawn;
    }

    /**
     * 获取玩家 2 或主敌人（红方）出生点坐标。
     *
     * @return 玩家 2 / 主敌人出生点坐标
     */
    public Vector2D getPlayerTwoSpawn() {
        return playerTwoSpawn;
    }

    /**
     * 获取 1v多 人机模式可用的额外敌方出生点列表。
     *
     * @return 不可变的额外敌方出生点列表
     */
    public List<Vector2D> getExtraEnemySpawns() {
        return extraEnemySpawns;
    }

    /**
     * 获取地图中显式标记（{@code P}）的道具刷新点列表。
     *
     * @return 不可变的道具推荐刷新点列表
     */
    public List<Vector2D> getPowerUpSpawns() {
        return powerUpSpawns;
    }

    /**
     * 获取实际可用于刷新道具的候选坐标列表。
     * 若地图显式配置了 {@code P} 点则优先返回这些点，否则自动回退为全部可通行空地中心。
     *
     * @return 不可变的道具候选刷新点列表
     */
    public List<Vector2D> getEffectivePowerUpSpawns() {
        return powerUpSpawns.isEmpty() ? openFloorCenters : powerUpSpawns;
    }

    /**
     * 获取全部可通行空地（{@code .}）的中心坐标列表。
     *
     * @return 不可变的空地中心坐标列表
     */
    public List<Vector2D> getOpenFloorCenters() {
        return openFloorCenters;
    }

    /**
     * 判断指定网格坐标是否为不可通行墙体（越界位置一律视为墙体）。
     *
     * @param column 网格列索引
     * @param row 网格行索引
     * @return 该位置为墙体或越界时返回 {@code true}
     */
    public boolean isWallAtTile(int column, int row) {
        if (column < 0 || column >= columns || row < 0 || row >= rows) {
            return true;
        }
        return gridRows.get(row).charAt(column) == '#';
    }

    /**
     * 判断指定逻辑像素坐标所在的网格是否为墙体（越界或非有限坐标一律视为墙体）。
     *
     * @param position 待检查的逻辑像素坐标，不能为空
     * @return 所在网格为墙体或越界时返回 {@code true}
     * @throws NullPointerException 如果坐标为 {@code null}
     */
    public boolean isWallAtPosition(Vector2D position) {
        Objects.requireNonNull(position, "待检查坐标不能为空");
        if (!Double.isFinite(position.getX()) || !Double.isFinite(position.getY())) {
            return true;
        }
        int column = (int) Math.floor(position.getX() / tileSize);
        int row = (int) Math.floor(position.getY() / tileSize);
        return isWallAtTile(column, row);
    }

    /**
     * 按地图标识、尺寸与字符网格判断两张地图是否等价。
     *
     * @param obj 待比较对象，可为 {@code null}
     * @return 两张地图标识、尺寸与网格内容均一致时返回 {@code true}
     */
    @Override
    public boolean equals(Object obj) {
        return obj instanceof ArenaMap other
                && columns == other.columns
                && rows == other.rows
                && tileSize == other.tileSize
                && mapId.equals(other.mapId)
                && displayName.equals(other.displayName)
                && gridRows.equals(other.gridRows);
    }

    /**
     * 根据地图标识、尺寸与字符网格计算哈希值。
     *
     * @return 与相等性判断一致的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hash(mapId, displayName, columns, rows, tileSize, gridRows);
    }

    /**
     * 生成包含地图标识、尺寸与墙体数量的调试文本。
     *
     * @return 地图的字符串表示
     */
    @Override
    public String toString() {
        return "ArenaMap{"
                + "mapId='" + mapId + '\''
                + ", displayName='" + displayName + '\''
                + ", size=" + columns + "x" + rows
                + ", walls=" + wallBounds.size()
                + ", tileSize=" + tileSize
                + '}';
    }
}
