package com.tankarena.map;

import com.tankarena.config.GameConfig;
import com.tankarena.math.RectBounds;
import com.tankarena.math.Vector2D;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 基于纯文本文件的双阶段地图加载器实现。
 * 加载顺序如下：
 * 1. 优先读取外部目录（默认 {@code resources/maps/<mapId>.txt}），支持免编译自定义地图；
 * 2. 若外部文件不存在，自动回退至类路径/可执行 JAR 内置的 {@code /maps/<mapId>.txt}；
 * 3. 提供 {@link #loadOrDefault(String)} 兜底入口，在文件缺失或损坏时安全回退至代码内置默认地图，防止程序崩溃。
 */
public final class TextMapLoader implements MapLoader {

    /** 默认的外部地图目录相对路径。 */
    public static final Path DEFAULT_EXTERNAL_DIR = Path.of("resources", "maps");

    /** JAR/类路径下内置地图资源的路径前缀（与打包脚本 {@code package.ps1/.sh} 保持一致）。 */
    private static final String CLASSPATH_PREFIX = "maps/";

    /** 合法地图标识的白名单正则，拦截 Windows/Linux 非法路径字符与目录穿越。 */
    private static final Pattern VALID_MAP_ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]+");

    /** 内置四张默认地图的中文显示名称映射。 */
    private static final Map<String, String> BUILTIN_DISPLAY_NAMES = createBuiltinDisplayNames();

    /** 代码级兜底默认地图标识（与 {@code 01_crossfire.txt} 一致）。 */
    private static final String FALLBACK_MAP_ID = "01_crossfire";

    /** 代码级兜底默认地图网格，确保即使外部目录与资源全部异常也能安全运行。 */
    private static final List<String> FALLBACK_GRID_ROWS = List.of(
            "########################",
            "#......................#",
            "#......................#",
            "#..E.###...............#",
            "#......................#",
            "#.......###............#",
            "#..........##..........#",
            "#.1..##....PP....##..2.#",
            "#..........##..........#",
            "#............###.......#",
            "#......................#",
            "#...............###.E..#",
            "#......................#",
            "#......................#",
            "########################"
    );

    /** 外部地图目录路径。 */
    private final Path externalMapsDirectory;

    /** 第二阶段加载类路径内置地图时使用的类加载器。 */
    private final ClassLoader resourceClassLoader;

    /**
     * 使用默认外部目录 {@code resources/maps} 创建文本地图加载器。
     */
    public TextMapLoader() {
        this(DEFAULT_EXTERNAL_DIR, TextMapLoader.class.getClassLoader());
    }

    /**
     * 使用指定的外部地图目录创建文本地图加载器，便于单元测试隔离目录环境。
     *
     * @param externalMapsDirectory 外部地图目录路径，不能为空
     * @throws NullPointerException 如果目录路径为 {@code null}
     */
    public TextMapLoader(Path externalMapsDirectory) {
        this(externalMapsDirectory, TextMapLoader.class.getClassLoader());
    }

    /**
     * 使用指定的外部地图目录与类路径资源加载器创建文本地图加载器，便于单元测试验证第二阶段类路径回退。
     *
     * @param externalMapsDirectory 外部地图目录路径，不能为空
     * @param resourceClassLoader 读取内置地图资源使用的类加载器，不能为空
     * @throws NullPointerException 如果目录路径或类加载器为 {@code null}
     */
    public TextMapLoader(Path externalMapsDirectory, ClassLoader resourceClassLoader) {
        this.externalMapsDirectory = Objects.requireNonNull(externalMapsDirectory, "外部地图目录路径不能为空");
        this.resourceClassLoader = Objects.requireNonNull(resourceClassLoader, "资源类加载器不能为空");
    }

    /**
     * 初始化内置地图标识与中文展示名的只读映射表。
     *
     * @return 不可变的内置地图显示名映射表
     */
    private static Map<String, String> createBuiltinDisplayNames() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("01_crossfire", "01_crossfire 交叉火力");
        names.put("02_ricochet_hall", "02_ricochet_hall 跳弹回廊");
        names.put("03_fortress_core", "03_fortress_core 装甲堡垒");
        names.put("04_twin_pillars", "04_twin_pillars 双柱阵地");
        return Collections.unmodifiableMap(names);
    }

    /**
     * 按地图标识执行双阶段加载：优先读取外部 {@code <mapId>.txt}，不存在时自动回退至类路径内置资源。
     *
     * @param mapId 地图唯一标识（可不带或带 {@code .txt} 后缀），不能为空或空白
     * @return 解析完成的不可变战场地图
     * @throws MapParseException 如果地图标识非法、外部与内置资源均不存在，或文件内容格式错误
     */
    @Override
    public ArenaMap loadById(String mapId) throws MapParseException {
        String normalizedId = normalizeMapId(mapId);

        // 第一阶段：优先检查外部目录，支持修改/新增纯文本地图而无需重新编译。
        Path externalFile;
        try {
            externalFile = externalMapsDirectory.resolve(normalizedId + ".txt");
        } catch (InvalidPathException ex) {
            throw new MapParseException("非法的地图文件路径: " + mapId, ex);
        }
        if (Files.isRegularFile(externalFile)) {
            return loadFromFile(externalFile);
        }

        // 第二阶段：外部文件不存在时，回退至类路径/JAR 内置的默认地图资源。
        String resourcePath = CLASSPATH_PREFIX + normalizedId + ".txt";
        try (InputStream inputStream = resourceClassLoader.getResourceAsStream(resourcePath)) {
            if (inputStream != null) {
                List<String> lines = readAllLines(inputStream);
                return parseLines(normalizedId, resolveDisplayName(normalizedId), lines);
            }
        } catch (IOException ex) {
            throw new MapParseException("读取内置地图资源失败: " + resourcePath, ex);
        }

        throw new MapParseException("未找到地图文件（已依次检查外部路径 " + externalFile + " 与内置资源 /" + resourcePath + "）");
    }

    /**
     * 安全加载指定地图；若外部文件或内置资源缺失/损坏，则记录错误并自动回退至内置默认地图 {@code 01_crossfire}。
     *
     * @param mapId 期望加载的地图标识，可为 {@code null}
     * @return 成功加载的地图或兜底默认地图，永不返回 {@code null}
     */
    public ArenaMap loadOrDefault(String mapId) {
        if (mapId != null && !mapId.isBlank()) {
            try {
                return loadById(mapId);
            } catch (MapParseException ex) {
                System.err.println("[TextMapLoader] 加载地图 '" + mapId + "' 失败，已自动回退至默认地图: " + ex.getMessage());
            }
        }
        return buildFallbackMap();
    }

    /**
     * 从指定的本地纯文本文件读取并解析战术地图。
     *
     * @param filePath 本地地图文件路径，不能为空
     * @return 解析完成的不可变战场地图
     * @throws MapParseException 如果路径为空、文件无法读取或内容不满足 24×15 地图契约
     */
    @Override
    public ArenaMap loadFromFile(Path filePath) throws MapParseException {
        if (filePath == null) {
            throw new MapParseException("地图文件路径不能为空");
        }
        if (!Files.isRegularFile(filePath)) {
            throw new MapParseException("地图文件不存在或不是普通文件: " + filePath);
        }

        String fileName = filePath.getFileName().toString();
        String mapId = stripTxtExtension(fileName);
        try {
            List<String> lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
            return parseLines(mapId, resolveDisplayName(mapId), lines);
        } catch (IOException ex) {
            throw new MapParseException("读取地图文件失败: " + filePath, ex);
        }
    }

    /**
     * 列出当前外部目录与内置默认地图合并后的全部可用地图标识（按字典序升序去重）。
     *
     * @return 不可变的地图标识列表
     */
    @Override
    public List<String> listAvailableMapIds() {
        Set<String> ids = new TreeSet<>(BUILTIN_DISPLAY_NAMES.keySet());
        if (Files.isDirectory(externalMapsDirectory)) {
            try (Stream<Path> stream = Files.list(externalMapsDirectory)) {
                stream.filter(Files::isRegularFile)
                        .map(path -> path.getFileName().toString())
                        .filter(name -> name.endsWith(".txt"))
                        .map(TextMapLoader::stripTxtExtension)
                        .filter(id -> !id.isBlank())
                        .forEach(ids::add);
            } catch (IOException ex) {
                System.err.println("[TextMapLoader] 扫描外部地图目录失败，仅返回内置地图列表: " + ex.getMessage());
            }
        }
        return List.copyOf(ids);
    }

    /**
     * 将原始文本行解析并严格校验为不可变的 {@link ArenaMap} 实例。
     * 支持将空格字符规范化为可通行空地 {@code '.'}，并校验尺寸、非法字符、外圈封墙与双方唯一出生点。
     *
     * @param mapId 地图唯一标识，不能为空或空白
     * @param displayName 地图展示名称，不能为空或空白
     * @param rawLines 从文件或资源读取的原始行列表，不能为空
     * @return 解析完成的不可变战场地图
     * @throws MapParseException 如果任一格式规则不满足
     */
    public static ArenaMap parseLines(String mapId, String displayName, List<String> rawLines)
            throws MapParseException {
        if (mapId == null || mapId.isBlank()) {
            throw new MapParseException("地图标识不能为空");
        }
        if (displayName == null || displayName.isBlank()) {
            throw new MapParseException("地图展示名称不能为空");
        }
        if (rawLines == null) {
            throw new MapParseException("地图内容行列表不能为空");
        }

        // 仅去除文件末尾可能多出的纯空行，先判空再判断空串以避免末行为 null 时提前抛出 NPE。
        List<String> trimmedLines = new ArrayList<>(rawLines);
        while (!trimmedLines.isEmpty()) {
            String lastLine = trimmedLines.get(trimmedLines.size() - 1);
            if (lastLine == null || !lastLine.isEmpty()) {
                break;
            }
            trimmedLines.remove(trimmedLines.size() - 1);
        }

        int expectedRows = GameConfig.GRID_ROWS;
        int expectedColumns = GameConfig.GRID_COLUMNS;
        int tileSize = GameConfig.TILE_SIZE;

        if (trimmedLines.size() != expectedRows) {
            throw new MapParseException(
                    "地图 '" + mapId + "' 行数错误：期望 " + expectedRows + " 行，实际 " + trimmedLines.size() + " 行"
            );
        }

        List<String> normalizedRows = new ArrayList<>(expectedRows);
        List<RectBounds> walls = new ArrayList<>();
        List<Vector2D> extraEnemies = new ArrayList<>();
        List<Vector2D> powerUps = new ArrayList<>();
        List<Vector2D> openFloors = new ArrayList<>();
        Vector2D playerOneSpawn = null;
        Vector2D playerTwoSpawn = null;

        for (int row = 0; row < expectedRows; row++) {
            String rawLine = trimmedLines.get(row);
            if (rawLine == null) {
                throw new MapParseException("地图 '" + mapId + "' 第 " + (row + 1) + " 行为 null");
            }
            // 兼容带 UTF-8 BOM 的文本文件首行，防止首字符被误判为非法符号。
            if (row == 0 && !rawLine.isEmpty() && rawLine.charAt(0) == '\uFEFF') {
                rawLine = rawLine.substring(1);
            }
            if (rawLine.length() != expectedColumns) {
                throw new MapParseException(
                        "地图 '" + mapId + "' 第 " + (row + 1) + " 行列数错误：期望 "
                                + expectedColumns + " 列，实际 " + rawLine.length() + " 列"
                );
            }

            StringBuilder normalizedRow = new StringBuilder(expectedColumns);
            for (int col = 0; col < expectedColumns; col++) {
                char symbol = rawLine.charAt(col);
                if (symbol == ' ') {
                    symbol = '.';
                }

                boolean onPerimeter = row == 0 || row == expectedRows - 1
                        || col == 0 || col == expectedColumns - 1;
                if (onPerimeter && symbol != '#') {
                    throw new MapParseException(
                            "地图 '" + mapId + "' 外圈边界必须全部为墙体 '#'，违规位置：第 "
                                    + (row + 1) + " 行第 " + (col + 1) + " 列（符号 '" + symbol + "'）"
                    );
                }

                Vector2D center = ArenaMap.tileCenter(col, row, tileSize);
                switch (symbol) {
                    case '#' -> walls.add(new RectBounds(col * (double) tileSize, row * (double) tileSize, tileSize, tileSize));
                    case '.' -> openFloors.add(center);
                    case '1' -> {
                        if (playerOneSpawn != null) {
                            throw new MapParseException("地图 '" + mapId + "' 存在多个玩家 1 出生点 '1'");
                        }
                        playerOneSpawn = center;
                    }
                    case '2' -> {
                        if (playerTwoSpawn != null) {
                            throw new MapParseException("地图 '" + mapId + "' 存在多个玩家 2/主敌人出生点 '2'");
                        }
                        playerTwoSpawn = center;
                    }
                    case 'E' -> extraEnemies.add(center);
                    case 'P' -> powerUps.add(center);
                    default -> throw new MapParseException(
                            "地图 '" + mapId + "' 第 " + (row + 1) + " 行第 " + (col + 1)
                                    + " 列包含非法字符 '" + symbol + "'（仅允许 # . 空格 1 2 E P）"
                    );
                }
                normalizedRow.append(symbol);
            }
            normalizedRows.add(normalizedRow.toString());
        }

        if (playerOneSpawn == null) {
            throw new MapParseException("地图 '" + mapId + "' 缺少玩家 1 出生点 '1'");
        }
        if (playerTwoSpawn == null) {
            throw new MapParseException("地图 '" + mapId + "' 缺少玩家 2/主敌人出生点 '2'");
        }

        return new ArenaMap(
                mapId,
                displayName,
                expectedColumns,
                expectedRows,
                tileSize,
                normalizedRows,
                walls,
                playerOneSpawn,
                playerTwoSpawn,
                extraEnemies,
                powerUps,
                openFloors
        );
    }

    /**
     * 规范化并校验地图标识，采用白名单字符集拦截 Windows/Linux 非法路径字符与路径穿越。
     *
     * @param rawMapId 原始地图标识
     * @return 规范化后的安全地图标识
     * @throws MapParseException 如果标识为空或包含字母、数字、下划线、短横线之外的字符
     */
    private static String normalizeMapId(String rawMapId) throws MapParseException {
        if (rawMapId == null || rawMapId.isBlank()) {
            throw new MapParseException("地图标识不能为空");
        }
        String trimmed = stripTxtExtension(rawMapId.trim());
        if (!VALID_MAP_ID_PATTERN.matcher(trimmed).matches()) {
            throw new MapParseException("非法的地图标识（仅允许字母、数字、下划线与短横线）: " + rawMapId);
        }
        return trimmed;
    }

    /**
     * 去除文件名末尾的 {@code .txt} 扩展名。
     *
     * @param fileName 文件名或地图标识
     * @return 去除 {@code .txt} 后的纯标识
     */
    private static String stripTxtExtension(String fileName) {
        if (fileName.endsWith(".txt")) {
            return fileName.substring(0, fileName.length() - 4);
        }
        return fileName;
    }

    /**
     * 根据地图标识解析对应的中文展示名；未知自定义地图直接返回其标识。
     *
     * @param mapId 地图标识
     * @return 地图展示名称
     */
    private static String resolveDisplayName(String mapId) {
        return BUILTIN_DISPLAY_NAMES.getOrDefault(mapId, mapId);
    }

    /**
     * 使用 UTF-8 编码从输入流读取全部文本行。
     *
     * @param inputStream 字节输入流
     * @return 文本行列表
     * @throws IOException 如果读取流发生 I/O 异常
     */
    private static List<String> readAllLines(InputStream inputStream) throws IOException {
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
        }
        return lines;
    }

    /**
     * 从代码内置兜底网格构造默认战场地图。
     *
     * @return 内置兜底默认地图
     */
    private static ArenaMap buildFallbackMap() {
        try {
            return parseLines(FALLBACK_MAP_ID, resolveDisplayName(FALLBACK_MAP_ID), FALLBACK_GRID_ROWS);
        } catch (MapParseException ex) {
            throw new IllegalStateException("内置兜底默认地图定义异常", ex);
        }
    }
}
