package pers.XiaoShadiao.skydiao.utils.video;

import org.lwjgl.system.MemoryUtil;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.musicplayer.OpenAlAudioDevice;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * MP4 音频播放线程：Media Foundation 解出 16 位 PCM，交给 OpenAlAudioDevice 流式播放。
 * 音量由 Mp4Video 计算好后传进来，这里只负责转交和播放。
 * 循环、暂停恢复都由 Mp4Video 驱动，尽量避免音画各走各的时钟。
 */
public final class Mp4Audio implements AutoCloseable {

    private static final int MAX_BYTES = 8192;
    private static final int DEVICE_QUEUE_SIZE = 4;
    private static final long INACTIVE_POLL_NANOS = 50_000_000L;
    private static final long LOOP_POLL_NANOS = 20_000_000L;
    // 解码进度减去 OpenAL 里还没播完的时长，才是真正听到的位置；
    // 它与视频时间偏差超过 120ms 就强制重新对齐，宁可丢一小段声音也不让音画漂移
    private static final long RESYNC_LAG_THRESHOLD_MICROS = 120_000L;
    private static final long RESYNC_CHECK_INTERVAL_NANOS = 200_000_000L;
    // 循环/seek 后最多等多久让视频先出第一帧，避免声音比画面早
    private static final long AWAIT_FRAME_SWAP_NANOS = 300_000_000L;

    private final Path path;
    private final boolean loop;
    private final BooleanSupplier activeSupplier;
    private final LongSupplier timestampSupplier;
    private final LongSupplier frameSwapNanosSupplier;
    private final CountDownLatch videoFrameReady;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong pendingSeekMicros = new AtomicLong(-1L);
    private final CountDownLatch ready = new CountDownLatch(1);

    private volatile long seekRequestNanos;

    private volatile boolean failed;
    private volatile boolean started;
    private volatile float appliedVolume = 1.0F;
    private volatile int sampleRate;
    private volatile int channels;

    private volatile OpenAlAudioDevice device;
    private Thread thread;

    // 仅音频线程访问
    private volatile long audioDecodedEndMicros;
    private long lastResyncCheckNanos;
    private long bytesPerSecond;
    private volatile long durationMicros;
    private volatile boolean finished;

    public Mp4Audio(Path path, boolean loop) {
        this(path, loop, null, null, null, null);
    }

    public Mp4Audio(Path path, boolean loop, BooleanSupplier activeSupplier,
                    LongSupplier timestampSupplier, CountDownLatch videoFrameReady) {
        this(path, loop, activeSupplier, timestampSupplier, videoFrameReady, null);
    }

    /**
     * @param frameSwapNanosSupplier 视频最近一次换帧的时间(nanoTime)，用于让音频等画面先就位
     */
    public Mp4Audio(Path path, boolean loop, BooleanSupplier activeSupplier,
                    LongSupplier timestampSupplier, CountDownLatch videoFrameReady,
                    LongSupplier frameSwapNanosSupplier) {
        this.path = path;
        this.loop = loop;
        this.activeSupplier = activeSupplier;
        this.timestampSupplier = timestampSupplier;
        this.frameSwapNanosSupplier = frameSwapNanosSupplier;
        this.videoFrameReady = videoFrameReady;
        thread = new Thread(this::run, "skydiao-mp4-audio");
        thread.setDaemon(true);
        // 音频线程被其它线程挤占会直接导致断音和音画漂移，用普通优先级
        thread.setPriority(Thread.NORM_PRIORITY);
        thread.start();
    }

