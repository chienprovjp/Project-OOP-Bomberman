package bomberman.model;

import bomberman.ai.AStarStrategy;
import bomberman.ai.BFSStrategy;
import bomberman.ai.MoveStrategy;
import bomberman.ai.RandomStrategy;
import bomberman.component.Difficulty;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Factory Method Pattern (Mẫu Nhà máy khởi tạo):
 * Tập trung toàn bộ logic khởi tạo các loài quái vật (Ballom, Oneal, Ghost),
 * tính toán vị trí sinh an toàn và tự động gắn MoveStrategy (Random / BFS / A*)
 * tương ứng với từng cấp độ khó.
 */
public final class EnemyFactory {
    public enum EnemyType {
        BALLOM,
        ONEAL,
        GHOST
    }

    private static final int ENEMY_SIZE = 44;

    private EnemyFactory() {
    }

    /**
     * Factory Method tạo một đối tượng Enemy cụ thể và gắn sẵn chiến lược AI phù hợp.
     */
    public static Enemy createEnemy(EnemyType type, int spawnX, int spawnY, Difficulty difficulty) {
        Difficulty safeDiff = (difficulty != null) ? difficulty : Difficulty.NORMAL;
        Enemy enemy = switch (type) {
            case ONEAL -> new Oneal(spawnX, spawnY);
            case GHOST -> new Ghost(spawnX, spawnY);
            case BALLOM -> new Ballom(spawnX, spawnY);
        };
        enemy.setMoveStrategy(createStrategyFor(type, safeDiff));
        return enemy;
    }

    /**
     * Tạo danh sách quái vật cân bằng cho một màn chơi cụ thể:
     * - Giới hạn Ghost tối đa 1 con (màn 4-6 hoặc màn 3 Khó) và 2 con (màn 7-9).
     * - Ưu tiên sinh Ghost cách điểm xuất phát (1, 1) ít nhất 6 ô, các quái khác ít nhất 4 ô.
     */
    public static List<Enemy> createEnemiesForLevel(GameMap map, int level, int count, Difficulty difficulty) {
        List<Enemy> spawnedEnemies = new ArrayList<>();
        if (map == null || count <= 0) {
            return spawnedEnemies;
        }

        Difficulty safeDiff = (difficulty != null) ? difficulty : Difficulty.NORMAL;
        int mapRows = map.getRows();
        int mapCols = map.getCols();

        List<Point> validSpots = new ArrayList<>();
        for (int r = 1; r < mapRows - 1; r++) {
            for (int c = 1; c < mapCols - 1; c++) {
                if (map.getTile(r, c) == GameMap.GRASS) {
                    int distFromSpawn = Math.abs(r - 1) + Math.abs(c - 1);
                    if (distFromSpawn >= 4) {
                        validSpots.add(new Point(c, r));
                    }
                }
            }
        }

        Collections.shuffle(validSpots, new Random());

        int maxGhosts = 0;
        if (level >= 7) {
            maxGhosts = 2;
        } else if (level >= 4 || (level == 3 && safeDiff == Difficulty.HARD)) {
            maxGhosts = 1;
        }

        List<Point> ghostSpots = new ArrayList<>();
        List<Point> normalSpots = new ArrayList<>();
        for (Point pt : validSpots) {
            int distFromSpawn = Math.abs(pt.y - 1) + Math.abs(pt.x - 1);
            if (ghostSpots.size() < maxGhosts && distFromSpawn >= 6) {
                ghostSpots.add(pt);
            } else {
                normalSpots.add(pt);
            }
        }
        while (ghostSpots.size() < maxGhosts && !normalSpots.isEmpty()) {
            ghostSpots.add(normalSpots.remove(0));
        }

        for (Point pt : ghostSpots) {
            int spawnX = pt.x * GameMap.TILE_SIZE + (GameMap.TILE_SIZE - ENEMY_SIZE) / 2;
            int spawnY = pt.y * GameMap.TILE_SIZE + (GameMap.TILE_SIZE - ENEMY_SIZE) / 2;
            spawnedEnemies.add(createEnemy(EnemyType.GHOST, spawnX, spawnY, safeDiff));
        }

        int remainingCount = Math.max(0, count - spawnedEnemies.size());
        int spawnedNormal = 0;
        for (Point pt : normalSpots) {
            if (spawnedNormal >= remainingCount) break;
            int spawnX = pt.x * GameMap.TILE_SIZE + (GameMap.TILE_SIZE - ENEMY_SIZE) / 2;
            int spawnY = pt.y * GameMap.TILE_SIZE + (GameMap.TILE_SIZE - ENEMY_SIZE) / 2;

            boolean spawnOneal = (level >= 3 || (level == 2 && safeDiff == Difficulty.HARD))
                    && (spawnedNormal % 2 == 1);
            EnemyType type = spawnOneal ? EnemyType.ONEAL : EnemyType.BALLOM;
            spawnedEnemies.add(createEnemy(type, spawnX, spawnY, safeDiff));
            spawnedNormal++;
        }

        return spawnedEnemies;
    }

    private static MoveStrategy createStrategyFor(EnemyType type, Difficulty difficulty) {
        return switch (type) {
            case ONEAL -> switch (difficulty) {
                case EASY   -> new BFSStrategy(6);
                case NORMAL -> new AStarStrategy(9, true);
                case HARD   -> new AStarStrategy(Integer.MAX_VALUE, true);
            };
            case GHOST -> switch (difficulty) {
                case EASY, NORMAL -> new RandomStrategy();
                case HARD         -> new BFSStrategy(4);
            };
            case BALLOM -> switch (difficulty) {
                case EASY   -> new RandomStrategy();
                case NORMAL -> new BFSStrategy(6);
                case HARD   -> new AStarStrategy(8, true);
            };
        };
    }
}
