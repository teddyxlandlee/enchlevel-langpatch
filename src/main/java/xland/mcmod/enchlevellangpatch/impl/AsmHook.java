package xland.mcmod.enchlevellangpatch.impl;

import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableMap;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.UnmodifiableView;
import org.jspecify.annotations.Nullable;
import xland.mcmod.enchlevellangpatch.api.EnchantmentLevelLangPatch;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.invoke.*;
import java.util.*;
import java.util.function.Predicate;

import static java.lang.invoke.MethodHandles.*;

@AsmHook.AsmEntrypoint
public final class AsmHook {
    @Target({ElementType.TYPE, ElementType.METHOD})
    @Retention(RetentionPolicy.SOURCE)
    @interface AsmEntrypoint {}

    /*
     * Post-1.16 versions report the `storage` field already unmodifiable.
     *   [20w22a+ uses Guava's ImmutableMap; 24w33a+ uses Map.copyOf()]
     * 1.13.2~20w21a uses a mutable hashmap. We can optimize it.
     *
     * Optimization:
     * If version is <1.16-alpha.20.22.a, we wrap Collections.unmodifiableMap() at
     *   invocation point *in bytecode*.
     * Otherwise, we just pass through the argument.
     *
     * Fun fact: `ne.mi.cl.re.la.ClientLanguage` (moj-name, `TranslationStorage` in yarn)
     *   was named as `Locale` (`ne.mi.cl.re.la` in moj-name, `ne.mi.cl.re` in srg-name)
     *   until 20w22a.
     */
    // assert translations == Map.copyOf(translations) ||
    //          translations instanceof ImmutableMap ||
    //          translations == Collections.unmodifiableMap(translations)

    @AsmEntrypoint
    public static @Nullable String langPatchHookWithFallback(
            String key, @Unmodifiable Map<String, String> translations, String fallback
    ) {
        return LangPatchImpl.loop((Predicate<String> keyPredicate, EnchantmentLevelLangPatch valueMapping) -> {
            if (!keyPredicate.test(key)) return null;   // predicate fail, skip

            // returns nonnull -> interrupt; returns null -> skip
            return valueMapping.apply(translations, key, fallback);
        });
    }

    @AsmEntrypoint
    public static @Nullable String langPatchHook(String key, @Unmodifiable Map<String, String> translations) {
        return LangPatchImpl.loop((Predicate<String> keyPredicate, EnchantmentLevelLangPatch valueMapping) -> {
            if (!keyPredicate.test(key)) return null;   // predicate fail, skip

            // returns nonnull -> interrupt; returns null -> skip
            return valueMapping.apply(translations, key);
        });
    }

    @Deprecated
    @ApiStatus.ScheduledForRemoval(inVersion = "3.16")
    public static CallSite makeUnmodifiableView(Lookup ignoreLookup, String errorMessage, MethodType methodType,
                                                MethodHandle fallback,
                                                Object... checks) {
        Objects.requireNonNull(errorMessage);
        for (Object check : checks) {
            Preconditions.checkArgument(check instanceof Class<?> || check instanceof MethodHandle);
        }

        return new ConstantCallSite(fallback.asType(methodType));
    }

    @Deprecated
    @ApiStatus.ScheduledForRemoval(inVersion = "3.16")
    public static boolean isCollectionsUnmodifiable(Map<?, ?> map) {
        return isCollectionsUnmodifiableMap(map);
    }

    private static boolean isCollectionsUnmodifiableMap(Map<?, ?> map) {
        Map<?, ?> unmodifiable = Collections.unmodifiableMap(map);
        // unmodifiable.getClass() is exactly UnmodifiableMap and will not be its subclasses
        return (unmodifiable == map) || unmodifiable.getClass().isInstance(map);
    }

