package pers.XiaoShadiao.skydiao.eventbuslistener;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.EntityHitResult;
import org.apache.commons.io.FileUtils;
import pers.XiaoShadiao.skydiao.eventbuslistener.macro.MacroManagerListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.HeadTextures;
import pers.XiaoShadiao.skydiao.utils.PlayerProfileStore;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.pathfinderv2.BlockHelper;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class FairySoulTracker extends AbstractListener implements PlayerProfileStore.ProfileAwareCache {

    private final Map<String, Set<BlockPos>> foundFairySoulPos = new HashMap<>();
    private boolean isTracking;
    private boolean usePathfinder;
    private final Set<BlockPos> collectedPoses = new HashSet<>();

    private BlockPos currentTrackingPos;

    private int emptyFlag = 0;

    @Override
    public String getListenerName() {
        return "FairySoulTracker";
    }

    @Override
    public void registerListeners() {
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onUnload);
        CustomFabricEvents.ON_INGAME_CLICK.register(this::onIngameClick);
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);

        PlayerProfileStore.register(this);
    }

    private void onTick(Minecraft mc) {
        if(mc.level == null || mc.player == null || !isTracking || !StatusManager.get().hasStatus()) {
            currentTrackingPos = null;
            return;
        }

        Set<BlockPos> foundPos = foundFairySoulPos.getOrDefault(StatusManager.get().getMode(), Set.of());

        collectedPoses.removeAll(foundPos);
        if(currentTrackingPos != null && foundPos.contains(currentTrackingPos)) {
            currentTrackingPos = null;
        }

        if(currentTrackingPos == null) {
            if(collectedPoses.isEmpty()) {
                if(emptyFlag++ >= 3) {
                    ToolList.printChatMessage(Component.literal("§a[小沙雕] §a当前区域的§d仙女魂§a已全部寻找. §e若当前仍然存在未找到的仙女魂, 可能是因为太远未加载出来, 请尝试换一个位置再次尝试指令"));
                    stopTrack();
                }
                return;
            }
            currentTrackingPos = collectedPoses.stream().min(Comparator.comparingDouble(p -> p.distSqr(mc.player.blockPosition()))).orElse(null);
            if(usePathfinder) {
                MacroManagerListener.pathFinderV2Executor.stopExecution();
                MacroManagerListener.pathFinderV2Executor.startExecution(tryFindStandablePos(currentTrackingPos));
                MacroManagerListener.pathFinderV2Executor.pauseExecution();
            }
        } else {
            emptyFlag = 0;
        }

        if(usePathfinder && currentTrackingPos != null && !MacroManagerListener.pathFinderV2Executor.isRunning()) {
            MacroManagerListener.pathFinderV2Executor.startExecution(tryFindStandablePos(currentTrackingPos));
            MacroManagerListener.pathFinderV2Executor.pauseExecution();
        }
    }

    private BlockPos tryFindStandablePos(BlockPos pos0) {
        BlockPos.MutableBlockPos pos = pos0.mutable();

        for (int x = -3; x < 3; x++) {
            for (int y = -1; y < 1; y++) {
                for (int z = -3; z < 3; z++) {
                    pos.set(pos0);
                    pos.move(x, y, z);
                    if (!BlockHelper.hasCollision(pos) && !BlockHelper.hasCollision(pos.move(0, 1, 0))) {
                        pos.set(pos0);
                        pos.move(x, y, z);
                        return pos.immutable();
                    }
                }
            }
        }

        return pos0;
    }

    private boolean onIngameClick(CustomFabricEvents.ClickType clickType) {
        if(mc.hitResult instanceof EntityHitResult entityHitResult && entityHitResult.getEntity() instanceof ArmorStand armorStand) {
            if(StatusManager.get().hasStatus() && isFairySoulEntity(armorStand)) {
                foundFairySoulPos.computeIfAbsent(StatusManager.get().getMode(), k -> new HashSet<>()).add(toFairySoulPos(armorStand));
                save();
            }
        }
        return false;
    }

    private void onUnload(Minecraft mc, ClientLevel level) {
        isTracking = false;
        collectedPoses.clear();
        if(!foundFairySoulPos.isEmpty()) save();
    }

    private void onLastRender(LevelRenderContext context) {
        if(mc.level == null) return;

        if(!isTracking) return;
        if(!StatusManager.get().hasStatus()) return;

        RenderUtils.WorldRender wrFill = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_FILL);
        RenderUtils.WorldRender wrLine = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);

        Set<BlockPos> foundPos = foundFairySoulPos.getOrDefault(StatusManager.get().getMode(), Set.of());
        for (Entity entity : mc.level.entitiesForRendering()) {
            if(isFairySoulEntity(entity)) {
                BlockPos pos = toFairySoulPos(entity);
                if (!foundPos.contains(pos)) {
                    collectedPoses.add(pos);
                    RenderUtils.renderESP(wrFill, pos, 1f, 0.2f, 0.5f, 1, true);
                    RenderUtils.renderESP(wrLine, pos, 1f, 0.2f, 0.5f, 1, false);
                }
            }
        }

        wrFill.finishDraw();
        wrLine.finishDraw();
    }

    private boolean isFairySoulEntity(Entity entity) {
        if(!(entity instanceof ArmorStand armorStand)) return false;
        return isFairySoulEntity(armorStand);
    }

    private boolean isFairySoulEntity(ArmorStand armorStand) {
        return Objects.equals(ToolList.getInstance().getSkullBase64(armorStand.getItemBySlot(EquipmentSlot.HEAD)), HeadTextures.FAIRY_SOUL);
    }

    private BlockPos toFairySoulPos(Entity entity) {
        return BlockPos.containing(entity.getEyePosition());
    }

    public void resetCurrentArea() {
        if(StatusManager.get().hasStatus()) {
            foundFairySoulPos.remove(StatusManager.get().getMode());
            save();
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §e已重置当前区域的§d仙女魂"));
        }
    }

    public void startTrack(boolean usePathfinder) {
        MacroManagerListener.pathFinderV2Executor.stopExecution();
        currentTrackingPos = null;
        if(StatusManager.get().hasStatus()) {
            PlayerProfileStore.syncPlayer();
            isTracking = true;
            this.usePathfinder = usePathfinder;
            emptyFlag = 0;

            ToolList.printChatMessage(Component.literal("§a[小沙雕] 开始追踪当前区域的所有§d仙女魂"));
        }
    }

    public void stopTrack() {
        isTracking = false;
        if(usePathfinder) {
            MacroManagerListener.pathFinderV2Executor.stopExecution();
        }
        usePathfinder = false;
        currentTrackingPos = null;

        ToolList.printChatMessage(Component.literal("§a[小沙雕] §e已停止追踪当前区域的§d仙女魂"));
    }

    private Path fileCache;

    private Path file() {
        Path path = PlayerProfileStore.currentFile("fairy-soul");
        try {
            if(!Objects.equals(fileCache, path)) {
                fileCache = path;
                Files.createDirectories(path.getParent());
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return path;
    }

    @Override
    public void flushBeforeProfileChange() {
        if(PlayerProfileStore.isUnknownProfile()) return;
        save();
    }

    @Override
    public void reloadForProfile(boolean migrateUnknownData) {
        if(PlayerProfileStore.isUnknownProfile()) return;
        read();
    }

    private void read() {
        foundFairySoulPos.clear();
        try {
            JsonObject jo = JsonParser.parseString(FileUtils.readFileToString(file().toFile(), StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : jo.entrySet()) {
                String key = entry.getKey();
                JsonArray value = entry.getValue().getAsJsonArray();
                for (JsonElement jsonElement : value) {
                    JsonArray pos = jsonElement.getAsJsonArray();
                    BlockPos blockPos = new BlockPos(
                            pos.get(0).getAsInt(),
                            pos.get(1).getAsInt(),
                            pos.get(2).getAsInt());
                    foundFairySoulPos.computeIfAbsent(key, k -> new HashSet<>()).add(blockPos);
                }
            }
        } catch (IOException _) {}
    }

    private void save() {
        try {
            JsonObject jo = new JsonObject();
            foundFairySoulPos.forEach((key, value) -> {
                JsonArray jsonArray = new JsonArray();
                for (BlockPos blockPos : value) {
                    JsonArray pos = new JsonArray();
                    pos.add(blockPos.getX());
                    pos.add(blockPos.getY());
                    pos.add(blockPos.getZ());
                    jsonArray.add(pos);
                }
                jo.add(key, jsonArray);
            });
            FileUtils.writeStringToFile(file().toFile(), jo.toString(), StandardCharsets.UTF_8);
        } catch (IOException _) {}
    }

}