    private void run() {
        NativeAudioDecoder decoder = new NativeAudioDecoder();
        ByteBuffer buffer = null;
        OpenAlAudioDevice output = null;
        try {
            if (!decoder.open(path)) {
                failed = true;
                return;
            }

            sampleRate = decoder.sampleRate();
            channels = decoder.channels();
            if (sampleRate <= 0 || (channels != 1 && channels != 2)) {
                failed = true;
                return;
            }
            bytesPerSecond = (long) sampleRate * channels * 2;
            durationMicros = Math.max(0L, decoder.durationMicros());

            output = new OpenAlAudioDevice(sampleRate, channels, DEVICE_QUEUE_SIZE);
            output.setVolume(appliedVolume);
            output.open();
            device = output;

            buffer = MemoryUtil.memAlloc(MAX_BYTES);
            short[] samples = new short[MAX_BYTES / 2];

            // 等视频第一帧就绪再开始，避免音频比画面早一截
            awaitFirstFrame();

            boolean playing = false;
            boolean waitingForLoop = false;

            while (!closed.get()) {
                boolean active = activeSupplier == null || activeSupplier.getAsBoolean();
                if (!active) {
                    if (playing) {
                        output.pauseAndClear();
                        playing = false;
                    }
                    LockSupport.parkNanos(INACTIVE_POLL_NANOS);
                    continue;
                }

                long seekTarget = pendingSeekMicros.getAndSet(-1L);
                if (seekTarget >= 0L) {
                    if (seekTarget == 0L) {
                        // 循环回来时先等视频换到新一轮的第一帧，避免声音比画面早出
                        awaitFrameSwap();
                    }
                    long videoTime = timestampSupplier == null ? 0L : Math.max(0L, timestampSupplier.getAsLong());
                    // 循环后的 seek(0)：如果音频已经停了很久，直接跟到视频当前时间
                    if (seekTarget == 0L && videoTime > 0L) {
                        seekTarget = videoTime;
                    }

                    output.pauseAndClear();
                    decoder.seek(seekTarget);
                    alignAfterSeek(decoder, buffer, seekTarget);
                    audioDecodedEndMicros = seekTarget;
                    lastResyncCheckNanos = System.nanoTime();
                    playing = true;
                    waitingForLoop = false;
                }

                if (waitingForLoop) {
                    LockSupport.parkNanos(LOOP_POLL_NANOS);
                    continue;
                }

                if (!playing) {
                    // 首次播放/暂停恢复：跟随视频当前时间
                    if (!started) {
                        // 初始等待可能超时（例如首次渲染来得很晚），真正开始前再等一次首帧
                        awaitFirstFrame();
                    }
                    long target = timestampSupplier == null ? 0L : Math.max(0L, timestampSupplier.getAsLong());
                    if (target > 0L) {
                        decoder.seek(target);
                        alignAfterSeek(decoder, buffer, target);
                    }
                    audioDecodedEndMicros = target;
                    lastResyncCheckNanos = System.nanoTime();
                    playing = true;
                }

                int bytes = decoder.decode(buffer, MAX_BYTES);

                if (bytes == NativeAudioDecoder.FORMAT_CHANGED) {
                    if (decoder.sampleRate() != sampleRate || decoder.channels() != channels) {
                        // OpenAL 设备格式已经固定，中途换格式只能放弃音频
                        failed = true;
                        break;
                    }
                    continue;
                }

                if (bytes == NativeAudioDecoder.EOF) {
                    if (!loop) {
                        finished = true;
                        break;
                    }
                    // 音频先结束时不自己进入下一轮，等视频循环后发 seek(0) 再同步重启
                    output.pauseAndClear();
                    playing = false;
                    waitingForLoop = true;
                    continue;
                }

                if (bytes < 0) {
                    failed = true;
                    break;
                }
                if (bytes == 0) {
                    continue;
                }

                long chunkTimestamp = decoder.timestampMicros();
                int sampleCount = bytes / 2;
                buffer.clear();
                buffer.limit(bytes);
                buffer.asShortBuffer().get(samples, 0, sampleCount);
                output.write(samples, 0, sampleCount);

                audioDecodedEndMicros = chunkTimestamp + bytes * 1_000_000L / bytesPerSecond;

                if (!started) {
                    started = true;
                    lastResyncCheckNanos = System.nanoTime();
                    ready.countDown();
                }

                maybeResync(decoder, buffer, output);
            }

            if (!closed.get()) {
                output.flush();
            }
        } catch (Throwable t) {
            failed = true;
            ToolList.getInstance().log.error("MP4 音频解码失败: " + path);
            ToolList.getInstance().log.catching(t);
        } finally {
            finished = true;
            ready.countDown();
            if (buffer != null) {
                MemoryUtil.memFree(buffer);
            }
            decoder.close();
            if (output != null) {
                output.close();
            }
            device = null;
        }
    }

