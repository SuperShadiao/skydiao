package pers.XiaoShadiao.skydiao.utils.blivesensitiveword;

/**
 * 纯标记接口：内容层只做标记，替换发生在渲染/测量阶段（见 SensitiveVisual）。
 */
public interface SensitiveMarked {

    boolean scanEnglish();

    boolean scanChinese();
}
