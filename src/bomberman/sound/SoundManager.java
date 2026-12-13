package bomberman.sound;

import bomberman.event.GameEventListener;
import bomberman.event.GameEventType;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.io.File;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Hệ thống quản lý Âm thanh thuần Java (javax.sound.sampled).
 * Áp dụng kết hợp 2 Design Pattern kinh điển:
 * 1. Singleton Pattern (Double-Checked Locking): Đảm bảo toàn ứng dụng chỉ có duy nhất
 *    một bộ điều phối âm thanh & trạng thái Mute thông qua SoundManager.getInstance().
 * 2. Observer Pattern (implements GameEventListener): Tự động lắng nghe các sự kiện từ
 *    GameEventManager (đặt bom, nổ, nhặt đồ, trúng đòn, thắng/thua) để phát âm thanh tương ứng.
 */
public final class SoundManager implements GameEventListener {
    private static final float SAMPLE_RATE = 22050.0f;

    // Thực thể duy nhất của Singleton (volatile đảm bảo an toàn đa luồng)
    private static volatile SoundManager instance;

    private volatile boolean muted = false;
    private final ExecutorService audioExecutor;

    private SoundManager() {
        this.audioExecutor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "Bomberman-Audio");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Điểm truy cập toàn cục duy nhất của Singleton Pattern (Thread-safe Double-Checked Locking).
     */
    public static SoundManager getInstance() {
        if (instance == null) {
            synchronized (SoundManager.class) {
                if (instance == null) {
                    instance = new SoundManager();
                }
            }
        }
        return instance;
    }

    @Override
    public void onGameEvent(GameEventType event) {
        if (event == null) return;
        switch (event) {
            case BOMB_PLACED    -> playBombPlace();
            case BOMB_EXPLODED  -> playExplosion();
            case ITEM_PICKED    -> playPickup();
            case PLAYER_DAMAGED -> playPlayerHurt();
            case PORTAL_OPENED  -> playPortalOpen();
            case VICTORY        -> playVictory();
            case GAME_OVER      -> playGameOver();
            case MENU_CLICKED   -> playMenuClick();
        }
    }

    public boolean isMuted() {
        return muted;
    }

    public boolean toggleMute() {
        muted = !muted;
        return muted;
    }

    public void setMuted(boolean isMuted) {
        this.muted = isMuted;
    }

    public void playBombPlace() {
        playEffect("place_bomb.wav", () -> {
            playTone(240, 45, 0.25, Waveform.SQUARE);
            playTone(165, 55, 0.22, Waveform.SQUARE);
        });
    }

    public void playExplosion() {
        playEffect("explosion.wav", () -> playExplosionNoise(320, 0.38));
    }

    public void playPickup() {
        playEffect("pickup.wav", () -> {
            playTone(523, 55, 0.22, Waveform.SQUARE);
            playTone(659, 55, 0.22, Waveform.SQUARE);
            playTone(784, 90, 0.25, Waveform.SQUARE);
        });
    }

    public void playPlayerHurt() {
        playEffect("hurt.wav", () -> {
            playTone(380, 75, 0.28, Waveform.SAWTOOTH);
            playTone(250, 90, 0.28, Waveform.SAWTOOTH);
            playTone(160, 120, 0.25, Waveform.SAWTOOTH);
        });
    }

    public void playPortalOpen() {
        playEffect("portal.wav", () -> {
            playTone(587, 65, 0.20, Waveform.SINE);
            playTone(740, 65, 0.20, Waveform.SINE);
            playTone(880, 65, 0.22, Waveform.SINE);
            playTone(1174, 150, 0.24, Waveform.SINE);
        });
    }

    public void playVictory() {
        playEffect("victory.wav", () -> {
            playTone(523, 85, 0.24, Waveform.SQUARE);
            playTone(659, 85, 0.24, Waveform.SQUARE);
            playTone(784, 85, 0.24, Waveform.SQUARE);
            playTone(1046, 220, 0.28, Waveform.SQUARE);
        });
    }

