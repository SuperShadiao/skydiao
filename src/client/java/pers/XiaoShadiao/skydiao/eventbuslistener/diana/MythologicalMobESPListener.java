package pers.XiaoShadiao.skydiao.eventbuslistener.diana;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.E2AMappingListener;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

/**
 * 神话怪 ESP：
 * 通过 E2A 映射读取实体对应的盔甲架名字，根据名字里的图标字符区分普通神话怪和特殊神话怪。
 * - 只包含神话图标：深绿色
 * - 同时包含神话图标和稀有图标：粉红色
 */
public class MythologicalMobESPListener extends AbstractListener {

    /** 神话怪图标。 */
    private static final char MYTHOLOGICAL_ICON = '\uE07E';
    /** 稀有神话怪额外图标。 */
    private static final char RARE_ICON = '\uE077';

    private static final float GREEN_RED = 0.1f;
    private static final float GREEN_GREEN = 0.55f;
    private static final float GREEN_BLUE = 0.1f;
    private static final float PINK_RED = 1f;
    private static final float PINK_GREEN = 0.4f;
    private static final float PINK_BLUE = 0.8f;

    @Override
    public String getListenerName() {
        return "MythologicalMobESPListener";
    }

    @Override
    public void registerListeners() {
        LevelRenderEvents.END_MAIN.register(this::onRenderWorld);
    }

    private void onRenderWorld(LevelRenderContext context) {
        if (!ConfigManager.mythologicalMobESP.getValue() || mc.level == null || mc.player == null) {
            return;
        }

        RenderUtils.WorldRender wrLine = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wrFill = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_FILL);

        for (Entity entity : mc.level.entitiesForRendering()) {
            LivingEntity living = entity.asLivingEntity();
            if (living == null) {
                continue;
            }

            E2AMappingListener.MobInfo mobInfo = e2AMappingListener.getMobInfo(living);
            if (mobInfo == null || mobInfo.armorStand == null) {
                continue;
            }

            String name = mobInfo.armorStand.getName().getString();
            if (name.indexOf(MYTHOLOGICAL_ICON) < 0) {
                continue;
            }

            boolean rare = name.indexOf(RARE_ICON) >= 0;
            float red = rare ? PINK_RED : GREEN_RED;
            float green = rare ? PINK_GREEN : GREEN_GREEN;
            float blue = rare ? PINK_BLUE : GREEN_BLUE;

            RenderUtils.renderESP(wrFill, living, red, green, blue, 1f, true);
            RenderUtils.renderESP(wrLine, living, red, green, blue, 1f, false);
        }

        wrLine.finishDraw();
        wrFill.finishDraw();
    }
}
