package pers.XiaoShadiao.skydiao.screen;

import com.mojang.blaze3d.Blaze3D;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import pers.XiaoShadiao.skydiao.config.IslandCosmeticConfig;
import pers.XiaoShadiao.skydiao.config.IslandCosmeticConfig.BlockCondition;
import pers.XiaoShadiao.skydiao.config.IslandCosmeticConfig.Entry;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.IslandCosmeticListener;

import java.io.File;
import java.util.function.Consumer;

public class IslandCosmeticConfigScreen extends Screen {

    private static final int LIST_TOP = 44;
    private static final int LIST_BOTTOM_MARGIN = 110;

    private final Screen parent;
    private final IslandCosmeticConfig config;

    private VideoList videoList;
    private Button editVideoButton;
    private Button deleteVideoButton;
    private Button blockConditionButton;

    public IslandCosmeticConfigScreen() {
        this(null);
    }

    public IslandCosmeticConfigScreen(Screen parent) {
        super(Component.literal("岛屿装饰品设置"));
        this.parent = parent;
        this.config = AbstractListener.islandCosmeticListener.getConfig().copy();
    }

    @Override
    protected void init() {
        int listHeight = Math.max(40, height - LIST_TOP - LIST_BOTTOM_MARGIN);
        videoList = new VideoList(minecraft, width - 20, listHeight, LIST_TOP, 28);
        videoList.setX(10);
        addRenderableWidget(videoList);

        StringWidget titleWidget = new StringWidget(title, font);
        titleWidget.setPosition((width - font.width(title)) / 2, 10);
        addRenderableWidget(titleWidget);

        Component header = Component.literal("视频列表 (视频文件放在 videos 文件夹)");
        StringWidget headerWidget = new StringWidget(header, font);
        headerWidget.setPosition(10 + (width - 20 - font.width(header)) / 2, 30);
        addRenderableWidget(headerWidget);

        int gap = 4;
        int contentWidth = width - 20;
        int buttonWidth = (contentWidth - gap * 3) / 4;
        int firstRowY = height - 78;
        int secondRowY = height - 54;

        int x = 10;
        addRenderableWidget(Button.builder(Component.literal("添加视频"), _ -> openVideoEditor(null))
                .bounds(x, firstRowY, buttonWidth, 20).build());
        x += buttonWidth + gap;
        editVideoButton = addRenderableWidget(Button.builder(Component.literal("编辑视频"), _ -> editSelectedVideo())
                .bounds(x, firstRowY, buttonWidth, 20).build());
        x += buttonWidth + gap;
        deleteVideoButton = addRenderableWidget(Button.builder(Component.literal("删除视频"), _ -> confirmDeleteVideo())
                .bounds(x, firstRowY, buttonWidth, 20).build());
        x += buttonWidth + gap;
        blockConditionButton = addRenderableWidget(Button.builder(Component.literal("岛主方块验证"), _ -> openBlockConditions())
                .bounds(x, firstRowY, buttonWidth, 20).build());

        addRenderableWidget(Button.builder(Component.literal("打开视频文件夹"), _ -> openVideoFolder())
                .bounds(width / 2 - 105, secondRowY, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("完成"), _ -> onClose())
                .bounds(width / 2 + 5, secondRowY, 100, 20).build());

        videoList.updateEntries();
        updateButtonStates();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(font, blockSummary(), width / 2, height - 96, 0xFFFFFFFF);
        graphics.centeredText(font, Component.literal("§7该设置调整后仅自己可见... 仅供自己装饰或整活用"), width / 2, height - 28, 0xFFFFFFFF);
    }

    private Component blockSummary() {
        VideoEntry selected = videoList == null ? null : videoList.getSelected();
        if (selected == null) {
            return Component.literal("§7选中一个视频后可编辑它自己的岛主方块验证");
        }

        Entry entry = selected.entry;
        if (entry.blocks.isEmpty()) {
            return Component.literal("§7选中视频岛主方块验证: §f未设置 §7(不验证)");
        }
        int unsatisfied = unsatisfiedCount(entry);
        String status = unsatisfied < 0 ? "§7未知" : (unsatisfied == 0 ? "§a全部满足" : "§c" + unsatisfied + " 项不满足");
        return Component.literal("§7选中视频岛主方块验证: §f" + entry.blocks.size() + " 项  " + status);
    }