    public void playGameOver() {
        playEffect("gameover.wav", () -> {
            playTone(392, 130, 0.25, Waveform.SAWTOOTH);
            playTone(349, 130, 0.25, Waveform.SAWTOOTH);
            playTone(311, 130, 0.25, Waveform.SAWTOOTH);
            playTone(261, 260, 0.25, Waveform.SAWTOOTH);
        });
    }

    public void playMenuClick() {
        playEffect("click.wav", () -> playTone(660, 35, 0.16, Waveform.SINE));
    }

    private void playEffect(String wavFileName, Runnable synthFallback) {
        if (muted) return;
        audioExecutor.submit(() -> {
            if (muted) return;
            if (!tryPlayWav(wavFileName) && synthFallback != null) {
                synthFallback.run();
            }
        });
    }

    private boolean tryPlayWav(String fileName) {
        String[] paths = {
            "assets/sounds/" + fileName,
            "Project-OOP-Bomberman/assets/sounds/" + fileName
        };
        for (String p : paths) {
            File f = new File(p);
            if (f.exists() && f.isFile()) {
                try (AudioInputStream ais = AudioSystem.getAudioInputStream(f)) {
                    Clip clip = AudioSystem.getClip();
                    clip.open(ais);
                    clip.start();
                    return true;
                } catch (Exception ignored) {
                    return false;
                }
            }
        }
        try (InputStream is = SoundManager.class.getResourceAsStream("/assets/sounds/" + fileName)) {
            if (is != null) {
                try (AudioInputStream ais = AudioSystem.getAudioInputStream(is)) {
                    Clip clip = AudioSystem.getClip();
                    clip.open(ais);
                    clip.start();
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private enum Waveform {
        SINE, SQUARE, SAWTOOTH
    }

    private void playTone(int freqHz, int durationMs, double volume, Waveform type) {
        if (muted) return;
        AudioFormat format = new AudioFormat(SAMPLE_RATE, 8, 1, true, false);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
        if (!AudioSystem.isLineSupported(info)) return;

        int numSamples = (int) (SAMPLE_RATE * durationMs / 1000.0);
        byte[] buffer = new byte[numSamples];
        double period = SAMPLE_RATE / freqHz;

        for (int i = 0; i < numSamples; i++) {
            double phase = (i % period) / period;
            double raw = switch (type) {
                case SINE     -> Math.sin(2.0 * Math.PI * phase);
                case SQUARE   -> (phase < 0.5) ? 1.0 : -1.0;
                case SAWTOOTH -> 2.0 * phase - 1.0;
            };
            double env = (i > numSamples * 0.75)
                    ? (numSamples - i) / (numSamples * 0.25)
                    : 1.0;
            buffer[i] = (byte) (raw * env * volume * 127.0);
        }

        try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info)) {
            line.open(format);
            line.start();
            line.write(buffer, 0, buffer.length);
            line.drain();
        } catch (Exception ignored) {
        }
    }

    private void playExplosionNoise(int durationMs, double volume) {
        if (muted) return;
        AudioFormat format = new AudioFormat(SAMPLE_RATE, 8, 1, true, false);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
        if (!AudioSystem.isLineSupported(info)) return;

        int numSamples = (int) (SAMPLE_RATE * durationMs / 1000.0);
        byte[] buffer = new byte[numSamples];
        double lastSample = 0;

        for (int i = 0; i < numSamples; i++) {
            double decay = Math.pow(1.0 - (double) i / numSamples, 1.8);
            double noise = (Math.random() * 2.0 - 1.0);
            lastSample = lastSample * 0.72 + noise * 0.28;
            double bass = Math.sin(2.0 * Math.PI * i * 70.0 / SAMPLE_RATE) * 0.45;
            double mixed = (lastSample * 1.4 + bass) * decay * volume;
            mixed = Math.max(-1.0, Math.min(1.0, mixed));
            buffer[i] = (byte) (mixed * 127.0);
        }

        try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info)) {
            line.open(format);
            line.start();
            line.write(buffer, 0, buffer.length);
            line.drain();
        } catch (Exception ignored) {
        }
    }
}