    /**
     * Returns an unmodifiable view of the specified map.
     *
     * <p>If the specified map is already known to be unmodifiable,
     * it may be returned directly. Otherwise, an unmodifiable
     * view backed by the specified map is returned.
     *
     * <p>Unlike {@link Map#copyOf(Map)}, this method does not
     * create an immutable snapshot and permits null keys and values
     * if supported by the original map.
     *
     * @param m the map
     * @return an unmodifiable view of the map, or {@code null}
     *         if the specified map is {@code null}
     */
    @AsmEntrypoint
    @ApiStatus.Experimental
    @Contract("null->null; !null->!null")
    public static <K, V> @Nullable @UnmodifiableView Map<K, V> toUnmodifiableMap(@Nullable Map<? extends K, ? extends V> m) {
        if (m == null) return null;
        // Map.copyOf()
        if (JdkUnmodifiableMaps.INSTANCE != null && JdkUnmodifiableMaps.INSTANCE.test(m)) return uncheckedCast(m);
        // instanceof ImmutableMap, ImmutableSortedMap
        if (m instanceof ImmutableMap) return uncheckedCast(m);
        // instanceof Collections.Unmodifiable[*]Map; is Collections.empty[Sorted,Navigable]Map
        if (isCollectionsUnmodifiableMap(m)) return uncheckedCast(m);
        // is Collections.emptyMap()
        if (m == Collections.EMPTY_MAP) return Collections.emptyMap();

        return Collections.unmodifiableMap(m);
    }

    @SuppressWarnings("unchecked")
    private static <K, V> Map<K, V> uncheckedCast(Map<? extends K, ? extends V> map) {
        return (Map<K, V>) map;
    }

    private static final class JdkUnmodifiableMaps implements Predicate<Object> {
        @Override
        public boolean test(Object map) {
            return mapN.isInstance(map) || map1.isInstance(map) || (map0 != null && map0.isInstance(map));
        }

        // use nullable to enhance constant folding
        static final @Nullable JdkUnmodifiableMaps INSTANCE;
        static {
            JdkUnmodifiableMaps instance;
            try {
                instance = computeInstance();
            } catch (Throwable e) {
                org.apache.logging.log4j.LogManager.getLogger(JdkUnmodifiableMaps.class).error(
                        "JdkUnmodifiableMaps.INSTANCE compute failure, fallback to JDK1.8 logic. " +
                                "JDK9 immutable collections will not be identified.",
                        e
                );
                instance = null;
            }
            INSTANCE = instance;
        }

        private final @Nullable Class<?> map0;
        private final Class<?> map1;
        private final Class<?> mapN;

        private JdkUnmodifiableMaps(@Nullable Class<?> map0, Class<?> map1, Class<?> mapN) {
            this.map0 = map0;
            this.map1 = map1;
            this.mapN = mapN;
        }

        private static JdkUnmodifiableMaps of(Object map0, Object map1, Object map2) {
            if (map0.getClass() == map2.getClass()) {
                return new JdkUnmodifiableMaps(null, map1.getClass(), map0.getClass());
            } else {
                return new JdkUnmodifiableMaps(map0.getClass(), map1.getClass(), map2.getClass());
            }
        }

        private static @Nullable JdkUnmodifiableMaps computeInstance() throws Throwable {
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();

            Object m1;
            // try finding Map.of(K, V), introduced in Java 9. If not found, it must be Java 8.
            try {
                final MethodHandle invokeM1 = lookup.findStatic(Map.class, "of", MethodType.methodType(Map.class, Object.class, Object.class));
                m1 = invokeM1.invoke("", "");
            } catch (NoSuchMethodException e) {
                return null;    // there is NO JdkUnmodifiableMap in this runtime
            }

            Object m0;
            {
                final MethodHandle invokeM0 = lookup.findStatic(Map.class, "of", MethodType.methodType(Map.class));
                m0 = invokeM0.invoke();
            }   // no try-catch, let it fail

            Object m2;
            {
                final MethodHandle invokeM2 = lookup.findStatic(Map.class, "of", MethodType.methodType(
                        Map.class, Object.class, Object.class, Object.class, Object.class
                ));
                m2 = invokeM2.invoke("", "", "1", "1");
                // no try-catch, let it fail
            }

            return JdkUnmodifiableMaps.of(m0, m1, m2);
        }
    }

    private AsmHook() {}
}
