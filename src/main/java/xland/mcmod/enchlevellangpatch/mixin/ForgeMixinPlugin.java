package xland.mcmod.enchlevellangpatch.mixin;

import org.apache.logging.log4j.LogManager;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import xland.mcmod.enchlevellangpatch.mixin.ext.AsmExtension;
import xland.mcmod.enchlevellangpatch.mixin.ext.TransformForgeI18n;

import java.util.NoSuchElementException;

public class ForgeMixinPlugin extends AbstractMixinPlugin {
    // If in Neo environment: negative
	// Otherwise: Forge major version
    private int forgeVersion;
    private @Nullable String refMapName;

    @Override
    public void onLoad(String mixinPackage) {
        this.forgeVersion = ForgeVersion.get().getAsInt();
        appliesFallback = forgeVersion < 0 || forgeVersion >= ForgeVersion.V1194;
        initNames();

        printVersion();
    }

    private void initNames() {
        if (forgeVersion < 0 || forgeVersion >= ForgeVersion.V1206) {
            // Neo & MCF 1.20.6+ uses pure MojMaps
            storageFieldName = "storage";
            targetMethodName = "getOrDefault";
            refMapName = null;

            if (forgeVersion < ForgeVersion.NEO_12 || forgeVersion > ForgeVersion.V264) {
                appliesPutFieldGuardCheck = true;
            }
            if (forgeVersion <= ForgeVersion.NEO_12 || forgeVersion >= ForgeVersion.V263) {
                bypassesNonReplaceablePrefixes = true;
            }

        } else if (forgeVersion < ForgeVersion.V1161) {
            storageFieldName = "field_135032_a";
            targetMethodName = "func_135026_c";
            refMapName = forgeVersion >= ForgeVersion.V115 ? "ellp.refmap-115.json" : "ellp.refmap-113.json";

            // This happens at 1.16-20w22a.

            // Coincidentally, `ImmutableMap` wrap happens the same time
            // `Locale` renames to `ClientLanguage`.

            // At the same time, net.minecraft.locale.Language #2477 becomes abstract,
            // and the internal map reference `field_74816_c` [private final "storage" #11487] gets removed.

            // ne.mi.lo.Language in SRG name: ne.mi.util.text.translation.LanguageMap
            // (no `translation` subpackage in 1.15~1.15.2), with additional methods
            // func_74805_b [public synchronized "getElement" #10520] and
            // func_135064_c [private "getProperty" #10518].

            // These fields/methods above are confirmed to exist in 1.12.2.
            appliesUnmodifiableWrap = true;
        } else if (forgeVersion < ForgeVersion.V117) {
            storageFieldName = "field_239495_c_";
            targetMethodName = "func_230503_a_";
            refMapName = "ellp.refmap-116.json";
        } else {
            refMapName = null;  // classnames are MojMapped
            storageFieldName = "f_118910_";
            targetMethodName = appliesFallback ? "m_118919_" : "m_6834_";
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (forgeVersion >= 0 /*non-NeoForge*/ && forgeVersion <= ForgeVersion.V112X) {
            // We already have CoreMod logic, so Mixin should be disabled if accidentally loaded
            return false;
        }
        if (mixinClassName.endsWith(".MixinForgeI18n")) {
            return forgeVersion > ForgeVersion.V112X;   // Forge, 1.13+
        }
        return super.shouldApplyMixin(targetClassName, mixinClassName);
    }

    @Override
    protected boolean shouldApplyExternalLanguageMap() {
        return forgeVersion >= 0 /*non-NeoForge*/ && forgeVersion < ForgeVersion.V1161;
    }

    @Override
    public String getRefMapperConfig() {
        return refMapName;
    }

    @Override
    protected void applyExternal(String targetClassName, ClassNode targetClass) {
        MethodNode method = findMethod(targetClass, "func_135064_c", targetMethodDesc())
                .findAny()
                .orElseThrow(() -> new NoSuchElementException("func_135064_c is not found in " + targetClassName));
        AsmTranslationStorage asm = new AsmTranslationStorage(
                targetClassName, "field_74816_c",
                /*fallback=*/false, /*unmodifiableWrap=*/true, /*guardPutField=*/false
        );
        asm.applyPatch(method);
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        super.postApply(targetClassName, targetClass, mixinClassName, mixinInfo);
        if (!AsmExtension.applyWhenMatch(targetClass, mixinClassName.endsWith(".MixinForgeI18n"), TransformForgeI18n::new)) {
            LogManager.getLogger(this).warn("Failed to apply MixinForgeI18n");
        }
    }

    @Override
    public String toString() {
        return super.toString() + " [Forge version: " + forgeVersion + ']';
    }
}
