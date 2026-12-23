package xland.mcmod.enchlevellangpatch.mixin;

import com.google.common.base.Suppliers;
import net.fabricmc.loader.api.*;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.*;
import java.util.function.Supplier;

public class FabricMixinPlugin implements IMixinConfigPlugin {
    /**
     * The version where {@code ClientLanguage.NON_REPLACEABLE_PREFIXES}, the
     * {@code Set<String>} is introduced.
     */
    private static final Supplier<VersionPredicate> V264S9_ABOVE = parseVersionPredicate(">=26.4-alpha.9");
    private transient Version mcVersion;

    private boolean bypassNonReplaceablePrefixes;


    @Override
    public void onLoad(String mixinPackage) {
        ModContainer minecraft = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow(() -> new NoSuchElementException("minecraft"));
        mcVersion = minecraft.getMetadata().getVersion();

        bypassNonReplaceablePrefixes = V264S9_ABOVE.get().test(mcVersion);

        LoggerFactory.getLogger(FabricMixinPlugin.class).info("Loading LangPatch Mixin plugin: {}", this);
    }

    @Override
    public String toString() {
        return super.toString() + " [Minecraft version: " + mcVersion + ']';
    }

    private void patch(ClassNode classNode) {
        boolean success = new TranslationStoragePatch(
                classNode.name, false, bypassNonReplaceablePrefixes
        ).applyPatch(classNode);
        if (!success) {
            LoggerFactory.getLogger(FabricMixinPlugin.class).error("LangPatch ASM apply failed");
        }
    }

    private static Supplier<VersionPredicate> parseVersionPredicate(String predicate) {
        return Suppliers.memoize(() -> {
            try {
                return VersionPredicate.parse(predicate);
            } catch (VersionParsingException e) {
                throw new IllegalArgumentException("Invalid version predicate: " + predicate, e);
            }
        });
    }

    // IMixinConfigPlugin methods //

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
        return Collections.emptyList();
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (mixinClassName.endsWith(".MixinTranslationStorage")) {
            this.patch(targetClass);
        }
    }
}
