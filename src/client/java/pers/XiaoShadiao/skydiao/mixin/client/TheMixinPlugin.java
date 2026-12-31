package pers.XiaoShadiao.skydiao.mixin.client;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;
import org.spongepowered.asm.util.Annotations;

import java.util.List;
import java.util.Set;

public class TheMixinPlugin implements IMixinConfigPlugin {

    @Override
    public void onLoad(String mixinPackage) {

    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {

    }

    @Override
    public List<String> getMixins() {
        return List.of();
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {

    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (!mixinClassName.startsWith("pers.XiaoShadiao.skydiao.mixin.client.token.")) {
            return;
        }

        ClassNode mixinClass = mixinInfo.getClassNode(0);
        int overwriteCount = 0;
        int matchedCount = 0;

        for (MethodNode mixinMethod : mixinClass.methods) {
            if (Annotations.getVisible(mixinMethod, Overwrite.class) == null) {
                continue;
            }
            overwriteCount++;

            MethodNode targetMethod = null;
            for (MethodNode candidate : targetClass.methods) {
                if (candidate.name.equals(mixinMethod.name) && candidate.desc.equals(mixinMethod.desc)) {
                    targetMethod = candidate;
                    break;
                }
            }
            if (targetMethod == null) {
                continue;
            }
            matchedCount++;

            AnnotationNode merged = Annotations.getVisible(targetMethod, MixinMerged.class);
            String owner = merged == null ? null : Annotations.<String>getValue(merged, "mixin");
            if (!mixinClassName.equals(owner)) {
                throw new IllegalStateException("Mixin " + mixinClassName + " lost @Overwrite "
                        + mixinMethod.name + mixinMethod.desc + " in " + targetClassName + " (owner=" + owner + ")");
            }
            // Only require @Final when the mixin method itself declares it; `main` is
            // intentionally left injectable so other mods (e.g. NoammAddons) can @Inject.
            if (Annotations.getVisible(mixinMethod, Final.class) != null
                    && Annotations.getVisible(targetMethod, Final.class) == null) {
                throw new IllegalStateException("Mixin " + mixinClassName + " @Overwrite "
                        + mixinMethod.name + mixinMethod.desc + " in " + targetClassName + " is missing @Final");
            }
        }

        if (overwriteCount > 0 && matchedCount == 0) {
            boolean ownsAny = false;
            for (MethodNode candidate : targetClass.methods) {
                AnnotationNode merged = Annotations.getVisible(candidate, MixinMerged.class);
                if (merged != null && mixinClassName.equals(Annotations.<String>getValue(merged, "mixin"))) {
                    ownsAny = true;
                    break;
                }
            }
            if (!ownsAny) {
                throw new IllegalStateException("Mixin " + mixinClassName + " has " + overwriteCount
                        + " @Overwrite method(s) but none survived in " + targetClassName);
            }
        }
    }

    public static String getVersion() {
        return FabricLoader.getInstance()
                .getModContainer("minecraft")
                .orElseThrow()
                .getMetadata()
                .getVersion()
                .getFriendlyString();
    }

}
