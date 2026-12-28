package xland.mcmod.enchlevellangpatch.mixin;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Locale;
import java.util.NoSuchElementException;

abstract /*sealed*/ class ForgeVersion implements java.util.function.IntSupplier {
    static final int V112X = 14;
    static final int V115 = 29;
    /**
     * MCP renames Locale to ClientLanguageMap since this version. Before this
     * version, {@code Locale} and {@code Language} are twin targets.
     */
    static final int V1161 = 32;
    /**
     * Since this version, class names use MojMaps.
     */
    static final int V117 = 37;
    /**
     * The version where Fallback Translation is introduced.
     */
    static final int V1194 = 45;
    /**
     * The first Forge version to use pure MojMaps. Before this version, fields
     * and methods use SRG names as intermediate.
     */
    static final int V1206 = 50;
    /**
     * The version where {@code ClientLanguage.NON_REPLACEABLE_PREFIXES}, the
     * {@code Set<String>} is introduced.
     */
    static final int V263 = 66;
    /**
     * The last known version where put-field guard does not need to be applied.
     */
    static final int V264 = 67;
    static final int LAST_PUT_FIELD_SAFE_FORGE = V264;

    /**
     * FancyModLoader for MC 26.3, where {@code ClientLanguage.NON_REPLACEABLE_PREFIXES},
     * the {@code Set<String>} is introduced.
     * <p>
     * Moreover, this is the last known version where put-field guard does not need to
     * be applied.
     */
    static final int NEO_12 = ~12;
    static final int LAST_PUT_FIELD_SAFE_NEO = NEO_12;

    private ForgeVersion() {}

    static final class Present extends ForgeVersion {
        private final int value;

        Present(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }
    }

    static final class Absent extends ForgeVersion {
        static final Absent INSTANCE = new Absent();
    }

    static final class Corrupted extends ForgeVersion {
        private final String platform;
        private final Throwable cause;

        Corrupted(String platform, Throwable cause) {
            this.platform = platform;
            this.cause = cause;
        }

        public String getPlatform() {
            return platform;
        }

        public Throwable getCause() {
            return cause;
        }

        static final int FALLBACK_FORGE = 0;
        static final int FALLBACK_NEO = ~0;

        public int getFallbackValue() {
            return this.platform.toLowerCase(Locale.ROOT).contains("neo") ? FALLBACK_NEO : FALLBACK_FORGE;
        }

        static final boolean LENIENT = Boolean.getBoolean("langpatch.internal.forgeversion.parse.lenient");
    }

    private static ForgeVersion getNeoVersion() {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        try {
            Class<?> fmlVersionClass = Class.forName("net.neoforged.fml.FMLVersion");
            final String version = (String) lookup.findStatic(
                    fmlVersionClass, "getVersion", MethodType.methodType(String.class)
            ).invokeExact();
            return parse(version, "Neo (10.0.8+)", true);
        } catch (ClassNotFoundException ignored) {
            // Fallback to Legacy
        } catch (Throwable e) {
            // breaking change: was "2" before v3.13.6
            return new Corrupted("Neo (10.0.8+)", e);
        }

        Class<?> fmlLoaderClass = null;
        try {
            fmlLoaderClass = Class.forName("net.neoforged.fml.loading.FMLLoader");
        } catch (ClassNotFoundException ignored) {
        }

        if (fmlLoaderClass != null) {
            try {
                Class<?> versionInfoClass = Class.forName("net.neoforged.fml.loading.VersionInfo");
                MethodHandle handle = lookup.findStatic(fmlLoaderClass, "versionInfo", MethodType.methodType(versionInfoClass));
                handle = MethodHandles.filterReturnValue(handle, lookup.findVirtual(
                        versionInfoClass, "fmlVersion", MethodType.methodType(String.class)
                ));
                final String version = (String) handle.invokeExact();
                return parse(version, "Neo (10.0.7-)", true);
            } catch (Throwable e) {
                return new Corrupted("Neo (10.0.7-)", e);
            }
        }

        return Absent.INSTANCE;
    }

    private static ForgeVersion getForgeVersion() {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();

        boolean detectedSuspiciousOne = false;
        try {
            // 1.13+
            Class<?> c = Class.forName("net.minecraftforge.fml.loading.LauncherVersion");
            MethodHandle mh = lookup.findStatic(c, "getVersion", MethodType.methodType(String.class));
            final String version = (String) mh.invokeExact();
            final ForgeVersion parsed = parse(version, "Modern Forge (1.13+)", false);

            if (parsed instanceof Present && ((Present) parsed).getValue() == 1) {
                // Implementation-Version of `fmlloader` is suspiciously '1.0' from 1.17 to 1.20.2
                detectedSuspiciousOne = true;
            } else {
                return parsed;
            }
        }  catch (ClassNotFoundException ignored) {
            // probably 1.12.2, probably classloader isolation
        } catch (Throwable e) {
            return new Corrupted("Modern Forge (1.13+)", e);
        }

        try {
            // 1.12.2~
            Class<?> c = Class.forName("net.minecraftforge.fml.relauncher.FMLInjectionData");
            java.lang.reflect.Method m = c.getMethod("data");
            Object[] arr = (Object[]) lookup.unreflect(m).invoke();
            if (arr == null || arr.length == 0) throw new ArrayIndexOutOfBoundsException(0);
            return parse(String.valueOf(arr[0]), "Legacy Forge (1.12.2?)", false);
            // Alternatively: static field net.minecraftforge.common.ForgeVersion majorVersion:I
            // Proved to work since 1.7.10
            // Semantically, is majorVersion (14) or minorVersion (23) what we want? No answer yet.
        } catch (ClassNotFoundException ignored) {
            // probably not Forge 1.12.2
        } catch (Throwable e) {
            return new Corrupted("Legacy Forge (1.12.2?)", e);
        }

        try {
            // If in bootstrap stage where Forge cannot be found...
            Class<?> c = Class.forName("net.minecraftforge.fml.loading.StringSubstitutor");
            final java.lang.reflect.Method method = Arrays.stream(c.getDeclaredMethods())
                    .filter(m -> {
                        if (!"replace".equals(m.getName())) return false;
                        if (m.getReturnType() != String.class) return false;
                        if (!Modifier.isStatic(m.getModifiers()) || !Modifier.isPublic(m.getModifiers())) return false;
                        return m.getParameterCount() == 2 && m.getParameterTypes()[0] == String.class && !m.getParameterTypes()[1].isPrimitive();
                    })
                    .findAny()
                    .orElseThrow(NoSuchMethodException::new);
            final String s = (String) java.lang.invoke.MethodHandles.lookup().unreflect(method).invoke("${global.forgeVersion}", null);
            return parse(s, "Forge (via StringSubstitutor)", false);
        } catch (ClassNotFoundException ignored) {

        } catch (Throwable e) {
            return new Corrupted("Forge (via StringSubstitutor)", e);
        }

        if (detectedSuspiciousOne) {
            org.apache.logging.log4j.LogManager.getLogger().warn("Detected suspicious version value '1'");
            return new Present(1);
        }

        return Absent.INSTANCE;
    }

    private static ForgeVersion parse(String versionString, String platform, boolean flip) {
        if (versionString == null) return new Corrupted(platform, new NoSuchElementException("version string is null"));
        final int major;
        try {
            major = Integer.parseInt(versionString.split("\\.", 2)[0]);
        } catch (NumberFormatException e) {
            return new Corrupted(platform, e);
        }
        return new Present(flip ? ~major : major);
    }

    private boolean isNotAbsent() {
        // Different from `instanceof Absent`, this method helps check nonnull implicitly
        return !(this instanceof Absent);
    }

    static ForgeVersion get() {
        final ForgeVersion neoVersion = getNeoVersion();
        if (neoVersion.isNotAbsent()) return neoVersion;

        final ForgeVersion forgeVersion = getForgeVersion();
        if (forgeVersion.isNotAbsent()) return forgeVersion;

        return Absent.INSTANCE;
    }

    @Override
    public final int getAsInt() throws IllegalStateException {
        if (this instanceof Present) {
            return ((Present) this).getValue();
        } else if (this instanceof Corrupted) {
            Corrupted corrupted = (Corrupted) this;
            if (Corrupted.LENIENT) {
                final int fallbackValue = corrupted.getFallbackValue();
                org.apache.logging.log4j.LogManager.getLogger().error(
                        "Corrupted {} environment. Version number fallback to {}, undefined behaviors may happen.",
                        corrupted.getPlatform(), fallbackValue, corrupted.getCause()
                );
                return fallbackValue;
            } else {
                throw new IllegalStateException("Corrupted " + corrupted.getPlatform() + " environment", corrupted.getCause());
            }
        } else {    // this instanceof Absent
            throw new IllegalStateException("Not in Forge/Neo environment");
        }
    }
}
