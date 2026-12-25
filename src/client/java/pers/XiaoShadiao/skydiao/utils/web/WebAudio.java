package pers.XiaoShadiao.skydiao.utils.web;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import pers.XiaoShadiao.skydiao.utils.musicplayer.OpenAlAudioDevice;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 网页音频流：CEF 把页面声音以 16 位 PCM 回调过来，这里排队后交给 OpenAlAudioDevice 播放。
 * 音量由渲染侧按玩家到屏幕的距离算好后传进来，链路与 Mp4Audio 一致。
 */
public final class WebAudio implements AutoCloseable {

    private static final Logger LOGGER = LogManager.getLogger("skydiao-web");
    // 队列别积太多，否则声音会比画面晚；CEF 一包通常 10ms，太多层缓冲会累积上百毫秒延迟
    private static final int MAX_QUEUED_CHUNKS = 4;
    // OpenAL 侧同样用浅队列，两层加起来控制在几十毫秒
    private static final int DEVICE_QUEUE_SIZE = 4;

    private final BlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(MAX_QUEUED_CHUNKS);
    private final AtomicBoolean closed = new AtomicBoolean();

    private volatile float volume = 1.0F;
    private volatile OpenAlAudioDevice device;
    private volatile int sampleRate;
    private volatile int channels;
    private volatile Thread thread;

    /**
     * 由 CEF 音频线程调用。
     */
    public void push(byte[] pcm, int channels, int sampleRate) {
        if (closed.get() || pcm == null || pcm.length < 2 || channels <= 0 || sampleRate <= 0) {
            return;
        }
        if (device == null) {
            synchronized (this) {
                if (closed.get()) {
                    return;
                }
                if (device == null) {
                    startDevice(sampleRate, channels);
                }
            }
        }
        if (sampleRate != this.sampleRate || channels != this.channels) {
            // 页面中途换格式时直接丢掉新格式的数据，避免播放设备重建带来的爆音
            return;
        }
        if (!queue.offer(pcm)) {
            queue.poll();
            queue.offer(pcm);
        }
    }

    private void startDevice(int sampleRate, int channels) {
        this.sampleRate = sampleRate;
        this.channels = channels;
        OpenAlAudioDevice output = new OpenAlAudioDevice(sampleRate, channels, DEVICE_QUEUE_SIZE);
        output.setVolume(volume);
        output.open();
        device = output;

        Thread worker = new Thread(() -> run(output), "skydiao-web-audio");
        worker.setDaemon(true);
        // 音频线程被挤占会喂不满 OpenAL 队列，表现为断音和声音延后
        worker.setPriority(Thread.NORM_PRIORITY);
        thread = worker;
        worker.start();
    }

    private void run(OpenAlAudioDevice output) {
        short[] samples = new short[8192];
        try {
            while (!closed.get()) {
                byte[] chunk = queue.poll(100L, TimeUnit.MILLISECONDS);
                if (chunk == null) {
                    continue;
                }
                int count = chunk.length / 2;
                if (samples.length < count) {
                    samples = new short[count];
                }
                for (int i = 0; i < count; i++) {
                    samples[i] = (short) ((chunk[i * 2] & 0xFF) | (chunk[i * 2 + 1] << 8));
                }
                output.write(samples, 0, count);
            }
            output.flush();
        } catch (Throwable t) {
            if (!closed.get()) {
                LOGGER.error("网页音频播放失败", t);
            }
        } finally {
            output.close();
        }
    }

    public void setVolume(float value) {
        float applied = Math.max(0.0F, Math.min(1.0F, value));
        volume = applied;
        OpenAlAudioDevice current = device;
        if (current != null) {
            current.setVolume(applied);
        }
    }

    public float getVolume() {
        return volume;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        queue.clear();
        Thread current = thread;
        if (current != null) {
            current.interrupt();
        }
    }
}
