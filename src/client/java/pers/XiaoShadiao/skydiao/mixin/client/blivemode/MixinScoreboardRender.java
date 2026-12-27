package pers.XiaoShadiao.skydiao.mixin.client.blivemode;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import org.spongepowered.asm.mixin.Mixin;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.blivesensitiveword.ComponentHelper;
import pers.XiaoShadiao.skydiao.utils.blivesensitiveword.ServerIdSpoofer;

@Mixin(PlayerTeam.class)
public class MixinScoreboardRender {

    @WrapMethod(method = "formatNameForTeam")
    private static MutableComponent format(Team team, Component component, Operation<MutableComponent> original2) {
        MutableComponent call = original2.call(team, component);

        // 固定顺序：先隐藏服务器号、后打敏感词标记，否则标记会被重建的 PlainTextContents 丢掉
        if(ConfigManager.blivemodehideserverid.getValue()) {
            call = skydiao$hideServerId(call);
        }
        if(ConfigManager.blivemodescoreboard.getValue()) {
            call = ComponentHelper.wrapAsSensitive(call, true, true).copy();
        }
        return call;
    }

    private static MutableComponent skydiao$hideServerId(MutableComponent call) {
        if(call.getSiblings().size() != 3 || call.getContents() != PlainTextContents.EMPTY) return call;

        MutableComponent empty = Component.empty();
        empty.setStyle(call.getStyle());
        {
            String smallServerId = String.valueOf(StatusManager.get().getSmallServerID());
            boolean replacedServerId = false;
            int i = 0;
            for (Component ele : call.getSiblings()) {
                if(!ele.getSiblings().isEmpty()) return call;
                ComponentContents contents = ele.getContents();
                ComponentContents original = contents;
                if(i == 0) {
                    if (contents instanceof PlainTextContents plainTextContents) {
                        String text = plainTextContents.text();
                        int lastSpace = text.lastIndexOf(' ') + 3;
                        if(lastSpace < text.length()) {
                            String subString = text.substring(lastSpace);
                            if(smallServerId.startsWith(subString)) {
                                if(StatusManager.get().isMiniServer()) {
                                    contents = PlainTextContents.create(text.substring(0, lastSpace) + ServerIdSpoofer.getSmallMiniServerId());
                                } else if(StatusManager.get().isMegaServer()) {
                                    contents = PlainTextContents.create(text.substring(0, lastSpace) + ServerIdSpoofer.getSmallMegaServerId());
                                }
                            }
                        }
                    }
                }
                if(replacedServerId && i == 2) {
                    if (contents instanceof PlainTextContents plainTextContents) {
                        String text = plainTextContents.text();
                        int space = text.indexOf(' ');
                        if(space == -1) {
                            contents = PlainTextContents.EMPTY;
                        } else {
                            String prefix = "";
                            if(text.startsWith("§")) prefix = text.substring(0, 2);
                            if(smallServerId.endsWith(text.substring(prefix.isBlank() ? 0 : 2, space))) {
                                contents = PlainTextContents.create(prefix + text.substring(space));
                            }
                        }
                    }
                }
                if(original != contents) {
                    replacedServerId = true;
                }
                MutableComponent component1 = MutableComponent.create(contents);
                component1.setStyle(ele.getStyle());
                empty.append(component1);
                i++;
            }
        }

        return empty;
    }

}
