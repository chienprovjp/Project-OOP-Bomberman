package bomberman.event;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Observer Pattern — Subject / Event Publisher:
 * Quản lý danh sách các Observer đã đăng ký và phát sự kiện khi trạng thái game thay đổi.
 * Giúp tách rời (decouple) GamePanel khỏi SoundManager và các hệ thống phụ trợ khác.
 */
public class GameEventManager {
    private final List<GameEventListener> listeners = new CopyOnWriteArrayList<>();

    public void subscribe(GameEventListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void unsubscribe(GameEventListener listener) {
        listeners.remove(listener);
    }

    public void notify(GameEventType event) {
        if (event == null) return;
        for (GameEventListener listener : listeners) {
            listener.onGameEvent(event);
        }
    }
}
