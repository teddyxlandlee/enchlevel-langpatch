package xland.mcmod.enchlevellangpatch.mixin;

import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xland.mcmod.enchlevellangpatch.mixin.ext.AsmExtension;
import xland.mcmod.enchlevellangpatch.mixin.ext.TransformForgeI18n;

import java.lang.constant.ClassDesc;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Set;

public class NeoTransformation implements ClassProcessorProvider {
    private final int fancyModLoaderVersion = getFancyModLoaderVersion();
    /**
     * FancyModLoader for MC 26.3, where {@code ClientLanguage.NON_REPLACEABLE_PREFIXES},
     * the {@code Set<String>} is introduced.
     * <p>
     * Moreover, this is the last known version where put-field guard does not need to
     * be applied.
     */
    private static final int NEO_12 = 12;
    private static final int CORRUPTED = Integer.MAX_VALUE;

    private static final Logger LOGGER = LoggerFactory.getLogger(NeoTransformation.class);

    @Override
    public void createProcessors(Context context, Collector collector) {
        final String basename = "net/minecraft/client/resources/language/ClientLanguage";

        collector.add(new ClassProcessorImpl(
                "base", ClassDesc.ofInternalName(basename),
                new TranslationStoragePatch(basename, fancyModLoaderVersion > NEO_12, fancyModLoaderVersion >= NEO_12)
        ));
        collector.add(new ClassProcessorImpl(
                "i18n", ClassDesc.of("net.neoforged.fml.i18n.FMLTranslations"),
                new TransformForgeI18n()
        ));
    }

    private static int getFancyModLoaderVersion() {
        final var lookup = MethodHandles.lookup();
        try {
            Class<?> fmlVersionClass = lookup.findClass("net.neoforged.fml.FMLVersion");
            final String version = (String) lookup.findStatic(
                    fmlVersionClass, "getVersion", MethodType.methodType(String.class)
            ).invokeExact();

            return Integer.parseInt(version.split("\\.", 2)[0]);
        } catch (Throwable e) {
            LOGGER.error("Unknown or corrupted Neo FML version", e);
            return CORRUPTED;
        }
    }

    private record ClassProcessorImpl(String path, ClassDesc targetClass,
                                      AsmExtension<ClassNode> asmExtension) implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("enchlevel-langpatch", path);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            return targetClass.descriptorString().equals(context.type().getDescriptor());
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            boolean success = asmExtension.applyPatch(context.node());
            if (!success) {
                LOGGER.error("LangPatch Neo Transformation apply failure");
            }
            return ComputeFlags.COMPUTE_MAXS;   // we handled frames well
        }

        @Override
        public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN);
        }
    }
}
