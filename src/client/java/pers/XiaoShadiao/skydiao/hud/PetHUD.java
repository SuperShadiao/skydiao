package pers.XiaoShadiao.skydiao.hud;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.Nullable;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;
import pers.XiaoShadiao.skydiao.utils.pet.PetCache;
import pers.XiaoShadiao.skydiao.utils.text.LegacyText;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * 当前宠物 HUD：图标、等级名称和宠物物品，参考 SkyblockAddons 的 Pet Display。
 */
public class PetHUD extends XSDHUD {

    private static final int HELD_ITEM_OFF = 0;
    private static final int HELD_ITEM_ICON = 2;
    private static final int ICON_SIZE = 16;
    private static final int WHITE = 0xFFFFFFFF;

    private static final Component PREVIEW_NAME = LegacyText.parse("§7[Lvl 100] §6Golden Dragon");
    private static final HeldItem PREVIEW_HELD_ITEM =
            new HeldItem("", LegacyText.parse("§6Minos Relic"), new ItemStack(Items.GOLD_NUGGET));

    /** 图标为空表示 NEU 数据里没有这个物品，只能显示名称。 */
    private record HeldItem(String id, Component name, ItemStack icon) {
    }

    private @Nullable HeldItem heldItemCache;

    @Override
    public void runRegister() {
        PetCache.INSTANCE.init();
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("skydiao", "pet_hud"), this);
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter, boolean force) {
        if (mc.player == null || (!force && !ConfigManager.petHUD.getValue())) {
            return;
        }
        PetCache.Pet pet = PetCache.INSTANCE.current();
        if (pet == null && !force) {
            return;
        }

        ItemStack icon = pet == null ? new ItemStack(Items.PLAYER_HEAD) : pet.stack();
        Component name = pet == null ? PREVIEW_NAME : pet.displayName();
        HeldItem heldItem = null;
        int heldItemStyle = ConfigManager.petHUDHeldItem.getValue();
        if (heldItemStyle != HELD_ITEM_OFF) {
            if (pet == null) {
                heldItem = PREVIEW_HELD_ITEM;
            } else if (!pet.heldItem().isEmpty()) {
                heldItem = resolveHeldItem(pet.heldItem());
            }
        }

        int x = 8;
        int y = context.guiHeight() / 2 - 60;
        // 有第二行时宠物图标放大一倍，占满两行
        int scale = heldItem == null ? 1 : 2;
        Matrix3x2fStack pose = context.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale);
        context.fakeItem(icon, 0, 0);
        pose.popMatrix();

        int textX = x + ICON_SIZE * scale + 3;
        context.text(mc.font, name, textX, y + 4, WHITE, true);
        if (heldItem == null) {
            return;
        }
        int lineY = y + ICON_SIZE;
        if (heldItemStyle == HELD_ITEM_ICON && !heldItem.icon().isEmpty()) {
            String label = "Held Item: ";
            context.text(mc.font, label, textX, lineY + 4, WHITE, true);
            context.fakeItem(heldItem.icon(), textX + mc.font.width(label), lineY);
        } else {
            context.text(mc.font, Component.literal("Held Item: ").append(heldItem.name()), textX, lineY + 4, WHITE, true);
        }
    }

    private HeldItem resolveHeldItem(String id) {
        HeldItem cached = heldItemCache;
        if (cached != null && cached.id().equals(id)) {
            return cached;
        }
        NeuItemRepository repository = NeuItemRepository.INSTANCE;
        HeldItem result = repository.find(id)
                .map(item -> {
                    ItemStack icon = repository.createItemStack(item);
                    return new HeldItem(id, LegacyText.parse(item.displayName()),
                            icon.is(Items.BARRIER) ? ItemStack.EMPTY : icon);
                })
                .orElseGet(() -> new HeldItem(id, Component.literal(prettify(id)), ItemStack.EMPTY));
        // NEU 数据是后台加载的，加载完之前不缓存
        if (repository.isLoaded()) {
            heldItemCache = result;
        }
        return result;
    }

    /** {@code PET_ITEM_LUCKY_CLOVER} -> {@code Lucky Clover} */
    private static String prettify(String id) {
        String name = id.startsWith("PET_ITEM_") ? id.substring("PET_ITEM_".length()) : id;
        return Arrays.stream(name.split("_"))
                .filter(word -> !word.isEmpty())
                .map(word -> word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(" "));
    }

    @Override
    public void renderEffect(GuiGraphicsExtractor context, DeltaTracker tickCounter, boolean force, HudOffsetAndScale settings) {
    }

    @Override
    public String getHudName() {
        return "PetHUD";
    }
}
