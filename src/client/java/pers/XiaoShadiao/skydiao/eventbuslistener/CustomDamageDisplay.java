package pers.XiaoShadiao.skydiao.eventbuslistener;

import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.StringUtils;
import org.joml.Matrix4f;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.awt.*;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class CustomDamageDisplay extends AbstractListener {

    public static class DamageData {
        public Vec3 position;
        private Vec3 currentRenderPosition;
        private Vec3 deltaMove = Vec3.ZERO;
        public int damage;
        public int colorFade1;
        public int colorFade2;
        public boolean isCritical;
        public boolean isLucklyCritical;
        public boolean isWeakness;
        public boolean isResistance;

        protected float animation;
        protected float damageChangedAnimation;
        public boolean shouldRemoved;
        public boolean shouldNotReplaced;

        public DamageData(Vec3 position, int damage, int colorFade1, int colorFade2, boolean isCritical, boolean isLucklyCritical, boolean isWeakness, boolean isResistance) {
            this.position = position;
            this.currentRenderPosition = position.offsetRandom(mc.level == null ? RandomSource.create() : mc.level.getRandom(), 0.5f);
            this.damage = Math.max(1, damage);
            this.colorFade1 = colorFade1;
            this.colorFade2 = colorFade2;
            this.isCritical = isCritical;
            this.isLucklyCritical = isLucklyCritical;
            this.isWeakness = isWeakness;
            this.isResistance = isResistance;
        }

        public void combineDamageWithEffect(DamageData other) {
            isCritical = other.isCritical;
            isLucklyCritical = other.isLucklyCritical;
            isWeakness = other.isWeakness;
            isResistance = other.isResistance;
            colorFade1 = other.colorFade1;
            colorFade2 = other.colorFade2;
            updateDamage(damage + other.damage);
        }

        @Override
        public String toString() {
            return "DamageData{" +
                    "position=" + position +
                    ", damage=" + damage +
                    ", colorFade1=" + colorFade1 +
                    ", colorFade2=" + colorFade2 +
                    ", isCritical=" + isCritical +
                    ", isLucklyCritical=" + isLucklyCritical +
                    ", isWeakness=" + isWeakness +
                    ", isResistance=" + isResistance +
                    ", animation=" + animation +
                    ", damageChangedAnimation=" + damageChangedAnimation +
                    ", shouldRemoved=" + shouldRemoved +
                    ", shouldNotReplaced=" + shouldNotReplaced +
                    ", damageText='" + damageText + '\'' +
                    '}';
        }

        public void updatePosition(Vec3 position) {
            this.position = position;
        }

        public void updateDamage(double damage) {
            this.damage = (int) damage;
            damageChangedAnimation = 7;
            textDirty = true;
            rebuildText();
            animation = Math.min(animation, 7 + (damageText.length() - 1) * 0.8f);
        }

        public void updateAnimationAndDraw(float partialTick, LevelRenderContext context) {
            updateAnimation(partialTick);
            draw(context);
        }

        protected String damageText = "";
        private boolean textDirty = true;
        private FormattedCharSequence[] charSequences = new FormattedCharSequence[0];
        private float[] charOffsets = new float[0];
        private float halfWidth;

        // 每帧复用的字形队列，全部收集完后由 submit() 一次性推给 collector
        private final ObjectArrayList<TextRenderable> queuedGlyphs = new ObjectArrayList<>();
        private final ObjectArrayList<Matrix4f> queuedMatrices = new ObjectArrayList<>();
        private final ObjectArrayList<RenderType> queuedTypes = new ObjectArrayList<>();
        private final IntArrayList queuedLights = new IntArrayList();
        private final ObjectArrayList<TextSlot> slots = new ObjectArrayList<>();
        private ObjectArrayList<TextRenderable> extractTarget;
        private final Font.GlyphVisitor extractor = new Font.GlyphVisitor() {
            @Override
            public void acceptRenderable(TextRenderable renderable) {
                extractTarget.add(renderable);
            }
        };
        private int slotCursor;

        public void updateAnimation(float partialTick) {
            damageChangedAnimation -= partialTick;
            animation += partialTick;
            Vec3 offset = position.subtract(currentRenderPosition);

            double deltaMoveScaleX = Math.clamp(Math.abs(offset.x()), 0, 1);
            double deltaMoveScaleY = Math.clamp(Math.abs(offset.y()), 0, 1);
            double deltaMoveScaleZ = Math.clamp(Math.abs(offset.z()), 0, 1);

            Vec3 deltaMoveOffset = offset.subtract(deltaMove);
            deltaMove = deltaMove.add(deltaMoveOffset.multiply(partialTick / 10, partialTick / 10, partialTick / 10));

            currentRenderPosition = currentRenderPosition.add(
                    deltaMove
                            .multiply(partialTick / 10, partialTick / 10, partialTick / 10)
                            .multiply(deltaMoveScaleX, deltaMoveScaleY, deltaMoveScaleZ)
            );
        }

        public void draw(LevelRenderContext context) {
            DamageData data = this;
            Vec3 pos = data.currentRenderPosition;

            Vec3 camera = context.levelState().cameraRenderState.pos;
            double dx = pos.x - camera.x;
            double dy = pos.y - camera.y;
            double dz = pos.z - camera.z;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (distance < 0.01) distance = 0.01;

            if (textDirty) {
                rebuildText();
            }
            beginFrame();

            int strLen = charSequences.length;
            for (int i = 0; i < strLen; i++) {
                // 0.025 ?
                float scale = (float) ((distance * 0.2 + 1) * 0.018);

                PoseStack poseStack = context.poseStack();
                poseStack.pushPose();
                poseStack.translate(dx, dy, dz);
                poseStack.rotate(context.levelState().cameraRenderState.orientation);
                poseStack.scale(scale, -scale, scale);
                if(damageChangedAnimation > 0) {
                    float damageChangedScale = 1 + (damageChangedAnimation / 7) * 0.2f;
                    poseStack.scale(damageChangedScale, damageChangedScale, damageChangedScale);
                }
                drawTextEffect(context, i, strLen, -halfWidth + charOffsets[i], 0, charSequences[i], data);
                poseStack.popPose();
            }

            // 整行一次提交，逐字的矩阵已在 submitText 时快照
            submit(context, context.poseStack());
        }

        public String getDamageText() {
            StringBuilder builder = new StringBuilder(String.valueOf(damage));
            if (isCritical) {
                builder.append("!!");
                if (isLucklyCritical) {
                    builder.append('!');
                }
            }
            return builder.toString();
        }

        public Style getDamageTextStyle() {
            return Style.EMPTY;
        }

        /**
         * 重建文本缓存，只在伤害/暴击状态变化时执行。
         */
        private void rebuildText() {
            textDirty = false;

            String text = getDamageText();
            if (text.equals(damageText)) {
                return;
            }
            damageText = text;

            int length = text.length();
            charSequences = new FormattedCharSequence[length];
            charOffsets = new float[length];
            float offset = 0;
            for (int i = 0; i < length; i++) {
                charSequences[i] = FormattedCharSequence.codepoint(text.charAt(i), getDamageTextStyle());
                charOffsets[i] = offset;
                offset += ToolList.mc.font.width(charSequences[i]);
            }
            halfWidth = offset / 2f;

            // 文本变了，已缓存的字形数据必须重建
            for (int i = 0; i < slots.size(); i++) {
                slots.get(i).valid = false;
            }
        }

        private void beginFrame() {
            queuedGlyphs.clear();
            queuedMatrices.clear();
            queuedTypes.clear();
            queuedLights.clear();
            slotCursor = 0;
        }

        private TextSlot slotAt(int index) {
            while (slots.size() <= index) {
                slots.add(new TextSlot());
            }
            return slots.get(index);
        }

        /**
         * 与 OrderedSubmitNodeCollector#submitText 参数一致，但改为入队：
         * 真正提交由 submit() 统一完成，整行只产生一次 submitCustomGeometry。
         * 颜色/坐标不变时复用已准备好的字形，因此逐帧改色（闪烁）只会重建变化的那一个字。
         */
        public void submitText(LevelRenderContext context, PoseStack poseStack, float x, float y,
                               FormattedCharSequence text, boolean dropShadow,
                               Font.DisplayMode displayMode, int lightCoords, int color,
                               int backgroundColor, int outlineColor) {
            // 改进透明度（OIT）开启时，自定义几何会走 OIT 阶段，而 text_see_through 没有 OIT 管线会抛异常
            if (ToolList.mc.gameRenderer.useImprovedTransparency()) {
                context.submitNodeCollector().submitText(poseStack, x, y, text, dropShadow, displayMode,
                        lightCoords, color, backgroundColor, outlineColor);
                return;
            }

            TextSlot slot = slotAt(slotCursor++);
            if (!slot.matches(x, y, color, backgroundColor, outlineColor, dropShadow, displayMode)) {
                rebuildSlot(slot, text, x, y, color, backgroundColor, outlineColor, dropShadow, displayMode);
            }
            slot.matrix.set(poseStack.last().pose());

            for (int i = 0; i < slot.outline.size(); i++) {
                enqueue(slot.outline.get(i), slot, displayMode, lightCoords);
            }
            for (int i = 0; i < slot.fill.size(); i++) {
                enqueue(slot.fill.get(i), slot, displayMode, lightCoords);
            }
        }

        /**
         * 把本帧收集的字形一次性推给 collector：按 RenderType 连续段分组，每段一次提交。
         */
        public void submit(LevelRenderContext context, PoseStack poseStack) {
            int total = queuedGlyphs.size();
            int from = 0;
            while (from < total) {
                RenderType type = queuedTypes.get(from);
                int to = from + 1;
                while (to < total && queuedTypes.get(to) == type) {
                    to++;
                }
                final int start = from;
                final int end = to;
                context.submitNodeCollector().submitCustomGeometry(poseStack, type, (pose, buffer) -> {
                    for (int i = start; i < end; i++) {
                        queuedGlyphs.get(i).render(queuedMatrices.get(i), buffer, queuedLights.getInt(i), false);
                    }
                });
                from = to;
            }
        }

        private void enqueue(TextRenderable renderable, TextSlot slot, Font.DisplayMode displayMode, int lightCoords) {
            queuedGlyphs.add(renderable);
            queuedMatrices.add(slot.matrix);
            queuedTypes.add(renderable.renderType(displayMode));
            queuedLights.add(lightCoords);
        }

        private void rebuildSlot(TextSlot slot, FormattedCharSequence text, float x, float y, int color,
                                 int backgroundColor, int outlineColor, boolean dropShadow,
                                 Font.DisplayMode displayMode) {
            slot.x = x;
            slot.y = y;
            slot.color = color;
            slot.backgroundColor = backgroundColor;
            slot.outlineColor = outlineColor;
            slot.dropShadow = dropShadow;
            slot.displayMode = displayMode;
            slot.valid = true;
            slot.outline.clear();
            slot.fill.clear();

            Font font = ToolList.mc.font;
            if (outlineColor != 0) {
                // 黑边先入队、填充后入队，保证填充盖在黑边上
                extractTarget = slot.outline;
                font.prepare8xTextOutline(text, x, y, outlineColor).visit(extractor);
                extractTarget = slot.fill;
                font.prepareText(text, x, y, color, false, false, 0).visit(extractor);
            } else {
                extractTarget = slot.fill;
                font.prepareText(text, x, y, color, dropShadow, false, backgroundColor).visit(extractor);
            }
        }

        private static final class TextSlot {
            private float x;
            private float y;
            private int color;
            private int backgroundColor;
            private int outlineColor;
            private boolean dropShadow;
            private Font.DisplayMode displayMode;
            private boolean valid;
            private final ObjectArrayList<TextRenderable> outline = new ObjectArrayList<>();
            private final ObjectArrayList<TextRenderable> fill = new ObjectArrayList<>();
            private final Matrix4f matrix = new Matrix4f();

            private boolean matches(float x, float y, int color, int backgroundColor, int outlineColor,
                                    boolean dropShadow, Font.DisplayMode displayMode) {
                return valid
                        && Float.compare(this.x, x) == 0
                        && Float.compare(this.y, y) == 0
                        && this.color == color
                        && this.backgroundColor == backgroundColor
                        && this.outlineColor == outlineColor
                        && this.dropShadow == dropShadow
                        && this.displayMode == displayMode;
            }
        }

        public boolean isContentNumber() {
            return true;
        }

        public void drawTextEffect(LevelRenderContext context, int charIndex, double charIndexLength, float x, float y, FormattedCharSequence text, DamageData data) {

            PoseStack poseStack = context.poseStack();
            Font font = ToolList.mc.font;

            float actualAnimation = animation - charIndex * 0.8f;
            if (actualAnimation < 0) return;

            float charWidth = font.width(text);      // 本字的排版宽度（advance）
            float pivotX = x + charWidth / 2f;       // x 本身已是行内偏移，直接加半宽
            float pivotY = y + font.lineHeight / 2f;                     // 字形可见区中心；用 font.lineHeight/2f(=4.5) 也行，见下

            poseStack.scale(0.8f, 1, 2);
            poseStack.translate(pivotX, pivotY, 0);  // 原点搬到字心
            if (actualAnimation < 7) {
                float fadeInScale = 1 + (7 - actualAnimation) / 7;
                float bounce = Mth.sin(6 * Math.PI * actualAnimation / 7) * 0.3f * (7 - actualAnimation) / 7;
                poseStack.scale(fadeInScale, fadeInScale, 1);
                poseStack.scale(1 + bounce * 1.3f, 1 - bounce, 1);
            }

            float fadeOutStartAnimation = 32 + charIndex * 0.4f;
            actualAnimation += charIndex * 0.4f;
            if(actualAnimation > fadeOutStartAnimation) {
                shouldNotReplaced = true;
                float fadeOutScale = Math.max(0, 1 - (actualAnimation - fadeOutStartAnimation) / 2f);
                poseStack.scale(fadeOutScale, fadeOutScale, fadeOutScale);

                if(fadeOutScale <= 0 && charIndex == charIndexLength - 1) {
                    shouldRemoved = true;
                }
            }

            poseStack.translate(-pivotX, -pivotY, 0);

            submitText(context,
                    poseStack,
                    x, y,
                    text,
                    true,
                    Font.DisplayMode.SEE_THROUGH,
                    LightCoordsUtil.FULL_BRIGHT,
                    lerpColor(charIndex / charIndexLength, data.colorFade1, data.colorFade2),
                    0,
                    0xFF000000);
        }

    }

    public static class DecorationDamageData extends DamageData {

        private final String text;
        private final boolean specialFadeMode;

        public DecorationDamageData(Vec3 position, String text, int colorFade1, int colorFade2, boolean isCritical, boolean isLucklyCritical, boolean specialFadeMode) {
            super(position, 0, colorFade1, colorFade2, isCritical, isLucklyCritical, false, false);
            this.text = Objects.requireNonNull(text);
            this.specialFadeMode = specialFadeMode;
            this.shouldNotReplaced = true;
        }

        public String getDamageText() {
            StringBuilder builder = new StringBuilder(text);
            if (isCritical) {
                builder.append("!!");
                if (isLucklyCritical) {
                    builder.append('!');
                }
            }
            return builder.toString();
        }

        public boolean isContentNumber() {
            return false;
        }

        public void drawTextEffect(LevelRenderContext context, int charIndex, double charIndexLength, float x, float y, FormattedCharSequence text, DamageData data) {

            if(!specialFadeMode) {
                super.drawTextEffect(context, charIndex, charIndexLength, x, y - 24, text, data);
                return;
            }

            PoseStack poseStack = context.poseStack();
            Font font = ToolList.mc.font;

            float actualAnimation = animation - charIndex * 0.8f;
            if (actualAnimation < 0) return;

            float charWidth = font.width(text);      // 本字的排版宽度（advance）
            float pivotX = x + charWidth / 2f;       // x 本身已是行内偏移，直接加半宽
            float pivotY = y + font.lineHeight / 2f;                     // 字形可见区中心；用 font.lineHeight/2f(=4.5) 也行，见下

            poseStack.scale(0.8f, 1, 2);
            poseStack.translate(pivotX, pivotY, 0);  // 原点搬到字心
            if (actualAnimation < 7) {
                float fadeInScale = 1 + (7 - actualAnimation) / 7;
                float bounce = Mth.sin(6 * Math.PI * actualAnimation / 7) * 0.3f * (7 - actualAnimation) / 7;
                poseStack.scale(fadeInScale, fadeInScale, 1);
                poseStack.scale(1 + bounce * 1.3f, 1 - bounce, 1);
            }

            float fadeOutStartAnimation = 32 + charIndex * 0.4f;
            actualAnimation += charIndex * 0.4f;
            if(actualAnimation > fadeOutStartAnimation) {
                float fadeOutScale = Math.max(0, 1 - (actualAnimation - fadeOutStartAnimation) / 2f);
                poseStack.scale(fadeOutScale, fadeOutScale, fadeOutScale);

                if(fadeOutScale <= 0 && charIndex == charIndexLength - 1) {
                    shouldRemoved = true;
                }
            }

            poseStack.translate(-pivotX, -pivotY, 0);

            submitText(context,
                    poseStack,
                    x, y,
                    text,
                    true,
                    Font.DisplayMode.SEE_THROUGH,
                    LightCoordsUtil.FULL_BRIGHT,
                    lerpColor(charIndex / charIndexLength, data.colorFade1, data.colorFade2),
                    0,
                    0xFF000000);
        }

    }

    protected static int lerpColor(double factor, int color1, int color2) {
        int r1 = (int) color1 >> 16 & 0xFF;
        int g1 = (int) color1 >> 8 & 0xFF;
        int b1 = (int) color1 & 0xFF;
        int a1 = (int) color1 >> 24 & 0xFF;

        int r2 = (int) color2 >> 16 & 0xFF;
        int g2 = (int) color2 >> 8 & 0xFF;
        int b2 = (int) color2 & 0xFF;
        int a2 = (int) color2 >> 24 & 0xFF;

        int r = (int) (r1 + (r2 - r1) * factor);
        int g = (int) (g1 + (g2 - g1) * factor);
        int b = (int) (b1 + (b2 - b1) * factor);
        int a = (int) (a1 + (a2 - a1) * factor);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private final Object2LongMap<DamageData> damageDataMap = new Object2LongLinkedOpenHashMap<>() {
        @Override
        public long put(DamageData damageData, long v) {
            DamageData actuallyPut = damageData;
            Boolean combine = ConfigManager.customDamageEffectCompact.getValue();
            Boolean combineAll = ConfigManager.customDamageEffectCompactAll.getValue();
            if((combine || combineAll) && damageData.isContentNumber()) {
                for (DamageData data : this.keySet()) {
                    double dist;
                    if(
                            !data.shouldNotReplaced &&
                                    (combineAll || (data.colorFade1 == damageData.colorFade1 &&
                                    data.colorFade2 == damageData.colorFade2 &&
                                    data.isCritical == damageData.isCritical &&
                                    data.isLucklyCritical == damageData.isLucklyCritical &&
                                    data.isWeakness == damageData.isWeakness &&
                                    data.isResistance == damageData.isResistance)) &&
                                    (dist = data.position.distanceTo(damageData.position)) < 6
                    ) {
                        actuallyPut = data;
                        if(combineAll) {
                            data.combineDamageWithEffect(damageData);
                        } else {
                            data.updateDamage(damageData.damage + data.damage);
                        }
                        if(dist > 2.1) data.updatePosition(damageData.position);
                        break;
                    }
                }
            }
            return super.put(actuallyPut, v);
        }
    };

    @Override
    public String getListenerName() {
        return "CustomDamageDisplay";
    }

    @Override
    public void registerListeners() {
        CustomFabricEvents.CLIENT_PACKET_EVENT.register(this::onPacket);
        LevelRenderEvents.COLLECT_SUBMITS.register(this::onCollectSubmits);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
    }

    /**
     * 伤害数据工厂，子类可以重写返回自己的 DamageData 子类来替换动画实现。
     */
    protected DamageData createDamageData(Vec3 position, int damage, int colorFade1, int colorFade2,
                                          boolean isCritical, boolean isLucklyCritical,
                                          boolean isWeakness, boolean isResistance) {
        return new DamageData(position, damage, colorFade1, colorFade2, isCritical, isLucklyCritical, isWeakness, isResistance);
    }

    private void onLastRender(LevelRenderContext context) {
    }

    private void onCollectSubmits(LevelRenderContext context) {
        // damageDataMap.object2LongEntrySet().removeIf((e) -> System.currentTimeMillis() - e.getLongValue() > 5000);
        if(!ConfigManager.customDamageEffect.getValue()) {
            return;
        }

        ObjectIterator<Object2LongMap.Entry<DamageData>> iterator = damageDataMap.object2LongEntrySet().iterator();
        while (iterator.hasNext()) {
            Object2LongMap.Entry<DamageData> entry = iterator.next();
            long damageData = entry.getLongValue();

            DamageData data = entry.getKey();
            if(System.currentTimeMillis() - damageData > 5000 || data.shouldRemoved || damageDataMap.size() > ConfigManager.customDamageEffectCount.getValue()) {
                iterator.remove();
                continue;
            }

            data.updateAnimationAndDraw(mc.getDeltaTracker().getGameTimeDeltaTicks(), context);
        }
    }

    private boolean onPacket(Packet<?> packet, PacketListener packetListener, PacketProcessor packetProcessor) {
        if(ConfigManager.customDamageEffect.getValue()) {
            if (mc.level != null) {
                if (packet instanceof ClientboundSetEntityDataPacket(
                        int id, List<SynchedEntityData.DataValue<?>> values
                )) {
                    if (mc.level.getEntity(id) instanceof ArmorStand armorStand) {
                        for (SynchedEntityData.DataValue<?> value : values) {
                            if (value.id() == 2 && value.value() instanceof Optional<?> componentOptional) {
                                if (componentOptional.isPresent() && componentOptional.get() instanceof Component component) {
                                    // logger.info(component);

                                    // CRIT      - empty[style={!italic}, siblings=[literal{✧}[style={color=white}], literal{4}[style={color=white}], literal{,}[style={color=yellow}], literal{3}[style={color=gold}], literal{5}[style={color=red}], literal{3}[style={color=red}], literal{✧}[style={color=white}]]]
                                    // NON CRIT  - empty[style={!italic}, siblings=[literal{1,862}[style={color=gray}]]]

                                    boolean isCritical = false;
                                    boolean isLucklyCritical = false; // Overload
                                    boolean isTrueDamage = false;
                                    int colorFade1 = 0;
                                    int colorFade2 = 0;
                                    StringBuilder strDmg = null;
                                    if (!component.getSiblings().isEmpty()) {
                                        a: for (Component sibling : component.getSiblings()) {
                                            String string = sibling.getString();
                                            for (int i = 0; i < string.length(); i++) {
                                                char c = string.charAt(i);
                                                if (c == '✧') {
                                                    isCritical = true;
                                                    continue;
                                                }
                                                if (c == '✯') {
                                                    isLucklyCritical = true;
                                                    continue;
                                                }
                                                if ("❤+⚔☄♞".indexOf(c) != -1) {
                                                    continue;
                                                }
                                                if (c == ',') {
                                                    continue;
                                                }
                                                if (c == '✷') {
                                                    isTrueDamage = true;
                                                    continue;
                                                }
                                                if (Character.isWhitespace(c)) {
                                                    continue;
                                                }
                                                if (Character.isDigit(c)) {
                                                    if (strDmg == null) {
                                                        strDmg = new StringBuilder();
                                                    }
                                                    strDmg.append(c);
                                                } else {
                                                    strDmg = null;
                                                    break a;
                                                }
                                            }
                                        }

                                        if(isTrueDamage) {
                                            isCritical = true;
                                            colorFade1 = new Color(0xD6, 0xFF, 0xFF).getRGB();
                                            colorFade2 = new Color(0xFF, 0xD6, 0xFF).getRGB();
                                        } else if (isCritical) {
                                            colorFade1 = Color.ORANGE.getRGB();
                                            colorFade2 = Color.RED.getRGB();
                                        } else if (component.getSiblings().size() == 1) {
                                            String string = component.getString().replace(",", "");
                                            if (StringUtils.isNumeric(string)) {
                                                strDmg = new StringBuilder(string);

                                                colorFade1 = colorFade2 = component.getSiblings().getFirst().getStyle().getColor().getValue() | 0xFF000000;
                                                if (-5592406 == colorFade1 /*Gray*/) {
                                                    colorFade1 = colorFade2 = Color.YELLOW.getRGB();
                                                }
                                            }
                                        } else {
                                            colorFade1 = colorFade2 = Color.YELLOW.getRGB();
                                        }
                                    }

                                    if (strDmg != null) {
                                        try {
                                            int damageNum = Integer.parseInt(strDmg.toString());
                                            // logger.info("Damage: " + damageNum);
                                            damageDataMap.put(createDamageData(
                                                    armorStand.position(),
                                                    damageNum,
                                                    colorFade1,
                                                    colorFade2,
                                                    isCritical,
                                                    isLucklyCritical,
                                                    false,
                                                    false
                                            ), System.currentTimeMillis());

                                            if(isTrueDamage && !ConfigManager.customDamageEffectDontPopText.getValue()) {
                                                damageDataMap.put(
                                                        new DecorationDamageData(
                                                                armorStand.position(),
                                                                "真伤",
                                                                colorFade1,
                                                                colorFade2,
                                                                isCritical,
                                                                isLucklyCritical,
                                                                false
                                                        ), System.currentTimeMillis()
                                                );
                                            }

                                            mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
                                            return true;
                                        } catch (NumberFormatException e) {
                                            logger.catching(e);
                                        }
                                    }
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

}