    private void awaitFirstFrame() {
        if (videoFrameReady == null) {
            return;
        }
        try {
            videoFrameReady.await(500L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 循环时视频要等 seek 到新位置并解出第一帧，这段时间里如果音频先开始播放，
     * 声音就会比画面早一截。这里最多等 AWAIT_FRAME_SWAP_NANOS，等视频换过帧再继续。
     */
    private void awaitFrameSwap() {
        LongSupplier supplier = frameSwapNanosSupplier;
        if (supplier == null) {
            return;
        }
        long requestNanos = seekRequestNanos;
        long deadline = System.nanoTime() + AWAIT_FRAME_SWAP_NANOS;
        while (!closed.get()) {
            if (supplier.getAsLong() > requestNanos) {
                return;
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) {
                return;
            }
            LockSupport.parkNanos(Math.min(remaining, 2_000_000L));
        }
    }

    /**
     * 设备卡顿或丢帧会让 OpenAL 实际播出的声音慢慢偏离视频。这里每 200ms 用
     * “解码进度 - OpenAL 队列中还没播完的时长”估算真实播放位置，和视频偏差超过
     * 120ms（无论声音落后还是超前）就清空队列重新 seek 到视频当前时间。
     */
    private void maybeResync(NativeAudioDecoder decoder, ByteBuffer buffer, OpenAlAudioDevice output) {
        if (timestampSupplier == null || !started || closed.get()) {
            return;
        }

        long now = System.nanoTime();
        long last = lastResyncCheckNanos;
        if (last == 0L) {
            lastResyncCheckNanos = now;
            return;
        }
        if (now - last < RESYNC_CHECK_INTERVAL_NANOS) {
            return;
        }
        lastResyncCheckNanos = now;

        long videoTime = Math.max(0L, timestampSupplier.getAsLong());
        if (videoTime <= 0L) {
            return;
        }

        long playedMicros = audioDecodedEndMicros - output.queuedMicros();
        long drift = videoTime - playedMicros;
        if (drift <= RESYNC_LAG_THRESHOLD_MICROS && drift >= -RESYNC_LAG_THRESHOLD_MICROS) {
            return;
        }

        // 声音已经和画面对不上：丢弃积压的音频，重新对齐到视频当前时间
        output.pauseAndClear();
        if (!decoder.seek(videoTime)) {
            return;
        }
        alignAfterSeek(decoder, buffer, videoTime);
        audioDecodedEndMicros = videoTime;
    }

    /**
     * Media Foundation 的 seek 通常落在目标时间之前的关键帧，这里把明显早于目标的数据丢掉，
     * 避免恢复播放时音频比画面慢一截。
     */
    private void alignAfterSeek(NativeAudioDecoder decoder, ByteBuffer buffer, long targetMicros) {
        if (targetMicros <= 0L || sampleRate <= 0 || channels <= 0) {
            return;
        }

        long bytesPerSecond = (long) sampleRate * channels * 2;
        for (int i = 0; i < 500; i++) {
            int bytes = decoder.decode(buffer, MAX_BYTES);
            if (bytes <= 0) {
                return;
            }
            long timestamp = decoder.timestampMicros();
            long chunkMicros = bytes * 1_000_000L / bytesPerSecond;
            if (timestamp + chunkMicros >= targetMicros) {
                // 这一段跨过目标，丢弃它，从下一段开始播放（最多晚一个 chunk）
                return;
            }
        }
    }

    /**
     * 由 Mp4Video 在循环时调用，把音频重新对齐到指定媒体时间。
     */
    public void requestSeek(long micros) {
        // 先记下请求时间，再发布 seek，保证音频线程能看到“等这一帧之后”的语义
        seekRequestNanos = System.nanoTime();
        pendingSeekMicros.set(Math.max(0L, micros));
    }

    /**
     * 等待第一段音频进入 OpenAL 队列；超时或失败都会返回。
     */
    public boolean awaitReady(long timeoutMs) {
        try {
            return ready.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public boolean isStarted() {
        return started;
    }

    public boolean isFailed() {
        return failed;
    }

    /**
     * 当前解码到的媒体位置（毫秒），用于进度显示。
     */
    public long positionMillis() {
        return Math.max(0L, audioDecodedEndMicros) / 1000L;
    }

    /**
     * 音频总时长（毫秒）。
     */
    public long durationMillis() {
        return Math.max(0L, durationMicros) / 1000L;
    }

    public boolean isFinished() {
        return finished;
    }

    public boolean isClosed() {
        return closed.get();
    }

    /**
     * 由 Mp4Video 计算好的最终音量，这里只负责转交给 OpenAlAudioDevice。
     */
    public void setVolume(float volume) {
        this.appliedVolume = Math.max(0.0F, Math.min(1.0F, volume));
        OpenAlAudioDevice current = device;
        if (current != null) {
            current.setVolume(this.appliedVolume);
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        Thread current = thread;
        if (current != null) {
            current.interrupt();
            try {
                current.join(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
