package pers.XiaoShadiao.skydiao.utils.musicplayer;

import javazoom.jl.decoder.JavaLayerException;
import javazoom.jl.player.JavaSoundAudioDevice;
import javazoom.jl.player.advanced.PlaybackEvent;
import javazoom.jl.player.advanced.PlaybackListener;
import pers.XiaoShadiao.skydiao.SkyDiaoModClient;

import javax.sound.sampled.FloatControl;
import javax.sound.sampled.FloatControl.Type;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;

public class MusicStatus extends PlaybackListener {
    
    private final MusicPlayer player;
    private final M4aMusicPlayer m4aPlayer;
    private final LyricParser lyric;
    private boolean finished;
    private float musicLength;
    private int musicFramesize;
    @SuppressWarnings("unused")
    private double startPlayTime;
    private FloatControl volumeCtrl;
    private final MusicInfo musicInfo;
    
    public MusicStatus(File f, File lyric, MusicInfo mi) {
        this.musicInfo = mi;
        try {
            this.lyric = new LyricParser(lyric, musicInfo);
            if (isMp4Container(f)) {
                this.player = null;
                this.m4aPlayer = new M4aMusicPlayer(f);
            } else {
                MusicFileReader is = new MusicFileReader(f);
                this.player = new MusicPlayer(is, this);
                this.player.setPlayBackListener(this);
                this.m4aPlayer = null;
            }
        } catch (JavaLayerException | IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 部分接口返回的 m4a 会以 .mp3 扩展名保存，只能按文件头判断。
     */
    private static boolean isMp4Container(File file) {
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] head = in.readNBytes(12);
            return head.length >= 8
                    && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p';
        } catch (IOException e) {
            return false;
        }
    }

    public void play() throws JavaLayerException {
        if (m4aPlayer != null) {
            m4aPlayer.play();
        } else {
            player.play();
        }
    }

    public void stop() {
        if (m4aPlayer != null) {
            m4aPlayer.stop();
        } else {
            player.stop();
        }
    }

    public void close() {
        if (m4aPlayer != null) {
            m4aPlayer.close();
        } else {
            player.close();
        }
    }

    public double currentPlayTime() {
        return m4aPlayer != null ? m4aPlayer.currentPlayTime() : player.currentPlayTime();
    }

    public MusicPlayer getPlayer() {
        return player;
    }
    
    public boolean isFinished() {
        return m4aPlayer != null ? m4aPlayer.isFinished() : finished;
    }
    
    @Override
    public void playbackFinished(PlaybackEvent evt) {
        finished = true;
        super.playbackFinished(evt);
    }
    
    @Override
    public void playbackStarted(PlaybackEvent evt) {
        startPlayTime = System.currentTimeMillis();
        finished = false;
        super.playbackStarted(evt);
    }
    
    public float getLength() {
        if (m4aPlayer != null) return m4aPlayer.lengthMilliseconds();
        if(musicLength == 0) musicLength = player.getMusicLengthMillsecond();
        return musicLength;
    }
    
    public int getFrame() {
        return musicFramesize;
    }
    
    public StringLyric getLyric(int offerset) {
        
        // String result = finished ? null : lyric.getCurrentLyric((double) (System.currentTimeMillis() - startPlayTime) / 1000d, 0);
        StringLyric result = isFinished() ? null : lyric.getCurrentLyric(currentPlayTime(), offerset);
        
        return result == null ? StringLyric.noLyricInstance : result;
    }

    public LyricParser getLyric() {
        return lyric;
    }
    
    public FloatControl getVolumeCtrl() {

        if(volumeCtrl == null) {
            try {
                JavaSoundAudioDevice currentAD = (JavaSoundAudioDevice) player.getCurrentAD();
                Field sourceField = currentAD.getClass().getDeclaredField("source");
                sourceField.setAccessible(true);
                volumeCtrl = (FloatControl) ((SourceDataLine) sourceField.get(currentAD)).getControl(Type.MASTER_GAIN);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }
        if(volumeCtrl == null) throw new RuntimeException("无法获取音量控制器! 请联系小沙雕QQ3381949033或者加入雕の窝" + SkyDiaoModClient.CONST_QQGROUP_MAIN + "处理");
        
        return volumeCtrl;
    }

    public void setVolumeCtrl(int a) {
        float db = a == 0 ? -80.0F : (float)((double)a * 0.2 - 35.0);
        if (m4aPlayer != null) {
            m4aPlayer.setGainDb(db);
            return;
        }
        if (player.getCurrentAD() instanceof OpenAlAudioDevice openAl) {
            // OpenAL 后端没有 JavaSound 的 MASTER_GAIN 控制器, 直接改 source 的增益
            openAl.setGainDb(db);
            return;
        }
        FloatControl fc = getVolumeCtrl();
        fc.setValue(db);
    }
    
}
