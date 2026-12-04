package pers.XiaoShadiao.skydiao.utils.musicplayer;

import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.video.Mp4Audio;

import java.io.File;

/**
 * 用 MP4/AAC 解码器播放 m4a。
 * OVOOA2 等接口返回的 m4a 仍以 .mp3 扩展名保存，所以调用方需要用文件头判断。
 * play() 会阻塞到播完或被 stop/close，和 MusicPlayer.play() 的行为一致。
 */
final class M4aMusicPlayer {

    private final Mp4Audio audio;
    private volatile boolean stopped;

    M4aMusicPlayer(File file) {
        this.audio = new Mp4Audio(file.toPath(), false);
    }

    void play() {
        audio.awaitReady(2000L);
        while (!stopped && !audio.isFinished() && !audio.isClosed() && !audio.isFailed()
                && !PlayerThread.switchMusicFlag) {
            applyVolume();
            try {
                Thread.sleep(100L);
            } catch (InterruptedException e) {
                // 切歌中断：不要重新设置中断标志，否则下一首 MP3 的 OpenAL 等待
                // 会立即抛异常并丢帧，解码器全速跑，听起来就是“倍速”
                return;
            }
        }
        // 与 MP3 播放路径一致：消费掉切歌标志，避免影响下一首
        if (PlayerThread.switchMusicFlag) {
            PlayerThread.switchMusicFlag = false;
        }
    }

    /**
     * 与 MP3 播放路径保持一致：持续应用点歌台音量设置（默认 100 对应 -15dB）。
     */
    private void applyVolume() {
        int volume = ConfigManager.xsdmusicvolume.getValue();
        float db = volume == 0 ? -80.0F : (float) ((double) volume * 0.2 - 35.0);
        setGainDb(db);
    }

    void stop() {
        stopped = true;
        audio.close();
    }

    void close() {
        stopped = true;
        audio.close();
    }

    double currentPlayTime() {
        return audio.positionMillis() / 1000.0;
    }

    float lengthMilliseconds() {
        return audio.durationMillis();
    }

    boolean isFinished() {
        return stopped || audio.isFinished() || audio.isClosed();
    }

    void setGainDb(float db) {
        float linear = db <= -80.0F ? 0.0F : (float) Math.pow(10.0, db / 20.0);
        audio.setVolume(linear);
    }
}
