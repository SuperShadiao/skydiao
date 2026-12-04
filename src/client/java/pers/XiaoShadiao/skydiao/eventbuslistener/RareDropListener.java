package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;
import pers.XiaoShadiao.skydiao.utils.profit.IProfitTracker;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 稀有掉落检测。
 *
 * <p>聊天栏出现 RARE/PET DROP 时先记住掉落名，优先等背包增量拿到真实 ItemStack 再触发
 * {@link CustomFabricEvents#ON_RARE_ITEM_DROP}；如果物品因为背包满进入 stash，会延长等待时间，
 * 等玩家把物品从 stash 取回背包后再触发。超过等待时间仍未拿到实物时，用 NEU 模板物品兜底触发。
 */
public class RareDropListener extends AbstractListener {

    private static final Pattern RARE_DROP_PATTERN =
            Pattern.compile("^\\s*(?:RARE|VERY RARE|CRAZY RARE|INSANE|PET) DROP! (.+)$");
    private static final Pattern MAGIC_FIND_SUFFIX =
            Pattern.compile("\\s*\\(\\+[^)]*Magic Find\\)\\s*$");
    private static final Pattern PLUS_SUFFIX =
            Pattern.compile("\\s*\\(\\+[^)]*\\)\\s*$");
    private static final Pattern COCOALEECH_SUFFIX =
            Pattern.compile("\\s*\\(Cocoaleech\\)\\s*$");
    private static final Pattern AMOUNT_SUFFIX =
            Pattern.compile("\\s+x[\\d,]+\\s*$");
    private static final Pattern AMOUNT_PREFIX =
            Pattern.compile("^\\d+x\\s+(.+)$");
    private static final Pattern STASH_OVERFLOW_PATTERN =
            Pattern.compile("^One or more (?:items?|materials?) didn't fit in your inventory and were added to your (?:item|material) stash!.*$");

    /** 能解析出 ID 的掉落，等 2 秒让背包同步；超时用模板兜底。 */
    private static final long RESOLVED_WAIT_MS = 2_000L;
    /** 解析不出 ID 的掉落（附魔书、宠物等），等背包里的真实物品来定价。 */
    private static final long UNRESOLVED_WAIT_MS = 10_000L;
    /** 看到 stash 溢出提示后，给未解析掉落延长到 30 分钟，等玩家取回。 */
    private static final long STASH_WAIT_MS = 30 * 60_000L;

    private final List<PendingDrop> pendingDrops = new ArrayList<>();
    private Map<String, Integer> lastInventoryCounts = Map.of();
    private boolean inventoryInitialized;

    @Override
    public String getListenerName() {
        return "RareDropListener";
    }

    @Override
    public void registerListeners() {
        ClientReceiveMessageEvents.ALLOW_GAME.register(this::onChat);
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onWorldChange);
        if (!NeuItemRepository.INSTANCE.isLoaded()) {
            NeuItemRepository.INSTANCE.refreshAsync(false);
        }
    }

    private boolean onChat(Component text, boolean overlay) {
        if (overlay || !ConfigManager.rareDropDetector.getValue() || !ToolList.isInSkyblock()) return true;

        String message = text.getString().trim();

        // 背包满：物品进入 stash，延长未解析掉落（附魔书/宠物等）的等待时间，等取回背包后再识别；
        // 能解析出 ID 的掉落到点仍会用模板兜底触发，不会因为一直不取 stash 而漏掉。
        if (STASH_OVERFLOW_PATTERN.matcher(message).matches()) {
            long deadline = System.currentTimeMillis() + STASH_WAIT_MS;
            for (PendingDrop pending : pendingDrops) {
                if (pending.resolvedId == null) {
                    pending.deadline = Math.max(pending.deadline, deadline);
                }
            }
            return true;
        }

        Matcher matcher = RARE_DROP_PATTERN.matcher(message);
        if (!matcher.matches()) return true;

        String itemName = cleanItemName(matcher.group(1));
        if (itemName.isEmpty()) return true;

        // 聊天名能在 NEU 仓库唯一匹配且有价格：直接触发，不再等背包
        Optional<String> neuId = NeuItemRepository.INSTANCE.findInternalNameByDisplayName(itemName);
        if (neuId.isPresent()) {
            OptionalDouble price = IProfitTracker.getItemPrice(neuId.get());
            if (price.isPresent()) {
                CustomFabricEvents.fireRareItemDropIfRare(currentSource(), neuId.get(), itemName,
                        IProfitTracker.createExampleItem(neuId.get()), price.getAsDouble());
                return true;
            }
        }

        // 仓库名无法唯一解析（附魔书、宠物等）：挂起，等背包实物来定价
        String resolvedId = IProfitTracker.resolveItemId(itemName);
        double unitPrice = 0;
        if (resolvedId != null) {
            OptionalDouble price = IProfitTracker.getItemPrice(resolvedId);
            if (price.isPresent()) {
                unitPrice = price.getAsDouble();
            } else {
                resolvedId = null;
            }
        }

        long wait = resolvedId == null ? UNRESOLVED_WAIT_MS : RESOLVED_WAIT_MS;
        pendingDrops.add(new PendingDrop(itemName, resolvedId, unitPrice, System.currentTimeMillis() + wait));
        return true;
    }

    private void onTick(Minecraft mc) {
        if (mc.player == null || mc.level == null
                || !ConfigManager.rareDropDetector.getValue()
                || !ToolList.isInSkyblock() || !StatusManager.get().isInSkyblock()) {
            resetState();
            return;
        }

        Map<String, Integer> counts = new HashMap<>();
        Map<String, ItemStack> samples = new HashMap<>();
        for (ItemStack stack : mc.player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty()) continue;

            String apiId = ToolList.getInstance().tryGetSkyblockItemApiId(stack);
            if (apiId.isEmpty()) continue;

            counts.merge(apiId, stack.getCount(), Integer::sum);
            samples.putIfAbsent(apiId, stack);
        }

        if (inventoryInitialized) {
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                int added = entry.getValue() - lastInventoryCounts.getOrDefault(entry.getKey(), 0);
                if (added > 0) {
                    tryMatchPending(entry.getKey(), samples.get(entry.getKey()));
                }
            }
        }

        lastInventoryCounts = counts;
        inventoryInitialized = true;
        expirePendingDrops();
    }

    private void tryMatchPending(String apiId, ItemStack stack) {
        String baseId = ToolList.getInstance().tryGetSkyblockItemId(stack);
        String displayName = stack.getHoverName().getString();

        for (Iterator<PendingDrop> iterator = pendingDrops.iterator(); iterator.hasNext(); ) {
            PendingDrop pending = iterator.next();
            if (!matches(pending, apiId, baseId, displayName)) continue;

            iterator.remove();

            OptionalDouble stackPrice = IProfitTracker.getItemPrice(apiId);
            double unitPrice = stackPrice.orElse(pending.unitPrice);
            if (unitPrice <= 0) return;

            ItemStack exampleItem = stack.copy();
            exampleItem.setCount(1);
            CustomFabricEvents.fireRareItemDropIfRare(currentSource(),
                    apiId, displayName, exampleItem, unitPrice);
            return;
        }
    }

    private void expirePendingDrops() {
        long now = System.currentTimeMillis();

        for (Iterator<PendingDrop> iterator = pendingDrops.iterator(); iterator.hasNext(); ) {
            PendingDrop pending = iterator.next();
            if (now < pending.deadline) continue;

            iterator.remove();
            if (pending.resolvedId == null || pending.unitPrice <= 0) continue;

            ItemStack template = IProfitTracker.createExampleItem(pending.resolvedId);
            CustomFabricEvents.fireRareItemDropIfRare(currentSource(),
                    pending.resolvedId, pending.displayName, template, pending.unitPrice);
        }
    }

    private static boolean matches(PendingDrop pending, String apiId, String baseId, String stackDisplayName) {
        if (pending.resolvedId != null) {
            return pending.resolvedId.equals(apiId) || pending.resolvedId.equals(baseId);
        }

        String pendingName = normalize(pending.displayName);
        String stackName = normalize(stackDisplayName);
        return !pendingName.isEmpty() && (stackName.contains(pendingName) || pendingName.contains(stackName));
    }

    private static String cleanItemName(String raw) {
        String name = raw.trim();
        name = MAGIC_FIND_SUFFIX.matcher(name).replaceFirst("");
        name = PLUS_SUFFIX.matcher(name).replaceFirst("");
        name = COCOALEECH_SUFFIX.matcher(name).replaceFirst("");
        name = AMOUNT_SUFFIX.matcher(name).replaceFirst("");

        // Hypixel 部分稀有掉落会把物品名整个包在括号里，例如 “(Judgement Core)”
        if (name.length() > 2 && name.startsWith("(") && name.endsWith(")")) {
            name = name.substring(1, name.length() - 1).trim();
        }

        Matcher amountPrefix = AMOUNT_PREFIX.matcher(name);
        if (amountPrefix.matches()) {
            name = amountPrefix.group(1).trim();
        }
        return name;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("§.", "").trim().toLowerCase(Locale.ROOT);
    }

    private static String currentSource() {
        String mode = StatusManager.get().getMode();
        return mode == null || mode.isBlank() ? "RareDrop" : mode;
    }

    private void onWorldChange(Minecraft mc, ClientLevel level) {
        resetState();
    }

    private void resetState() {
        pendingDrops.clear();
        lastInventoryCounts = Map.of();
        inventoryInitialized = false;
    }

    private static final class PendingDrop {
        private final String displayName;
        private final String resolvedId;
        private final double unitPrice;
        private long deadline;

        private PendingDrop(String displayName, String resolvedId, double unitPrice, long deadline) {
            this.displayName = displayName;
            this.resolvedId = resolvedId;
            this.unitPrice = unitPrice;
            this.deadline = deadline;
        }
    }
}
