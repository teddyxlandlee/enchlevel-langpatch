package xland.mcmod.enchlevellangpatch.mixin;

import org.apache.logging.log4j.LogManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import xland.mcmod.enchlevellangpatch.mixin.ext.AsmExtension;
import xland.mcmod.enchlevellangpatch.mixin.ext.BypassNonReplaceablePrefixes;
import xland.mcmod.enchlevellangpatch.mixin.ext.PutFieldGuardCheck;

import java.util.*;
import java.util.stream.Stream;

abstract class AbstractMixinPlugin implements IMixinConfigPlugin {
    // >=1.19.4-
    protected boolean appliesFallback;
    protected boolean appliesUnmodifiableWrap;
    // Injects a more complex wrap before putField.
    protected boolean appliesPutFieldGuardCheck;
    protected boolean bypassesNonReplaceablePrefixes;
    protected String storageFieldName;
    protected String targetMethodName;

    protected String targetMethodDesc() {
        return targetMethodDesc(/*isAbove1194 = */appliesFallback);
    }

    protected abstract boolean shouldApplyExternalLanguageMap();

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    protected static final String MIXIN_TRANSLATION_STORAGE = ".MixinTranslationStorage";
    protected static final String MIXIN_EXTERNAL_LANGUAGE_MAP = ".MixinExternalLanguageMap";

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(MIXIN_TRANSLATION_STORAGE)) {
            return true;
        } else if (mixinClassName.endsWith(MIXIN_EXTERNAL_LANGUAGE_MAP)) {
            return shouldApplyExternalLanguageMap();
        } else {    // should not happen
            org.apache.logging.log4j.LogManager.getLogger().error(
                    "Invalid mixin {} -> {} registered to LangPatch. Rejected.",
                    mixinClassName, targetClassName
            );
            return false;
        }
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    protected static Stream<MethodNode> findMethod(@NotNull ClassNode classNode, @NotNull String name, @Nullable String desc) {
        Objects.requireNonNull(name, "name");
        return classNode.methods.stream()
                .filter(m -> name.equals(m.name) && (desc == null || desc.equals(m.desc)));
    }

    private static String targetMethodDesc(boolean isAbove1194) {
        return isAbove1194 ? "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;" : "(Ljava/lang/String;)Ljava/lang/String;";
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (mixinClassName.endsWith(MIXIN_TRANSLATION_STORAGE)) {
            boolean applyPreCallUnmodifiableWrap = false;
            String viewFieldName = this.storageFieldName;

            if (this.appliesPutFieldGuardCheck || this.appliesUnmodifiableWrap) {
                if (new PutFieldGuardCheck(
                        targetClass.name, storageFieldName, AsmTranslationStorage.unmodifiableViewFieldName,
                        /*useComplexLogic=*/this.appliesPutFieldGuardCheck
                ).applyPatch(targetClass)) {
                    viewFieldName = AsmTranslationStorage.unmodifiableViewFieldName;
                } else {
                    LogManager.getLogger(AbstractMixinPlugin.class).error(
                            "Constructor with putField instruction to field 'storage' not found in {}",
                            targetClassName
                    );
                    applyPreCallUnmodifiableWrap = true;
                }
            }

            final MethodNode method = findMethod(targetClass, targetMethodName, targetMethodDesc())
                    .findAny()
                    .orElseThrow(() -> new NoSuchElementException(
                            String.format("Method %s.%s:%s not found", targetClassName, targetMethodName, targetMethodDesc())
                    ));
            AsmTranslationStorage asm = new AsmTranslationStorage(targetClassName, viewFieldName, this.appliesFallback, applyPreCallUnmodifiableWrap);
            asm.applyPatch(method);

            if (AsmExtension.applyFails(
                    targetClass,
                    bypassesNonReplaceablePrefixes, BypassNonReplaceablePrefixes::new
            )) {
                LogManager.getLogger(AbstractMixinPlugin.class).warn("Failed to apply BypassNonReplaceablePrefixes");
            }
        } else if (mixinClassName.endsWith(MIXIN_EXTERNAL_LANGUAGE_MAP)) {
            applyExternal(targetClassName, targetClass);
        }
    }

    protected abstract Map.Entry<String, String> getExternalFieldAndMethod();

    protected void applyExternal(String targetClassName, ClassNode targetClass) {
        final Map.Entry<String, String> externalFieldAndMethod = getExternalFieldAndMethod();
        final String fieldName = externalFieldAndMethod.getKey();
        final String methodName = externalFieldAndMethod.getValue();

        MethodNode method = findMethod(targetClass, methodName, targetMethodDesc())
                .findAny()
                .orElseThrow(() -> new NoSuchElementException(methodName + " is not found in " + targetClassName));
        final AsmTranslationStorage asm = new AsmTranslationStorage(
                targetClassName, fieldName,
                /*fallback=*/false, /*preCallUnmodifiableWrap=*/true
        );
        asm.applyPatch(method);
    }

    protected void printVersion() {
        LogManager.getLogger(this).info("Loading LangPatch Mixin plugin {}", this);
    }
}
