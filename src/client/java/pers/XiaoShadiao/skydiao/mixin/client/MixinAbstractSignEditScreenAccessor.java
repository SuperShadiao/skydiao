package pers.XiaoShadiao.skydiao.mixin.client;

import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractSignEditScreen.class)
public interface MixinAbstractSignEditScreenAccessor {

    @Accessor("sign")
    public SignBlockEntity getSign();

    @Accessor("slot")
    public SignTextSlot getSlot();

    @Accessor("messages")
    public String[] getMessages();

}