    private int unsatisfiedCount(Entry entry) {
        if (minecraft == null || minecraft.level == null) return -1;
        int bad = 0;
        for (BlockCondition condition : entry.blocks) {
            Block block = IslandCosmeticListener.resolveBlock(condition.block);
            if (block == null || !minecraft.level.getBlockState(new BlockPos(condition.x, condition.y, condition.z)).is(block)) {
                bad++;
            }
        }
        return bad;
    }

    private void applyConfig() {
        AbstractListener.islandCosmeticListener.applyConfig(config.copy());
    }

    private void updateButtonStates() {
        if (editVideoButton == null) return;
        boolean hasSelection = videoList != null && videoList.getSelected() != null;
        editVideoButton.active = hasSelection;
        deleteVideoButton.active = hasSelection;
        blockConditionButton.active = hasSelection;
    }

    private void openVideoEditor(Entry entry) {
        minecraft.gui.setScreen(new VideoEditorScreen(entry));
    }

    private void editSelectedVideo() {
        VideoEntry entry = videoList.getSelected();
        if (entry != null) openVideoEditor(entry.entry);
    }

    private void saveVideo(Entry original, Entry edited) {
        if (original == null) {
            config.videos.add(edited);
        } else {
            int index = config.videos.indexOf(original);
            if (index >= 0) {
                config.videos.set(index, edited);
            } else {
                config.videos.add(edited);
            }
        }
        applyConfig();
        videoList.updateEntries(config.videos.indexOf(edited));
        minecraft.gui.setScreen(this);
    }

