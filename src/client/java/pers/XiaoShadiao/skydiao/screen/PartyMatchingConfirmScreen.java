package pers.XiaoShadiao.skydiao.screen;

import it.unimi.dsi.fastutil.objects.Object2BooleanLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2BooleanMap;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.component.ResolvableProfile;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.utils.OnlinePlayerList;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.partymatching.PartyMatchingInfo;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class PartyMatchingConfirmScreen extends Screen {

    public enum ConfirmResult {
        CONFIRM,
        CANCELLED,
        TIMEOUT,
    }

    private final String me;

    private final PartyMatchingInfo partyMatchingInfo;
    private final long endTime;
    private final long durationTime;

    private final Consumer<ConfirmResult> callback;
    private ConfirmResult confirmResult;

    private double fadeInAnimation;

    private int autoCloseTick = 10;

    private boolean soundNotified = false;
    private final Object2BooleanMap<String> playerConfirmState = new Object2BooleanLinkedOpenHashMap<>();

    private final Map<String, PlayerConfirmStateAnimation> playerConfirmStateAnimation = new HashMap<>();

    private final OpButton acceptButton;
    private final OpButton rejectButton;
    private final OpButton hideScreenButton;
    private int currentMainContentAlpha;

    private boolean handledNonSkydiaoUser;

    private Screen parent;

    public void setParentScreen(Screen parent) {
        this.parent = parent;
    }

    public PartyMatchingConfirmScreen(String selfPlayerName, PartyMatchingInfo partyMatchingInfo, Consumer<ConfirmResult> callback) {
        Objects.requireNonNull(partyMatchingInfo);
        super(Component.literal("匹配确认页面"));
        this.callback = new Consumer<>() {
            boolean isCalled = false;
            @Override
            public void accept(ConfirmResult confirmResult) {
                if (!isCalled) {
                    isCalled = true;
                    AbstractListener.delayTickExecutor.delayExec(() -> callback.accept(confirmResult), 7);
                }
            }
        };
        durationTime = partyMatchingInfo.durationMillsTime();
        endTime = partyMatchingInfo.initMillsTime() + durationTime;
        this.me = selfPlayerName;
        this.partyMatchingInfo = partyMatchingInfo;

        acceptButton = new OpButton(70, 20, Component.literal("接受"), b -> {
            playerConfirmState.put(me, true);
            partyMatchingInfo.sendConfirmStatePacket(true);
        }, new Color(0, 75, 0));
        rejectButton = new OpButton(70, 20, Component.literal("拒绝"), b -> {
            playerConfirmState.put(me, false);
            partyMatchingInfo.sendConfirmStatePacket(false);
            closeScreen(ConfirmResult.CANCELLED);
        }, new Color(75, 0, 0));

        hideScreenButton = new OpButton(100, 20, Component.literal("隐藏页面"), b -> {
            onClose();
        }, new Color(0, 75, 0));
        hideScreenButton.visible = false;
    }

    private void updateHideScreenButton() {
        hideScreenButton.visible = true;
        rejectButton.visible = false;
        acceptButton.visible = false;
    }

    private boolean isExpired() {
        return System.currentTimeMillis() >= endTime;
    }

    private boolean isMeAccepted() {
        return playerConfirmState.getBoolean(me);
    }

    public boolean containsMe() {
        return partyMatchingInfo.partyMemberNames().contains(me);
    }

    public void flagPlayerConfirm(String playerName, boolean isConfirm) {
        playerConfirmState.put(playerName, isConfirm);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return ToolList.getInstance().isDevEnvironment();
    }

    @Override
    public void onClose() {
        if(callback != null) {
            if(confirmResult != null) {
                minecraft.execute(() -> callback.accept(confirmResult));
            } else {
                ToolList.addThreadedTask(() -> {
                    while(true) {
                        Thread.sleep(50);
                        minecraft.execute(this::tick);
                        if(confirmResult != null) {
                            minecraft.execute(() -> callback.accept(confirmResult));
                            return null;
                        }
                    }
                });
            }
        }
        if(minecraft.gui.screen() == this) {
            minecraft.gui.setScreen(parent);
        }
    }

    @Override
    protected void init() {
        addRenderableWidget(acceptButton);
        addRenderableWidget(rejectButton);
        addRenderableWidget(hideScreenButton);

        repositionElements();
    }

    @Override
    protected void repositionElements() {
        acceptButton.setX(width / 2 + 15);
        acceptButton.setY(height / 2 + 42);
        rejectButton.setX(width / 2 - acceptButton.getWidth() - 15);
        rejectButton.setY(height / 2 + 42);

        hideScreenButton.setX(width / 2 - hideScreenButton.getWidth() / 2);
        hideScreenButton.setY(height / 2 + 42);
    }

    @Override
    public void tick() {
        if(isMeAccepted()) {
            updateHideScreenButton();
        }
        List<String> confirmPlayers = new ArrayList<>(partyMatchingInfo.partyMemberNames());
        for (Object2BooleanMap.Entry<String> entry : playerConfirmState.object2BooleanEntrySet()) {
            PlayerConfirmStateAnimation stateAnimation = playerConfirmStateAnimation.computeIfAbsent(entry.getKey(), k -> new PlayerConfirmStateAnimation());
            if(entry.getBooleanValue()) {
                confirmPlayers.remove(entry.getKey());
                stateAnimation.setState(PlayerConfirmStateAnimation.State.ACCEPTED);
            } else {
                // Denied
                confirmResult = ConfirmResult.CANCELLED;
                stateAnimation.setState(PlayerConfirmStateAnimation.State.REJECTED);
                if(autoCloseTick-- <= 0) {
                    closeScreen(ConfirmResult.CANCELLED);
                }
                return;
            }
        }
        if(confirmPlayers.isEmpty()) {
            confirmResult = ConfirmResult.CONFIRM;
            if(autoCloseTick-- <= 0) {
                closeScreen(ConfirmResult.CONFIRM);
            }
            return;
        }

        if(isExpired()) {
            if(handledNonSkydiaoUser) {
                closeScreen(ConfirmResult.TIMEOUT);
            } else {
                handledNonSkydiaoUser = true;
                boolean flag = false;
                for (String playerName : partyMatchingInfo.partyMemberNames()) {
                    if(!OnlinePlayerList.isPlayerNameOnline(playerName)) {
                        flagPlayerConfirm(playerName, true);
                        flag = true;
                    }
                }
                if(flag) {
                    ToolList.printChatMessage(Component.literal("§a[小沙雕] §e部分不处于小沙雕网络系统的玩家响应超时, 已自动视为同意"));
                }
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public void closeScreen(ConfirmResult result) {
        confirmResult = result;
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {

        if(parent != null) {
            parent.extractRenderState(graphics, mouseX, mouseY, a);
        }

        int heightExtension = 70;
        int opBgColor = 0x111111 | (230 << 24);

        if(fadeInAnimation < 30) fadeInAnimation += a * 3;

        if(fadeInAnimation < 20) {
            int bgAlpha = (int) (fadeInAnimation / 20 * 100);
            graphics.fill(0, 0, width, height, bgAlpha << 24);
            if(fadeInAnimation < 5) {
                int alpha = (int) (fadeInAnimation / 5.0 * 210);

                graphics.fill(0, height / 2, width, height / 2 + 1, 0x111111 | (alpha << 24));
            } else {
                if (!soundNotified) {
                    soundNotified = true;
                    ToolList.getInstance().playSound(SoundEvents.NOTE_BLOCK_PLING.value());
                }
                heightExtension = (int) ((fadeInAnimation - 5) / 15.0 * heightExtension);

                graphics.fill(0, height / 2 - heightExtension, width, height / 2 + 1 + heightExtension, opBgColor);
            }
        } else {
            graphics.fill(0, 0, width, height, 100 << 24); // bg
            graphics.fill(0, height / 2 - heightExtension, width, height / 2 + 1 + heightExtension, opBgColor); // op bg
            if(fadeInAnimation < 30) {
                int alpha = (int) ((fadeInAnimation - 20) / 10 * 255);
                setMainContentAlpha(alpha);
            } else {
                setMainContentAlpha(255);
            }
        }

        int timeBarWidth = 250;
        int timeBarHeight = 3;
        int currentTimeBarWidth = (int) (timeBarWidth * ((double) (endTime - System.currentTimeMillis()) / durationTime));
        currentTimeBarWidth = Math.max(0, currentTimeBarWidth);
        graphics.centeredText(font, partyMatchingInfo.partyTitle(), width / 2, height / 2 - heightExtension + 10, 0xFFFFFF | (currentMainContentAlpha << 24));
        graphics.fill(width / 2 - timeBarWidth / 2, height / 2 - heightExtension + 21, width / 2 + timeBarWidth / 2, height / 2 - heightExtension + 21 + timeBarHeight, (currentMainContentAlpha << 24));
        graphics.fill(width / 2 - timeBarWidth / 2, height / 2 - heightExtension + 21, width / 2 - timeBarWidth / 2 + currentTimeBarWidth, height / 2 - heightExtension + 21 + timeBarHeight, (currentMainContentAlpha << 24) | 0x11BFFF);

        graphics.centeredText(font, "§7等待其他玩家同意...", width / 2, height / 2 - heightExtension + 27, 0xFFFFFF | (currentMainContentAlpha << 24));

        int playerIconSize = 40;
        int playerIconCap = 30;
        int playerListWidth = playerIconSize * partyMatchingInfo.partyMemberNames().size() + playerIconCap * (partyMatchingInfo.partyMemberNames().size() - 1);
        // int playerListHeight = 32;
        int playerListOffX = 0;
        for (String playerName : partyMatchingInfo.partyMemberNames()) {
            ResolvableProfile profile = ResolvableProfile.createUnresolved(playerName);
            // PlayerSkinRenderCache.RenderInfo renderInfo = minecraft.playerSkinRenderCache().getOrDefault(profile);
            if(currentMainContentAlpha > 150) PlayerFaceExtractor.extractRenderState(
                    graphics,
                    profile,
                    width / 2 - playerListWidth / 2 + playerListOffX,
                    height / 2 - heightExtension + 46,
                    playerIconSize
            );
            RenderUtils.renderScrollingString(
                    graphics,
                    font,
                    Component.literal((playerName.equals(me) ? "§b" : "") + playerName),
                    width / 2 - playerListWidth / 2 + playerListOffX + playerIconSize / 2,
                    width / 2 - playerListWidth / 2 + playerListOffX - 8,
                    height / 2 - heightExtension + playerIconSize + 50,
                    width / 2 - playerListWidth / 2 + playerListOffX + playerIconSize + 8,
                    height / 2 - heightExtension + playerIconSize + 60,
                    0xFFFFFF | (currentMainContentAlpha << 24)
            );
            // graphics.centeredText(font, playerName, width / 2 - playerListWidth / 2 + playerListOffX + playerIconSize / 2, height / 2 - heightExtension + playerIconSize + 55, 0xFFFFFF | (currentMainContentAlpha << 24));
            playerConfirmStateAnimation.computeIfAbsent(playerName, k -> new PlayerConfirmStateAnimation())
                    .drawState(graphics, width / 2 - playerListWidth / 2 + playerListOffX + playerIconSize, height / 2 - heightExtension + 46, currentMainContentAlpha, a);

            playerListOffX += playerIconSize + playerIconCap;
        }

        super.extractRenderState(graphics, mouseX, mouseY, a);
    }

    private void setMainContentAlpha(int alpha) {
        for (GuiEventListener child : children()) {
            if(child instanceof IAlphaSetter alphaSetter) {
                alphaSetter.setAlpha(alpha);
            }
        }
        currentMainContentAlpha = alpha;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {}

    public class OpButton extends Button implements IAlphaSetter {

        private final Color bgColor;
        private int alpha;
        private double animation;

        public void setAlpha(int alpha) {
            this.alpha = Math.clamp(alpha, 0, 255);
        }

        public void setAlpha(float alpha) {
            setAlpha((int) (alpha * 255));
        }

        protected OpButton(int width, int height, Component message, OnPress onPress, Color bgColor) {
            super(0, 0, width, height, message, onPress, Supplier::get);
            this.bgColor = bgColor;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
            if(isHovered()) {
                if(animation < 5) animation += a * 2;
            } else {
                if(animation > 0) animation -= a * 2;
            }

            RenderUtils.drawWithCustomGlow(graphics,
                    getX(),
                    getY(),
                    getWidth(),
                    getHeight(),
                    false,
                    false,
                    5,
                    1,
                    (float) Mth.clampedLerp(animation / 5f, 0.15f, bgColor.getRed() / 255f),
                    (float) Mth.clampedLerp(animation / 5f, 0.15f, bgColor.getGreen() / 255f),
                    (float) Mth.clampedLerp(animation / 5f, 0.15f, bgColor.getBlue() / 255f),
                    alpha / 255.0f
            );

            graphics.centeredText(font, message, getX() + getWidth() / 2, getY() + getHeight() / 2 - font.lineHeight / 2, 0xFFFFFF | (alpha << 24));
        }



    }

    public interface IAlphaSetter {
        void setAlpha(int alpha);
        void setAlpha(float alpha);
    }

    public static class PlayerConfirmStateAnimation {

        public enum State {
            PENDING,
            ACCEPTED,
            REJECTED,
        }

        private State state = State.PENDING;
        private float animation;

        public void setState(State state) {
            if(state == this.state) return;
            this.state = state;
            animation = 0;
        }

        public void drawState(GuiGraphicsExtractor graphics, int x, int y, int alpha, float a) {
            animation += a;
            if(state == State.PENDING) {
                RenderUtils.drawCircleFloat(graphics, x, y, 0, 360, 5, (alpha << 24));
                RenderUtils.drawRoundedCircleFloat(graphics, x, y, 0, 360, 5, 1, 0xABABAB | (alpha << 24));

                for(int i = -1; i < 2; i++) {
                    float lerpValue = Mth.sin((animation - i * Math.PI) / 3f);
                    float color = Mth.clampedLerp(lerpValue, 55 / 255f, 225 / 255f);
                    // graphics.fill(x - 1, y - 1, x, y, new Color(color, color, color).getRGB());
                    RenderUtils.drawWithCustomGlow(
                            graphics,
                            x - 0.5f + i * 2,
                            y - 0.5f,
                            1,
                            1,
                            false,
                            false,
                            0,
                            0,
                            color, color, color, alpha / 255f
                    );
                }
            } else {
                animation = Math.min(5, animation);

                float r = state == State.ACCEPTED ? 0 : 0.78f;
                float bgr = Mth.clampedLerp(animation / 5f, r, 0f);
                float g = state == State.ACCEPTED ? 0.78f : 0;
                float bgg = Mth.clampedLerp(animation / 5f, g, 0f);
                float b = 0;
                float bgb = 0;

                RenderUtils.drawCircle(graphics, x, y, 0, 360, 5, new Color(bgr, bgg, bgb, alpha / 255f).getRGB());
                RenderUtils.drawRoundedCircleFloat(graphics, x, y, 0, 360, 5, 1, new Color(r, g, b, alpha / 255f).getRGB());

                RenderUtils.drawRoundedCircleFloat(graphics, x, y, 0, 360, 5 + Mth.clampedLerp(animation / 5f, 0, 4), 1, new Color(r, g, b, alpha / 255f * Mth.clampedLerp(animation / 5f, 1, 0)).getRGB());

                if(state == State.ACCEPTED) {
                    RenderUtils.render2DLine(graphics, x - 3f, y + 0.5f, x - 1f, y + 2.5f, 1, r, g, b, alpha / 255f);
                    RenderUtils.render2DLine(graphics, x - 1f, y + 2.5f, x + 3f, y - 1.5f, 1, r, g, b, alpha / 255f);
                } else {
                    RenderUtils.render2DLine(graphics, x - 2f, y - 2f, x + 2f, y + 2f, 1, r, g, b, alpha / 255f);
                    RenderUtils.render2DLine(graphics, x - 2f, y + 2f, x + 2f, y - 2f, 1, r, g, b, alpha / 255f);
                }
            }
        }

    }

}
