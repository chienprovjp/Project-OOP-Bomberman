package bomberman.ui;

import bomberman.ai.AStarStrategy;
import bomberman.ai.BFSStrategy;
import bomberman.ai.MoveStrategy;
import bomberman.ai.RandomStrategy;
import bomberman.component.Difficulty;
import bomberman.component.GameState;
import bomberman.model.Ballom;
import bomberman.model.Bomb;
import bomberman.model.Enemy;
import bomberman.model.Explosion;
import bomberman.model.GameMap;
import bomberman.model.Ghost;
import bomberman.model.Item;
import bomberman.model.MapData;
import bomberman.model.MapEffect;
import bomberman.model.Oneal;
import bomberman.model.Player;
import bomberman.model.Portal;
import bomberman.sound.SoundManager;
import bomberman.util.GameSaveData;
import bomberman.util.ResourceLoader;
import bomberman.util.SaveManager;

import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class GamePanel extends JPanel {
    private GameMap map;
    private final MapEffect mapEffect = new MapEffect();
    private Player player;
    private Menu menu;
    private GameState state = GameState.MENU;
    private Timer gameTimer;
    private int level = 1;
    private int score = 0;
    private int lives = 3;
    private int highScore = 0;
    private Difficulty difficulty = Difficulty.NORMAL;
    private final BufferedImage lifeIcon = ResourceLoader.loadImage("life.png");

    // Danh sách bom, vụ nổ, kẻ địch và vật phẩm
    private List<Bomb> bombs = new ArrayList<>();
    private List<Explosion> explosions = new ArrayList<>();
    private List<Enemy> enemies = new ArrayList<>();
    private List<Item> items = new ArrayList<>();
    private Portal portal = null; // Cổng qua màn (xuất hiện sau khi diệt hết quái)
    private int lastEnemyX = -1;
    private int lastEnemyY = -1;

    private int maxBombs = 1; // Số lượng bom tối đa đặt cùng lúc
    private int bombRadius = 1; // Bán kính nổ (1 ô)
    private int invulnerableTimer = 0; // Bộ đếm thời gian bất tử sau khi hồi sinh
    private String notificationText = ""; // Thông báo khi nhặt được item
    private int notificationTimer = 0;

    public GamePanel() {
        this.map = new GameMap();
        this.player = new Player(0, 0);
        this.player.reset(getPlayerSpawnX(), getPlayerSpawnY());
        this.menu = new Menu();

        // Đọc tiến trình và kỷ lục cũ từ ổ cứng lên
        GameSaveData savedData = SaveManager.loadProgress();
        this.level = Math.max(1, savedData.getLevel());
        this.score = Math.max(0, savedData.getScore());
        this.lives = (savedData.getLives() > 0) ? savedData.getLives() : this.difficulty.getInitialLives();
        this.highScore = savedData.getHighScore();

        // Chuẩn độ phân giải HD 1280x720 khớp tỷ lệ 16:9 với hình nền Bản đồ Overworld
        setPreferredSize(new Dimension(1280, 720));
        setBackground(Color.BLACK);
        setFocusable(true);

        setupEventHandlers();
        spawnEnemies(3);

        // Vòng lặp game (~60 FPS)
        gameTimer = new Timer(16, e -> {
            if (state == GameState.PLAYING) {
                updateGameLogic();
            }
            menu.tick();
            repaint();
        });
        gameTimer.start();
    }

    private void updateGameLogic() {
        if (state != GameState.PLAYING)
            return;

        mapEffect.updateParticles(map.getWidthInPixels(), map.getHeightInPixels());
        player.update();

        if (mapEffect.isPlayerFrozen()) {
            mapEffect.tickFreezeTimer();
        } else {
            player.move(map, bombs);
        }

        if (invulnerableTimer > 0) {
            invulnerableTimer--;
        }

        MapEffect.HazardEvent hazardEvent = mapEffect.updateHazardsAfterPlayerMove(
                level, map, player, invulnerableTimer > 0);
        if (hazardEvent == MapEffect.HazardEvent.FROZEN) {
            setNotification("BẠN ĐÃ BỊ ĐÓNG BĂNG!");
        } else if (hazardEvent == MapEffect.HazardEvent.LAVA_HIT) {
            handlePlayerDamage(false);
            if (state != GameState.PLAYING)
                return;
        }

        // 1. Cập nhật danh sách Bom
        Iterator<Bomb> bombIt = bombs.iterator();
        while (bombIt.hasNext()) {
            Bomb b = bombIt.next();
            b.update();
            b.checkPlayerExit(player);

            if (b.isExploded()) {
                explosions.add(new Explosion(b.getTileCol(), b.getTileRow(), b.getRadius(), map, items));
                SoundManager.playExplosion();
                bombIt.remove();
            }
        }

        // 2. Cập nhật danh sách Vụ nổ (Explosions)
        Iterator<Explosion> expIt = explosions.iterator();
        while (expIt.hasNext()) {
            Explosion exp = expIt.next();
            exp.update();

            // Kiểm tra lửa thiêu trúng Player
            if (invulnerableTimer <= 0 && exp.hitsEntity(player)) {
                handlePlayerDamage(true);
                if (state != GameState.PLAYING)
                    return;
            }

            // Kiểm tra lửa thiêu trúng Kẻ địch
            for (Enemy enemy : enemies) {
                if (enemy.isAlive() && exp.hitsEntity(enemy)) {
                    enemy.kill();
                    lastEnemyX = enemy.getX();
                    lastEnemyY = enemy.getY();
                    int reward = (int) (enemy.getScoreReward() * difficulty.getScoreMultiplier());
                    score += reward;
                    if (score > highScore) {
                        highScore = score;
                    }

                    // Cơ chế 2: Rơi Item ngẫu nhiên khi diệt quái (tùy theo độ khó)
                    if (Math.random() < difficulty.getEnemyDropRate()) {
                        int tileCol = (enemy.getX() + enemy.getWidth() / 2) / GameMap.TILE_SIZE;
                        int tileRow = (enemy.getY() + enemy.getHeight() / 2) / GameMap.TILE_SIZE;
                        if (map.getTile(tileRow, tileCol) == GameMap.GRASS) {
                            items.add(Item.createRandomItem(tileCol * GameMap.TILE_SIZE, tileRow * GameMap.TILE_SIZE, difficulty));
                        }
                    }
                }
            }

            // Kiểm tra tia lửa thiêu rụi Item trên đất (Luật chuẩn Bomberman - chỉ cháy khi đã hết thời gian bảo vệ)
            Iterator<Item> itemBurnIt = items.iterator();
            while (itemBurnIt.hasNext()) {
                Item it = itemBurnIt.next();
                if (it.canBeBurned() && exp.hitsEntity(it)) {
                    itemBurnIt.remove();
                }
            }

            if (exp.isFinished()) {
                expIt.remove();
            }
        }

        // 3. Cập nhật danh sách Kẻ địch (Enemies)
        Iterator<Enemy> enemyIt = enemies.iterator();
        while (enemyIt.hasNext()) {
            Enemy enemy = enemyIt.next();
            enemy.update();
            if (enemy.isAlive()) {
                enemy.move(map, bombs, player);
                // Kẻ địch chạm vào Player
                if (invulnerableTimer <= 0 && enemy.intersects(player)) {
                    handlePlayerDamage(true);
                    if (state != GameState.PLAYING)
                        return;
                }
            } else if (enemy.isDeathFinished()) {
                enemyIt.remove();
            }
        }

        // 4. Cập nhật danh sách Item (Nhặt vật phẩm)
        Iterator<Item> itemIt = items.iterator();
        while (itemIt.hasNext()) {
            Item item = itemIt.next();
            item.update();
            if (item.intersects(player)) {
                item.applyEffect(player, this);
                SoundManager.playPickup();
                setNotification("NHẬN ĐƯỢC: " + item.getItemName());
                itemIt.remove();
            }
        }

        if (notificationTimer > 0) {
            notificationTimer--;
        }

        // 5. Kiểm tra điều kiện mở cổng: Đã tiêu diệt hết kẻ địch!
        if (enemies.isEmpty()) {
            if (portal == null) {
                int pCol, pRow;
                if (lastEnemyX >= 0 && lastEnemyY >= 0) {
                    pCol = (lastEnemyX + 16) / GameMap.TILE_SIZE;
                    pRow = (lastEnemyY + 16) / GameMap.TILE_SIZE;
                } else {
                    pCol = map.getCols() - 2;
                    pRow = map.getRows() - 2;
                }
                // Đảm bảo cổng luôn đặt trên ô cỏ trống (không nằm dưới gạch/tường/rào cản)
                if (pRow <= 0 || pRow >= map.getRows() - 1 || pCol <= 0 || pCol >= map.getCols() - 1
                        || map.getTile(pRow, pCol) != GameMap.GRASS) {
                    pCol = 1;
                    pRow = 1;
                }
                portal = new Portal(pCol * GameMap.TILE_SIZE, pRow * GameMap.TILE_SIZE);
                SoundManager.playPortalOpen();
                setNotification("ĐÃ DIỆT HẾT QUÁI! HÃY BƯỚC VÀO CỔNG ĐỂ QUA MÀN!");
            } else {
                portal.update();
                // Người chơi bước vào cổng -> Kích hoạt qua màn / chiến thắng!
                if (player.intersects(portal)) {
                    triggerVictory();
                }
            }
        }
    }

    /**
     * Đặt bom tại vị trí ô gạch mà Player đang đứng.
     */
    private void placeBomb() {
        if (bombs.size() >= maxBombs)
            return;

        int pCol = (player.getX() + player.getWidth() / 2) / GameMap.TILE_SIZE;
        int pRow = (player.getY() + player.getHeight() / 2) / GameMap.TILE_SIZE;

        // Không đặt 2 quả bom cùng một ô
        for (Bomb b : bombs) {
            if (b.getTileCol() == pCol && b.getTileRow() == pRow) {
                return;
            }
        }

        bombs.add(new Bomb(pCol, pRow, bombRadius));
        player.triggerPlaceBombAnimation();
        SoundManager.playBombPlace();
    }

    /**
     * Xử lý khi Player trúng lửa hoặc chạm phải kẻ địch.
     */
    private void handlePlayerDamage() {
        handlePlayerDamage(true);
    }

    private void handlePlayerDamage(boolean respawnAtStart) {
        if (state != GameState.PLAYING)
            return;

        mapEffect.clearFreeze();
        lives = Math.max(0, lives - 1);
        if (lives <= 0) {
            triggerGameOver();
        } else {
            SoundManager.playPlayerHurt();
            invulnerableTimer = 90; // ~1.5 giây bất tử nhấp nháy
            if (difficulty.isResetItemsOnDeath()) {
                this.maxBombs = 1;
                this.bombRadius = 1;
                this.player.resetSpeed();
                setNotification("CHẾ ĐỘ KHÓ: MẤT 1 MẠNG - RỚT SẠCH VẬT PHẨM!");
            }
            if (respawnAtStart) {
                player.reset(getPlayerSpawnX(), getPlayerSpawnY());
            }
        }
    }

    /**
     * Kích hoạt trạng thái Game Over và lưu điểm kỷ lục.
     */
    public void triggerGameOver() {
        player.stopMoving();
        this.lives = 0;
        SoundManager.playGameOver();
        // Hết mạng -> lưu điểm kỷ lục, kết thúc ván chơi dở dang (ongoing = false)
        SaveManager.saveProgress(1, 0, this.difficulty.getInitialLives(), highScore, false);
        this.state = GameState.GAME_OVER;
        setCursor(Cursor.getDefaultCursor());
    }

    /**
     * Kích hoạt trạng thái Chiến Thắng (Victory).
     */
    public void triggerVictory() {
        player.stopMoving();
        bombs.clear();
        explosions.clear();
        SoundManager.playVictory();
        if (score > highScore) {
            highScore = score;
        }

        boolean isFinal = (level >= MapData.LEVEL_COUNT);
        // Nếu đã hoàn thành màn cuối -> ongoing = false; nếu chưa thì ongoing = true
        SaveManager.saveProgress(level, score, lives, highScore, !isFinal);

        this.state = GameState.VICTORY;
        setCursor(Cursor.getDefaultCursor());
    }

    /**
     * Tiếp tục ván chơi dở dang từ file lưu (Continue Game)
     */
    public void continueSavedGame() {
        GameSaveData data = SaveManager.loadProgress();
        this.level = Math.max(1, data.getLevel());
        this.score = Math.max(0, data.getScore());
        this.lives = data.getLives() > 0 ? data.getLives() : 3;
        this.highScore = data.getHighScore();

        map.loadLevel(this.level);
        resetMapEffect();
        bombs.clear();
        explosions.clear();
        items.clear();
        portal = null;
        lastEnemyX = -1;
        lastEnemyY = -1;
        notificationTimer = 0;
        player.reset(getPlayerSpawnX(), getPlayerSpawnY());
        spawnEnemies(2 + this.level);
        this.state = GameState.PLAYING;
        setCursor(Cursor.getDefaultCursor());
        System.out.println(
                "[GamePanel] Tiếp tục chơi: Màn " + this.level + " | Điểm: " + this.score + " | Mạng: " + this.lives);
    }

    /**
     * Mở màn hình chọn màn để bắt đầu ván mới hoàn toàn
     */
    public void startNewGame() {
        setState(GameState.LEVEL_SELECT);
    }

    /**
     * Bắt đầu một màn chơi với độ khó cụ thể.
     */
    public void startLevelWithDifficulty(int chosenLevel, Difficulty diff) {
        this.difficulty = (diff != null) ? diff : Difficulty.NORMAL;
        this.score = 0;
        this.lives = this.difficulty.getInitialLives();
        this.maxBombs = 1;
        this.bombRadius = 1;
        player.resetSpeed();
        startLevel(chosenLevel);
        setNotification("BẮT ĐẦU: MÀN " + chosenLevel + " - ĐỘ KHÓ: " + this.difficulty.getDisplayName());
    }

    /**
     * Bắt đầu một màn chơi mới từ đầu (reset điểm về 0, mạng theo độ khó)
     */
    public void startLevelFromBeginning(int chosenLevel) {
        this.level = chosenLevel;
        this.score = 0;
        this.lives = this.difficulty.getInitialLives();
        this.maxBombs = 1;
        this.bombRadius = 1;
        player.resetSpeed();
        map.loadLevel(chosenLevel, this.difficulty);
        resetMapEffect();
        bombs.clear();
        explosions.clear();
        items.clear();
        portal = null;
        lastEnemyX = -1;
        lastEnemyY = -1;
        notificationTimer = 0;
        player.reset(getPlayerSpawnX(), getPlayerSpawnY());
        spawnEnemies(2 + chosenLevel);
        // Lưu tiến trình bắt đầu
        SaveManager.saveProgress(chosenLevel, 0, this.lives, highScore, true);
        this.state = GameState.PLAYING;
        setCursor(Cursor.getDefaultCursor());
        requestFocusInWindow();
    }

    /**
     * Bắt đầu màn chơi được chọn (giữ nguyên điểm và mạng hiện có, đảm bảo mạng > 0)
     */
    public void startLevel(int chosenLevel) {
        if (this.lives <= 0) {
            this.lives = this.difficulty.getInitialLives();
        }
        this.level = chosenLevel;
        map.loadLevel(chosenLevel, this.difficulty);
        resetMapEffect();
        bombs.clear();
        explosions.clear();
        items.clear();
        portal = null;
        lastEnemyX = -1;
        lastEnemyY = -1;
        notificationTimer = 0;
        player.reset(getPlayerSpawnX(), getPlayerSpawnY());
        spawnEnemies(2 + chosenLevel);
        this.state = GameState.PLAYING;
        setCursor(Cursor.getDefaultCursor());
        requestFocusInWindow();
    }

    /**
     * Chuyển sang màn tiếp theo khi chiến thắng
     */
    public void nextLevel() {
        if (level < MapData.LEVEL_COUNT) {
            this.level++;
            // Nếu ở chế độ Khó: Reset toàn bộ chỉ số item đã nhặt (qua màn là mới tinh)
            if (difficulty.isResetItemsOnNextLevel()) {
                this.maxBombs = 1;
                this.bombRadius = 1;
                this.player.resetSpeed();
                setNotification("CHẾ ĐỘ KHÓ: QUA MÀN LÀ MỚI TINH (RESET CHỈ SỐ)!");
            } else {
                setNotification("QUA MÀN " + this.level + "! GIỮ NGUYÊN CHỈ SỐ!");
            }
            map.loadLevel(this.level, this.difficulty);
            resetMapEffect();
            bombs.clear();
            explosions.clear();
            items.clear();
            portal = null;
            lastEnemyX = -1;
            lastEnemyY = -1;
            player.reset(getPlayerSpawnX(), getPlayerSpawnY());
            spawnEnemies(2 + this.level);
            // Lưu ngay khi vừa bước sang màn mới
            SaveManager.saveProgress(level, score, lives, highScore, true);
            this.state = GameState.PLAYING;
            setCursor(Cursor.getDefaultCursor());
        } else {
            restartGame();
        }
    }

    private void resetMapEffect() {
        mapEffect.reset(level, map.getWidthInPixels(), map.getHeightInPixels());
    }

    /**
     * Chơi lại màn hiện tại (hoặc lùi màn theo cơ chế phạt nếu chơi lại từ Game Over):
     * - EASY: Chơi lại ngay tại ải vừa thua.
     * - NORMAL: Lùi về ải đầu tiên của vùng địa hình đó (1, 4, hoặc 7).
     * - HARD: Reset toàn bộ về Màn 1.
     */
    public void restartCurrentLevel() {
        boolean fromGameOver = (state == GameState.GAME_OVER);
        int oldLevel = this.level;
        if (fromGameOver) {
            this.level = this.difficulty.getRespawnLevel(this.level);
            this.score = 0;
        }
        this.lives = this.difficulty.getInitialLives();
        this.maxBombs = 1;
        this.bombRadius = 1;
        this.player.resetSpeed();

        startLevel(this.level);

        if (fromGameOver && this.difficulty == Difficulty.NORMAL && this.level != oldLevel) {
            setNotification("GAME OVER! CHẾ ĐỘ THƯỜNG: LÙI VỀ ẢI ĐẦU VÙNG (MÀN " + this.level + ")");
        } else if (fromGameOver && this.difficulty == Difficulty.HARD) {
            setNotification("GAME OVER! CHẾ ĐỘ KHÓ: RESET VỀ MÀN 1!");
        } else {
            setNotification("CHƠI LẠI MÀN " + this.level + ": HỒI PHỤC " + this.lives + " MẠNG!");
        }
        SaveManager.saveProgress(this.level, this.score, this.lives, highScore, true);
    }

    /**
     * Chơi lại game từ Màn 1 (reset mạng và điểm)
     */
    public void restartGame() {
        startLevelFromBeginning(1);
    }

    /**
     * Sinh ngẫu nhiên kẻ địch (Ballom, Oneal, Ghost) tại các vị trí cỏ an toàn,
     * cách người chơi ít nhất 4 ô và gán Strategy tìm đường (Random / BFS / A*) theo Độ khó.
     */
    private void spawnEnemies(int count) {
        enemies.clear();
        int mapRows = map.getRows();
        int mapCols = map.getCols();

        List<java.awt.Point> validSpots = new ArrayList<>();
        for (int r = 1; r < mapRows - 1; r++) {
            for (int c = 1; c < mapCols - 1; c++) {
                if (map.getTile(r, c) == GameMap.GRASS) {
                    int distFromSpawn = Math.abs(r - 1) + Math.abs(c - 1);
                    if (distFromSpawn >= 4) {
                        validSpots.add(new java.awt.Point(c, r));
                    }
                }
            }
        }

        // Xáo trộn ngẫu nhiên để quái vật rải đều khắp các góc bản đồ
        java.util.Collections.shuffle(validSpots, new java.util.Random());

        // Giới hạn số lượng Ghost (mỗi màn chỉ 1-2 con để giữ cân bằng)
        int maxGhosts = 0;
        if (level >= 7) {
            maxGhosts = 2;
        } else if (level >= 4 || (level == 3 && difficulty == Difficulty.HARD)) {
            maxGhosts = 1;
        }

        // Ưu tiên chọn các điểm xa spawn (>= 6 ô) dành riêng cho Ghost để người chơi an toàn đầu ván
        List<java.awt.Point> ghostSpots = new ArrayList<>();
        List<java.awt.Point> normalSpots = new ArrayList<>();
        for (java.awt.Point pt : validSpots) {
            int distFromSpawn = Math.abs(pt.y - 1) + Math.abs(pt.x - 1);
            if (ghostSpots.size() < maxGhosts && distFromSpawn >= 6) {
                ghostSpots.add(pt);
            } else {
                normalSpots.add(pt);
            }
        }
        // Fallback nếu map quá nhỏ không đủ ô cách >= 6 ô
        while (ghostSpots.size() < maxGhosts && !normalSpots.isEmpty()) {
            ghostSpots.add(normalSpots.remove(0));
        }

        int enemySize = 44;
        for (java.awt.Point pt : ghostSpots) {
            int spawnX = pt.x * GameMap.TILE_SIZE + (GameMap.TILE_SIZE - enemySize) / 2;
            int spawnY = pt.y * GameMap.TILE_SIZE + (GameMap.TILE_SIZE - enemySize) / 2;
            Enemy ghost = new Ghost(spawnX, spawnY);
            ghost.setMoveStrategy(createStrategyFor(ghost));
            enemies.add(ghost);
        }

        int remainingCount = Math.max(0, count - enemies.size());
        int spawnedNormal = 0;
        for (java.awt.Point pt : normalSpots) {
            if (spawnedNormal >= remainingCount) break;
            int spawnX = pt.x * GameMap.TILE_SIZE + (GameMap.TILE_SIZE - enemySize) / 2;
            int spawnY = pt.y * GameMap.TILE_SIZE + (GameMap.TILE_SIZE - enemySize) / 2;

            boolean spawnOneal = (level >= 3 || (level == 2 && difficulty == Difficulty.HARD))
                    && (spawnedNormal % 2 == 1);
            Enemy enemy = spawnOneal ? new Oneal(spawnX, spawnY) : new Ballom(spawnX, spawnY);
            enemy.setMoveStrategy(createStrategyFor(enemy));
            enemies.add(enemy);
            spawnedNormal++;
        }
    }

    private MoveStrategy createStrategyFor(Enemy enemy) {
        if (enemy instanceof Oneal) {
            return switch (difficulty) {
                case EASY   -> new BFSStrategy(6);
                case NORMAL -> new AStarStrategy(9, true);
                case HARD   -> new AStarStrategy(Integer.MAX_VALUE, true);
            };
        } else if (enemy instanceof Ghost) {
            return switch (difficulty) {
                case EASY, NORMAL -> new RandomStrategy();
                case HARD         -> new BFSStrategy(4);
            };
        }
        return switch (difficulty) {
            case EASY   -> new RandomStrategy();
            case NORMAL -> new BFSStrategy(6);
            case HARD   -> new AStarStrategy(8, true);
        };
    }

    private int getPlayerSpawnX() {
        return GameMap.TILE_SIZE + (GameMap.TILE_SIZE - player.getWidth()) / 2;
    }

    private int getPlayerSpawnY() {
        return GameMap.TILE_SIZE + (GameMap.TILE_SIZE - player.getHeight()) / 2;
    }

    private void setupEventHandlers() {
        // Xử lý bàn phím
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                switch (state) {
                    case MENU -> menu.handleMenuKeyPress(e, GamePanel.this);
                    case LEVEL_SELECT -> menu.handleLevelSelectKeyPress(e, GamePanel.this);
                    case GAME_OVER -> menu.handleGameOverKeyPress(e, GamePanel.this);
                    case VICTORY -> menu.handleVictoryKeyPress(e, GamePanel.this, level >= MapData.LEVEL_COUNT);
                    case HELP -> {
                        int code = e.getKeyCode();
                        if (code == KeyEvent.VK_ESCAPE || code == KeyEvent.VK_ENTER || code == KeyEvent.VK_SPACE) {
                            setState(GameState.MENU);
                        }
                    }
                    case PLAYING -> {
                        if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                            player.stopMoving();
                            setState(GameState.PAUSED);
                        } else if (e.getKeyCode() == KeyEvent.VK_R) {
                            restartCurrentLevel();
                        } else if (e.getKeyCode() == KeyEvent.VK_V) {
                            boolean nowMuted = SoundManager.toggleMute();
                            setNotification(nowMuted ? "ÂM THANH: ĐÃ TẮT [V]" : "ÂM THANH: ĐÃ BẬT [V]");
                        } else if (e.getKeyCode() == KeyEvent.VK_SPACE) {
                            placeBomb();
                        } else {
                            player.handleKeyPressed(e);
                        }
                    }
                    case PAUSED -> {
                        int code = e.getKeyCode();
                        if (code == KeyEvent.VK_ESCAPE) {
                            resumeGame();
                        } else if (code == KeyEvent.VK_R) {
                            restartCurrentLevel();
                        } else if (code == KeyEvent.VK_V) {
                            SoundManager.toggleMute();
                        } else if (code == KeyEvent.VK_M) {
                            returnToMenu();
                        }
                    }
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
                if (state == GameState.PLAYING) {
                    player.handleKeyReleased(e);
                }
            }
        });

        // Xử lý chuột (Click và Rê chuột hover)
        MouseAdapter mouseAdapter = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int mx = e.getX();
                int my = e.getY();
                menu.updateBounds(getWidth(), getHeight());
                switch (state) {
                    case MENU -> menu.handleMenuMouseMove(mx, my, GamePanel.this);
                    case LEVEL_SELECT -> menu.handleLevelSelectMouseMove(mx, my, GamePanel.this);
                    case GAME_OVER -> menu.handleGameOverMouseMove(mx, my, GamePanel.this);
                    case VICTORY -> menu.handleVictoryMouseMove(mx, my, GamePanel.this, level >= MapData.LEVEL_COUNT);
                    case HELP -> menu.handleHelpMouseMove(mx, my, GamePanel.this);
                    case PAUSED -> menu.handlePauseMouseMove(mx, my, GamePanel.this);
                    default -> setCursor(Cursor.getDefaultCursor());
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                int mx = e.getX();
                int my = e.getY();
                menu.updateBounds(getWidth(), getHeight());
                switch (state) {
                    case MENU -> menu.handleMenuMouseClick(mx, my, GamePanel.this);
                    case LEVEL_SELECT -> menu.handleLevelSelectMouseClick(mx, my, GamePanel.this);
                    case GAME_OVER -> menu.handleGameOverMouseClick(mx, my, GamePanel.this);
                    case VICTORY -> menu.handleVictoryMouseClick(mx, my, GamePanel.this, level >= MapData.LEVEL_COUNT);
                    case HELP -> menu.handleHelpMouseClick(mx, my, GamePanel.this);
                    case PAUSED -> menu.handlePauseMouseClick(mx, my, GamePanel.this);
                    default -> {
                    }
                }
            }
        };

        addMouseListener(mouseAdapter);
        addMouseMotionListener(mouseAdapter);
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);

        int width = getWidth();
        int height = getHeight();

        switch (state) {
            case MENU -> {
                if (menu.getBackgroundImage() == null) {
                    map.draw(g);
                }
                menu.drawMenu(g, width, height);
            }
            case LEVEL_SELECT -> {
                menu.drawLevelSelect(g, width, height);
            }
            case PLAYING, PAUSED, GAME_OVER, VICTORY -> {
                // Tự động căn giữa và co dãn linh hoạt (Auto-fit Viewport) để toàn bộ 9 màn chơi
                // (kể cả các màn kích thước lớn 17x17 như Màn 3, 7, 8, 9) luôn hiển thị 100% trọn vẹn
                // trong khung nhìn phía dưới HUD, không bao giờ bị cắt hay lọt quái ra ngoài.
                int hudHeight = 44;
                int availW = width - 24;
                int availH = height - hudHeight - 16;

                int mapW = map.getWidthInPixels();
                int mapH = map.getHeightInPixels();

                double scale = 1.0;
                if (mapW > availW || mapH > availH) {
                    scale = Math.min((double) availW / mapW, (double) availH / mapH);
                }

                int drawW = (int) (mapW * scale);
                int drawH = (int) (mapH * scale);
                int offsetX = (width - drawW) / 2;
                int offsetY = hudHeight + (availH - drawH) / 2;

                g.setColor(new Color(15, 23, 42));
                g.fillRect(0, 0, width, height);

                Graphics2D g2d = (Graphics2D) g.create();
                g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g2d.translate(offsetX, offsetY);
                if (scale != 1.0) {
                    g2d.scale(scale, scale);
                }

                // 1. Vẽ bản đồ (cỏ, tường đá, gạch, rào cản)
                map.draw(g2d);
                mapEffect.drawGroundHazards(g2d);

                // 1.5. Vẽ Cổng qua màn nếu đã mở (nằm trên cỏ, dưới chân người chơi)
                if (portal != null) {
                    portal.draw(g2d);
                }

                // 2. Vẽ Items trên mặt đất (Cơ chế 1 & 2)
                for (Item item : items) {
                    item.draw(g2d);
                }

                // 3. Vẽ Bombs
                for (Bomb b : bombs) {
                    b.draw(g2d);
                }

                // 4. Vẽ Vụ nổ
                for (Explosion exp : explosions) {
                    exp.draw(g2d);
                }

                // 5. Vẽ Kẻ địch
                for (Enemy enemy : enemies) {
                    enemy.draw(g2d);
                }

                // 6. Vẽ Player (nhấp nháy khi bất tử hoặc đóng băng)
                if (state != GameState.GAME_OVER) {
                    if (invulnerableTimer == 0 || (invulnerableTimer / 5) % 2 == 0) {
                        if (!mapEffect.drawFrozenPlayerIfActive(g2d, player)) {
                            player.draw(g2d);
                        }
                    }
                }
                // 7. Vẽ hiệu ứng hạt (Particles) trên cùng, tạo cảm giác lá rơi / bụi / tàn lửa
                mapEffect.drawParticles(g2d);
                g2d.dispose();

                // 8. HUD hiển thị thông tin
                drawHUD(g);

                // 9. Lớp phủ tương ứng với trạng thái
                if (state == GameState.PAUSED) {
                    menu.drawPause(g, width, height);
                } else if (state == GameState.GAME_OVER) {
                    menu.drawGameOver(g, width, height, score, highScore, level);
                } else if (state == GameState.VICTORY) {
                    menu.drawVictory(g, width, height, score, highScore, level);
                }
            }
            case HELP -> {
                menu.drawHelp(g, width, height);
            }
        }
    }

    private void drawHUD(Graphics g) {
        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        java.awt.FontMetrics fm = g.getFontMetrics();

        String infoLeft = "MÀN: " + level + "  |  ĐỘ KHÓ: ";
        String diffBadge = "[" + difficulty.getDisplayName() + "]";
        String beforeLives = "  |  ĐIỂM: " + score + "  |  ";
        String lifeText = (lifeIcon != null) ? "" + lives : "MẠNG: " + lives;
        int lifeIconWidth = (lifeIcon != null) ? 22 : 0;
        String soundLabel = SoundManager.isMuted() ? "TẮT" : "BẬT";
        String afterLives = "  |  BOM: " + maxBombs + "  |  LỬA: " + bombRadius
                + "  |  TỐC: " + player.getSpeed()
                + "  |  SPACE: ĐẶT BOM  |  [V] LOA: " + soundLabel;

        int hudWidth = fm.stringWidth(infoLeft + diffBadge + beforeLives + lifeText + afterLives) + lifeIconWidth + 24;
        g.setColor(new Color(15, 23, 42, 215));
        g.fillRoundRect(10, 8, hudWidth, 28, 8, 8);
        g.setColor(new Color(56, 189, 248));
        g.drawRoundRect(10, 8, hudWidth, 28, 8, 8);

        g.setColor(new Color(241, 245, 249));
        g.drawString(infoLeft, 18, 27);
        int curX = 18 + fm.stringWidth(infoLeft);

        // Hiển thị badge độ khó màu đặc trưng (Xanh/Vàng/Đỏ)
        g.setColor(difficulty.getThemeColor());
        g.drawString(diffBadge, curX, 27);
        curX += fm.stringWidth(diffBadge);

        g.setColor(new Color(241, 245, 249));
        g.drawString(beforeLives, curX, 27);
        curX += fm.stringWidth(beforeLives);

        if (lifeIcon != null) {
            g.drawImage(lifeIcon, curX, 13, 18, 18, null);
            curX += 22;
        }
        g.drawString(lifeText + afterLives, curX, 27);

        // Hiển thị thông báo khi vừa nhặt được Item
        if (notificationTimer > 0 && !notificationText.isEmpty()) {
            g.setFont(new Font("SansSerif", Font.BOLD, 13));
            java.awt.FontMetrics notificationMetrics = g.getFontMetrics();
            int textW = notificationMetrics.stringWidth(notificationText);
            int boxW = textW + 30;
            int boxX = (getWidth() - boxW) / 2;
            int boxY = 44;

            g.setColor(new Color(15, 23, 42, 235));
            g.fillRoundRect(boxX, boxY, boxW, 28, 8, 8);
            g.setColor(new Color(250, 204, 21)); // Viền vàng neon
            g.drawRoundRect(boxX, boxY, boxW, 28, 8, 8);

            g.setColor(new Color(253, 224, 71)); // Chữ vàng rực
            g.drawString(notificationText, boxX + 15, boxY + 19);
        }
    }

    public void increaseMaxBombs() {
        this.maxBombs = Math.min(8, this.maxBombs + 1);
    }

    public void increaseBombRadius() {
        this.bombRadius = Math.min(6, this.bombRadius + 1);
    }

    public void increaseLives() {
        this.lives = Math.min(9, this.lives + 1);
    }

    public void setNotification(String text) {
        this.notificationText = text;
        this.notificationTimer = 100; // ~1.6 giây
    }

    public List<Item> getItems() {
        return items;
    }

    // Các phương thức chuyển trạng thái Game
    public void startGame() {
        startLevelFromBeginning(1);
    }

    public void resumeGame() {
        this.state = GameState.PLAYING;
        setCursor(Cursor.getDefaultCursor());
        requestFocusInWindow();
    }

    public void returnToMenu() {
        player.stopMoving();
        bombs.clear();
        explosions.clear();
        items.clear();
        portal = null;
        lastEnemyX = -1;
        lastEnemyY = -1;
        notificationTimer = 0;

        // Chỉ lưu tiến trình dở dang nếu người chơi đang trong ván thực sự (PLAYING hoặc PAUSED)
        if (state == GameState.PLAYING || state == GameState.PAUSED) {
            SaveManager.saveProgress(level, score, Math.max(1, lives), highScore, true);
        } else if (state == GameState.GAME_OVER) {
            this.lives = this.difficulty.getInitialLives();
            this.score = 0;
            SaveManager.saveProgress(1, 0, this.lives, highScore, false);
        }

        this.state = GameState.MENU;
        setCursor(Cursor.getDefaultCursor());
    }

    /**
     * Tự động lưu tiến trình khi người dùng tắt cửa sổ ứng dụng
     */
    public void onWindowClosing() {
        if (state == GameState.PLAYING || state == GameState.PAUSED) {
            player.stopMoving();
            SaveManager.saveProgress(level, score, Math.max(1, lives), highScore, true);
            System.out.println("[GamePanel] Đã tự động lưu ván chơi dở dang trước khi thoát.");
        }
    }

    /**
     * Xử lý khi bấm nút Thoát Game trong Menu
     */
    public void onExitGame() {
        onWindowClosing();
        System.exit(0);
    }

    public void setState(GameState state) {
        if (this.state != state) {
            SoundManager.playMenuClick();
        }
        this.state = state;
        setCursor(Cursor.getDefaultCursor());
    }

    public GameState getState() {
        return state;
    }

    public Difficulty getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(Difficulty difficulty) {
        this.difficulty = (difficulty != null) ? difficulty : Difficulty.NORMAL;
    }

    public GameMap getMap() {
        return map;
    }

    public Player getPlayer() {
        return player;
    }

    public Menu getMenu() {
        return menu;
    }

    public List<Bomb> getBombs() {
        return bombs;
    }

    public List<Enemy> getEnemies() {
        return enemies;
    }
}
