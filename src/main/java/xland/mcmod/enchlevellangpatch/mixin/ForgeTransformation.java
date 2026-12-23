package xland.mcmod.enchlevellangpatch.mixin;

import cpw.mods.modlauncher.api.*;
import org.jspecify.annotations.NonNull;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xland.mcmod.enchlevellangpatch.mixin.ext.AsmExtension;
import xland.mcmod.enchlevellangpatch.mixin.ext.TransformForgeI18n;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collection;
import java.util.List;
import java.util.Set;

public class ForgeTransformation implements ITransformationService {
    /**
     * The version where {@code ClientLanguage.NON_REPLACEABLE_PREFIXES}, the
     * {@code Set<String>} is introduced.
     */
    private static final int V263 = 66;
    /**
     * The last known version where put-field guard does not need to be applied.
     */
    private static final int V264 = 67;
    private static final int CORRUPTED = Integer.MAX_VALUE;
    private int forgeVersion;
    private static final Logger LOGGER = LoggerFactory.getLogger(ForgeTransformation.class);

    private Collection<? extends ITransformer<ClassNode>> getTransformers() {
        final String baseTarget = "net/minecraft/client/resources/language/ClientLanguage";

        return List.of(
                new AsmExtensionWrapper(
                        baseTarget,
                        new TranslationStoragePatch(baseTarget, forgeVersion > V264, forgeVersion >= V263)
                ),
                new AsmExtensionWrapper(
                        "net/minecraftforge/common/ForgeI18n",
                        new TransformForgeI18n()
                )
        );
    }

    private record AsmExtensionWrapper(String targetClass, AsmExtension<ClassNode> wrapped) implements ITransformer<ClassNode> {
        @Override
        public @NonNull ClassNode transform(ClassNode input, ITransformerVotingContext context) {
            boolean success = wrapped.applyPatch(input);
            if (!success) {
                LOGGER.error("Failed to apply {}", wrapped);
            }
            return input;
        }

        @Override
        public @NonNull TransformerVoteResult castVote(ITransformerVotingContext context) {
            return TransformerVoteResult.YES;
        }

        @Override
        public @NonNull Set<Target> targets() {
            return Set.of(Target.targetClass(targetClass));
        }
    }

    private static int getForgeVersion() {
        final var lookup = MethodHandles.lookup();
        try {
            Class<?> c = lookup.findClass("net.minecraftforge.fml.loading.LauncherVersion");
            MethodHandle mh = lookup.findStatic(c, "getVersion", MethodType.methodType(String.class));
            final String version = (String) mh.invokeExact();

            return Integer.parseInt(version.split("\\.", 2)[0]);
        } catch (Throwable e) {
            LOGGER.error("Unknown or corrupted Forge version", e);
            return CORRUPTED;
        }
    }

    @Override
    public @NonNull String name() {
        return "enchlevellangpatchforgetransformationnext";
    }

    @Override
    public void initialize(IEnvironment environment) {
        forgeVersion = getForgeVersion();
    }

    @Override
    public void onLoad(IEnvironment env, Set<String> otherServices) {
    }

    @Override
    @SuppressWarnings("rawtypes")
    public @NonNull List<ITransformer> transformers() {
        return List.copyOf(getTransformers());
    }
}