    private void confirmDeleteVideo() {
        VideoEntry selected = videoList.getSelected();
        if (selected == null) return;

        Entry entry = selected.entry;
        minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) {
                config.videos.remove(entry);
                applyConfig();
                videoList.updateEntries();
            }
            minecraft.gui.setScreen(this);
        }, Component.literal("删除视频"), Component.literal("确定删除视频「" + entry.video + "」的配置吗？视频文件不会被删除。")));
    }

    private void openBlockConditions() {
        VideoEntry selected = videoList.getSelected();
        if (selected == null) return;
        minecraft.gui.setScreen(new BlockConditionScreen(selected.entry));
    }

    private void openVideoFolder() {
        File folder = IslandCosmeticConfig.folder();
        folder.mkdirs();
        Blaze3D.openPath(folder.toPath());
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    private static String format(double value) {
        if (!Double.isInfinite(value) && !Double.isNaN(value) && value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    private static Double parseDouble(EditBox box) {
        try {
            return Double.valueOf(box.getValue().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseInt(EditBox box) {
        try {
            return Integer.valueOf(box.getValue().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean markValid(EditBox box, boolean valid) {
        box.setTextColor(valid ? 0xFFE0E0E0 : 0xFFFF5555);
        return valid;
    }

    private class VideoList extends ObjectSelectionList<VideoEntry> {

        private VideoList(Minecraft minecraft, int width, int height, int y, int itemHeight) {
            super(minecraft, width, height, y, itemHeight);
        }

        private void updateEntries() {
            updateEntries(-1);
        }

        private void updateEntries(int selectIndex) {
            clearEntries();
            for (IslandCosmeticConfig.Entry entry : config.videos) {
                addEntry(new VideoEntry(entry));
            }
            if (selectIndex >= 0 && selectIndex < children().size()) {
                setSelected(children().get(selectIndex));
            } else {
                setSelected(null);
            }
        }

        @Override
        public void setSelected(VideoEntry entry) {
            super.setSelected(entry);
            updateButtonStates();
        }

        @Override
        public int getRowWidth() {
            return getWidth() - 12;
        }

        @Override
        protected int scrollBarX() {
            return getX() + getWidth() - 6;
        }
    }

    private class VideoEntry extends ObjectSelectionList.Entry<VideoEntry> {

        private final IslandCosmeticConfig.Entry entry;

        private VideoEntry(IslandCosmeticConfig.Entry entry) {
            this.entry = entry;
        }

        @Override
        public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float deltaTicks) {
            boolean hasName = entry.video != null && !entry.video.isBlank();
            boolean fileExists = hasName && IslandCosmeticConfig.videoFile(entry.video).isFile();
            String name = hasName ? entry.video : "<未设置视频文件>";
            graphics.text(font, Component.literal(name + (fileExists ? "" : "  §c[缺少文件]")), getContentX(), getY() + 2, 0xFFFFFFFF);

            String verificationText;
            if (entry.blocks.isEmpty()) {
                verificationText = "§7无验证";
            } else {
                int unsatisfied = unsatisfiedCount(entry);
                verificationText = unsatisfied == 0 ? "§a验证通过" : (unsatisfied < 0 ? "§7验证未知" : "§c验证未通过");
            }
            Component verification = Component.literal(verificationText);
            graphics.text(font, verification, getContentRight() - font.width(verification), getY() + 2, 0xFFFFFFFF);

            String coords = "(" + format(entry.x) + ", " + format(entry.y) + ", " + format(entry.z) + ")";
            String details = entry.face.displayName() + "  " + format(entry.quadWidth()) + "x" + format(entry.quadHeight())
                    + (entry.face.isTopOrBottom() ? "  旋转 " + format(entry.rotation) + "°" : "");
            graphics.text(font, Component.literal("§7" + coords + "  " + details), getContentX(), getY() + 14, 0xFFFFFFFF);
        }

        @Override
        public Component getNarration() {
            return Component.literal(entry.video);
        }
    }

    /**
     * 单个视频的编辑界面。
     */
    private class VideoEditorScreen extends Screen {

        private final Entry original;
        private Entry draft;
        private HeaderAndFooterLayout layout;
        private EditBox fileBox;
        private EditBox xBox;
        private EditBox yBox;
        private EditBox zBox;
        private EditBox sizeXBox;
        private EditBox sizeYBox;
        private EditBox sizeZBox;
        private EditBox rotationBox;
        private EditBox audioDistanceBox;
        private Button faceButton;
        private Button saveButton;
        private StringWidget hintWidget;
        private StringWidget statusWidget;

        private VideoEditorScreen(Entry original) {
            super(Component.literal(original == null ? "添加视频" : "编辑视频"));
            this.original = original;
        }

        private Entry newEntryAtPlayer() {
            Entry entry = new Entry();
            if (minecraft != null && minecraft.player != null) {
                BlockPos pos = minecraft.player.blockPosition();
                entry.x = pos.getX();
                entry.y = pos.getY();
                entry.z = pos.getZ();
            }
            return entry;
        }

        @Override
        protected void init() {
            if (draft == null) {
                draft = original == null ? newEntryAtPlayer() : original.copy();
            }

            layout = new HeaderAndFooterLayout(this);
            layout.addTitleHeader(title, font);

            LinearLayout form = layout.addToContents(LinearLayout.vertical().spacing(4));
            form.defaultCellSetting().alignHorizontallyCenter();

            form.addChild(new StringWidget(Component.literal("视频文件 (videos 文件夹下)"), font));
            LinearLayout fileRow = form.addChild(LinearLayout.horizontal().spacing(4));
            fileBox = createBox(fileRow, 200, "custom.mp4", "视频文件名, 例如 custom.mp4, 文件放在 videos 文件夹下");

            form.addChild(new StringWidget(Component.literal("视频坐标"), font));
            LinearLayout positionRow = form.addChild(LinearLayout.horizontal().spacing(4));
            xBox = createBox(positionRow, 66, "X", "视频贴附方块的X坐标, 支持小数");
            yBox = createBox(positionRow, 66, "Y", "视频贴附方块的Y坐标, 支持小数");
            zBox = createBox(positionRow, 66, "Z", "视频贴附方块的Z坐标, 支持小数");

            form.addChild(new StringWidget(Component.literal("尺寸偏移 (格)"), font));
            LinearLayout sizeRow = form.addChild(LinearLayout.horizontal().spacing(4));
            sizeXBox = createBox(sizeRow, 66, "X偏移", "X轴上的视频尺寸, 贴在顶部/底部时作为宽度");
            sizeYBox = createBox(sizeRow, 66, "Y偏移", "Y轴上的视频尺寸, 贴在四个侧面时作为高度");
            sizeZBox = createBox(sizeRow, 66, "Z偏移", "Z轴上的视频尺寸, 贴在东/西面时作为宽度, 顶部/底部时作为深度");

            form.addChild(new StringWidget(Component.literal("贴面, 旋转与声音"), font));
            LinearLayout faceRow = form.addChild(LinearLayout.horizontal().spacing(4));
            faceButton = faceRow.addChild(Button.builder(faceText(), _ -> cycleFace()).size(110, 20).build());
            faceButton.setTooltip(Tooltip.create(Component.literal("视频贴在方块的哪个面, 贴在四个侧面时不能旋转, 贴在顶部或底部时可以旋转")));
            rotationBox = createBox(faceRow, 70, "旋转角度", "绕竖直轴旋转的角度(度), 仅贴在顶部或底部时生效");
            audioDistanceBox = createBox(faceRow, 70, "声音距离",
                    "声音最大可听距离(格), 声音源位置为 (X+X偏移/2, Y+Y偏移/2, Z+Z偏移/2), 填 0 表示不按距离衰减");

            hintWidget = form.addChild(new StringWidget(Component.empty(), font));
            statusWidget = form.addChild(new StringWidget(Component.empty(), font));

            LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(8));
            saveButton = footer.addChild(Button.builder(Component.literal("保存"), _ -> save()).size(80, 20).build());
            footer.addChild(Button.builder(Component.literal("取消"), _ -> onClose()).size(80, 20).build());

            layout.visitWidgets(this::addRenderableWidget);
            layout.arrangeElements();

            fileBox.setValue(draft.video == null ? "" : draft.video);
            xBox.setValue(format(draft.x));
            yBox.setValue(format(draft.y));
            zBox.setValue(format(draft.z));
            sizeXBox.setValue(format(draft.sizeX));
            sizeYBox.setValue(format(draft.sizeY));
            sizeZBox.setValue(format(draft.sizeZ));
            rotationBox.setValue(format(draft.rotation));
            audioDistanceBox.setValue(Integer.toString(draft.audioMaxDistance));

            refreshFaceState();
            refreshStatus();
            validateInputs();
        }

        private EditBox createBox(LinearLayout row, int width, String hint, String tooltip) {
            EditBox box = new EditBox(font, width, 20, Component.literal(hint));
            box.setHint(Component.literal(hint));
            box.setTooltip(Tooltip.create(Component.literal(tooltip)));
            box.setMaxLength(64);
            box.setResponder(_ -> {
                validateInputs();
                refreshStatus();
            });
            row.addChild(box);
            return box;
        }

        private Component faceText() {
            return Component.literal("贴面: " + draft.face.displayName());
        }

        private void cycleFace() {
            draft.face = draft.face.next();
            refreshFaceState();
            validateInputs();
        }

        private void refreshFaceState() {
            if (faceButton == null) return;

            faceButton.setMessage(faceText());
            rotationBox.setEditable(draft.face.isTopOrBottom());

            String hint = switch (draft.face) {
                case NORTH, SOUTH -> "当前贴面使用 X偏移 作为宽度, Y偏移 作为高度, 不可旋转";
                case EAST, WEST -> "当前贴面使用 Z偏移 作为宽度, Y偏移 作为高度, 不可旋转";
                case TOP, BOTTOM -> "当前贴面使用 X偏移 作为宽度, Z偏移 作为深度, 可旋转";
            };
            hintWidget.setMessage(Component.literal(hint));
            hintWidget.setWidth(font.width(hint));
            relayout();
        }

        private void refreshStatus() {
            if (statusWidget == null || fileBox == null) return;

            String videoName = fileBox.getValue().trim();
            String line;
            if (videoName.isEmpty()) {
                line = "§c请填写视频文件名";
            } else if (IslandCosmeticConfig.videoFile(videoName).isFile()) {
                line = "§7视频: §avideos/" + videoName;
            } else {
                line = "§7视频: §cvideos/" + videoName + " 不存在";
            }
            statusWidget.setMessage(Component.literal(line));
            statusWidget.setWidth(font.width(line));
            relayout();
        }

        private void relayout() {
            if (layout != null) {
                layout.arrangeElements();
            }
        }

        private void validateInputs() {
            if (saveButton == null) return;

            boolean fileValid = markValid(fileBox, !fileBox.getValue().isBlank());

            boolean positionValid = markValid(xBox, parseDouble(xBox) != null)
                    & markValid(yBox, parseDouble(yBox) != null)
                    & markValid(zBox, parseDouble(zBox) != null);

            Double sizeX = parseDouble(sizeXBox);
            Double sizeY = parseDouble(sizeYBox);
            Double sizeZ = parseDouble(sizeZBox);
            boolean sizeValid = markValid(sizeXBox, sizeX != null && sizeX > 0.0D)
                    & markValid(sizeYBox, sizeY != null && sizeY > 0.0D)
                    & markValid(sizeZBox, sizeZ != null && sizeZ > 0.0D);

            boolean rotationValid = true;
            if (draft.face.isTopOrBottom()) {
                rotationValid = markValid(rotationBox, parseDouble(rotationBox) != null);
            } else {
                rotationBox.setTextColor(0xFFA0A0A0);
            }

            boolean audioValid = markValid(audioDistanceBox, parseInt(audioDistanceBox) != null);

            saveButton.active = fileValid && positionValid && sizeValid && rotationValid && audioValid;
        }

        private void save() {
            validateInputs();
            if (!saveButton.active) return;

            draft.video = fileBox.getValue().trim();
            draft.x = parseDouble(xBox);
            draft.y = parseDouble(yBox);
            draft.z = parseDouble(zBox);
            draft.sizeX = parseDouble(sizeXBox);
            draft.sizeY = parseDouble(sizeYBox);
            draft.sizeZ = parseDouble(sizeZBox);
            if (draft.face.isTopOrBottom()) {
                draft.rotation = parseDouble(rotationBox);
            }
            draft.audioMaxDistance = parseInt(audioDistanceBox);
            saveVideo(original, draft.copy());
        }

        @Override
        public void onClose() {
            minecraft.gui.setScreen(IslandCosmeticConfigScreen.this);
        }
    }

    /**
     * 岛主方块验证列表。
     */
    private class BlockConditionScreen extends Screen {

        private final Entry entry;
        private HeaderAndFooterLayout layout;
        private BlockList blockList;
        private Button editButton;
        private Button deleteButton;

        private BlockConditionScreen(Entry entry) {
            super(Component.literal("岛主方块验证"
                    + (entry.video == null || entry.video.isBlank() ? "" : " - " + entry.video)));
            this.entry = entry;
        }

        @Override
        protected void init() {
            layout = new HeaderAndFooterLayout(this);
            layout.addTitleHeader(title, font);

            LinearLayout contents = layout.addToContents(LinearLayout.vertical().spacing(4));
            blockList = new BlockList(minecraft, width - 20, Math.max(40, layout.getContentHeight() - 56), 0, 26);
            contents.addChild(blockList);

            LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(4));
            footer.addChild(Button.builder(Component.literal("添加方块"), _ -> openEditor(null)).size(80, 20).build());
            editButton = footer.addChild(Button.builder(Component.literal("编辑"), _ -> editSelected()).size(80, 20).build());
            deleteButton = footer.addChild(Button.builder(Component.literal("删除"), _ -> confirmDelete()).size(80, 20).build());
            footer.addChild(Button.builder(Component.literal("完成"), _ -> onClose()).size(80, 20).build());

            layout.visitWidgets(this::addRenderableWidget);
            layout.arrangeElements();

            blockList.updateEntries();
            updateButtonStates();
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            super.extractRenderState(graphics, mouseX, mouseY, delta);
            graphics.centeredText(font, Component.literal("§7仅对该视频生效: 列表中所有方块都存在时才渲染, 列表为空表示不验证"),
                    width / 2, height - 46, 0xFFFFFFFF);
        }

        private void updateButtonStates() {
            if (editButton == null) return;
            boolean hasSelection = blockList != null && blockList.getSelected() != null;
            editButton.active = hasSelection;
            deleteButton.active = hasSelection;
        }

        private void openEditor(BlockCondition condition) {
            minecraft.gui.setScreen(new BlockEditorScreen(this, condition, edited -> {
                if (condition == null) {
                    entry.blocks.add(edited);
                } else {
                    int index = entry.blocks.indexOf(condition);
                    if (index >= 0) {
                        entry.blocks.set(index, edited);
                    } else {
                        entry.blocks.add(edited);
                    }
                }
                applyConfig();
                blockList.updateEntries(entry.blocks.indexOf(edited));
            }));
        }

        private void editSelected() {
            BlockEntry entry = blockList.getSelected();
            if (entry != null) openEditor(entry.condition);
        }

        private void confirmDelete() {
            BlockEntry selected = blockList.getSelected();
            if (selected == null) return;

            BlockCondition condition = selected.condition;
            minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
                if (confirmed) {
                    entry.blocks.remove(condition);
                    applyConfig();
                    blockList.updateEntries();
                }
                minecraft.gui.setScreen(this);
            }, Component.literal("删除验证方块"), Component.literal("确定删除 " + condition.block
                    + " @ (" + condition.x + ", " + condition.y + ", " + condition.z + ") 吗？")));
        }

        @Override
        public void onClose() {
            minecraft.gui.setScreen(IslandCosmeticConfigScreen.this);
        }

        private class BlockList extends ObjectSelectionList<BlockEntry> {

            private BlockList(Minecraft minecraft, int width, int height, int y, int itemHeight) {
                super(minecraft, width, height, y, itemHeight);
                setX(10);
            }

            private void updateEntries() {
                updateEntries(-1);
            }

            private void updateEntries(int selectIndex) {
                clearEntries();
                for (BlockCondition condition : entry.blocks) {
                    addEntry(new BlockEntry(condition));
                }
                if (selectIndex >= 0 && selectIndex < children().size()) {
                    setSelected(children().get(selectIndex));
                } else {
                    setSelected(null);
                }
            }

            @Override
            public void setSelected(BlockEntry entry) {
                super.setSelected(entry);
                updateButtonStates();
            }

            @Override
            public int getRowWidth() {
                return getWidth() - 12;
            }

            @Override
            protected int scrollBarX() {
                return getX() + getWidth() - 6;
            }
        }

        private class BlockEntry extends ObjectSelectionList.Entry<BlockEntry> {

            private final BlockCondition condition;
            private Block block;
            private boolean resolved;

            private BlockEntry(BlockCondition condition) {
                this.condition = condition;
            }

            private Block block() {
                if (!resolved) {
                    block = IslandCosmeticListener.resolveBlock(condition.block);
                    resolved = true;
                }
                return block;
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float deltaTicks) {
                Block block = block();
                String name = condition.block + (block == null ? "  §c[方块ID无效]" : "");
                graphics.text(font, Component.literal(name), getContentX(), getY() + 2, 0xFFFFFFFF);

                BlockPos pos = new BlockPos(condition.x, condition.y, condition.z);
                String state;
                if (block == null || minecraft.level == null) {
                    state = "§7未知";
                } else if (minecraft.level.getBlockState(pos).is(block)) {
                    state = "§a匹配";
                } else {
                    state = "§c不匹配";
                }
                graphics.text(font, Component.literal("§7(" + condition.x + ", " + condition.y + ", " + condition.z + ")  " + state),
                        getContentX(), getY() + 13, 0xFFFFFFFF);
            }

            @Override
            public Component getNarration() {
                return Component.literal(condition.block);
            }
        }
    }

    /**
     * 单个验证方块的编辑界面。
     */
    private class BlockEditorScreen extends Screen {

        private final Screen parent;
        private final BlockCondition original;
        private final Consumer<BlockCondition> onSave;

        private HeaderAndFooterLayout layout;
        private EditBox blockBox;
        private EditBox xBox;
        private EditBox yBox;
        private EditBox zBox;
        private Button saveButton;
        private StringWidget statusWidget;

        private BlockEditorScreen(Screen parent, BlockCondition original, Consumer<BlockCondition> onSave) {
            super(Component.literal(original == null ? "添加验证方块" : "编辑验证方块"));
            this.parent = parent;
            this.original = original;
            this.onSave = onSave;
        }

        @Override
        protected void init() {
            BlockCondition condition = original == null ? defaultCondition() : original;

            layout = new HeaderAndFooterLayout(this);
            layout.addTitleHeader(title, font);

            LinearLayout form = layout.addToContents(LinearLayout.vertical().spacing(4));
            form.defaultCellSetting().alignHorizontallyCenter();

            form.addChild(new StringWidget(Component.literal("方块 ID"), font));
            LinearLayout blockRow = form.addChild(LinearLayout.horizontal().spacing(4));
            blockBox = createBox(blockRow, 200, IslandCosmeticConfig.DEFAULT_BLOCK,
                    "方块 ID, 例如 minecraft:glowstone, 该坐标必须放置这个方块");
            blockRow.addChild(Button.builder(Component.literal("使用准星方块"), _ -> useCrosshairBlock()).size(100, 20).build());

            form.addChild(new StringWidget(Component.literal("坐标"), font));
            LinearLayout positionRow = form.addChild(LinearLayout.horizontal().spacing(4));
            xBox = createBox(positionRow, 66, "X", "验证方块的X坐标");
            yBox = createBox(positionRow, 66, "Y", "验证方块的Y坐标");
            zBox = createBox(positionRow, 66, "Z", "验证方块的Z坐标");

            statusWidget = form.addChild(new StringWidget(Component.empty(), font));

            LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(8));
            saveButton = footer.addChild(Button.builder(Component.literal("保存"), _ -> save()).size(80, 20).build());
            footer.addChild(Button.builder(Component.literal("取消"), _ -> onClose()).size(80, 20).build());

            layout.visitWidgets(this::addRenderableWidget);
            layout.arrangeElements();

            blockBox.setValue(condition.block);
            xBox.setValue(Integer.toString(condition.x));
            yBox.setValue(Integer.toString(condition.y));
            zBox.setValue(Integer.toString(condition.z));

            refreshStatus();
            validateInputs();
        }

        private BlockCondition defaultCondition() {
            BlockCondition condition = new BlockCondition();
            if (minecraft != null && minecraft.player != null) {
                BlockPos pos = minecraft.player.blockPosition();
                condition.x = pos.getX();
                condition.y = pos.getY();
                condition.z = pos.getZ();
            }
            return condition;
        }

        private EditBox createBox(LinearLayout row, int width, String hint, String tooltip) {
            EditBox box = new EditBox(font, width, 20, Component.literal(hint));
            box.setHint(Component.literal(hint));
            box.setTooltip(Tooltip.create(Component.literal(tooltip)));
            box.setMaxLength(64);
            box.setResponder(_ -> {
                validateInputs();
                refreshStatus();
            });
            row.addChild(box);
            return box;
        }

        private void useCrosshairBlock() {
            if (minecraft == null || minecraft.level == null) return;
            if (!(minecraft.hitResult instanceof BlockHitResult hit)) return;

            BlockPos pos = hit.getBlockPos();
            Block block = minecraft.level.getBlockState(pos).getBlock();
            blockBox.setValue(BuiltInRegistries.BLOCK.getKey(block).toString());
            xBox.setValue(Integer.toString(pos.getX()));
            yBox.setValue(Integer.toString(pos.getY()));
            zBox.setValue(Integer.toString(pos.getZ()));
            validateInputs();
            refreshStatus();
        }

        private void refreshStatus() {
            if (statusWidget == null || blockBox == null) return;

            String blockId = blockBox.getValue().trim();
            String line;
            Block block = IslandCosmeticListener.resolveBlock(blockId);
            if (blockId.isEmpty()) {
                line = "§c请填写方块 ID";
            } else if (block == null) {
                line = "§c方块 ID 无效: " + blockId;
            } else {
                line = "§7方块: §a" + BuiltInRegistries.BLOCK.getKey(block);
            }
            statusWidget.setMessage(Component.literal(line));
            statusWidget.setWidth(font.width(line));
            if (layout != null) {
                layout.arrangeElements();
            }
        }

        private void validateInputs() {
            if (saveButton == null) return;

            boolean blockValid = markValid(blockBox, IslandCosmeticListener.resolveBlock(blockBox.getValue().trim()) != null);
            boolean positionValid = markValid(xBox, parseInt(xBox) != null)
                    & markValid(yBox, parseInt(yBox) != null)
                    & markValid(zBox, parseInt(zBox) != null);
            saveButton.active = blockValid && positionValid;
        }

        private void save() {
            validateInputs();
            if (!saveButton.active) return;

            BlockCondition edited = new BlockCondition(blockBox.getValue().trim(),
                    parseInt(xBox), parseInt(yBox), parseInt(zBox));
            onSave.accept(edited);
            minecraft.gui.setScreen(parent);
        }

        @Override
        public void onClose() {
            minecraft.gui.setScreen(parent);
        }
    }
}
