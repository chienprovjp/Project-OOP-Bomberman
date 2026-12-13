package bomberman.event;

/**
 * Danh sách các loại sự kiện phát sinh trong trò chơi (Observer Pattern).
 */
public enum GameEventType {
    BOMB_PLACED,
    BOMB_EXPLODED,
    ITEM_PICKED,
    PLAYER_DAMAGED,
    PORTAL_OPENED,
    VICTORY,
    GAME_OVER,
    MENU_CLICKED
}
