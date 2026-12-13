package bomberman.event;

/**
 * Observer Pattern (Mẫu Người quan sát):
 * Giao diện cho các thành phần (như SoundManager, HUD, Logger...) đăng ký lắng nghe sự kiện game.
 */
public interface GameEventListener {
    void onGameEvent(GameEventType event);
}
