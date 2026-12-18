package xland.mcmod.enchlevellangpatch.api;

import org.apiguardian.api.API;
import org.intellij.lang.annotations.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;
import xland.mcmod.enchlevellangpatch.impl.ChineseExchange;
import xland.mcmod.enchlevellangpatch.impl.LangPatchImpl;
import xland.mcmod.enchlevellangpatch.impl.NamespacedKey;
import xland.mcmod.enchlevellangpatch.impl.NumberFormatUtil;

import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * An API to patch the language file of Minecraft, resource packs and mods.
 *
 * @see #apply(Map, String)
 */
@API(status = API.Status.STABLE)
@FunctionalInterface
@NullMarked
public interface EnchantmentLevelLangPatch {
    /**
     * Register language patch for any language item you want.
     *
     * @param keyPredicate Predicate for the language key. If {@code true},
     *                    {@code edition} will be applied to the
     *                    corresponding language item.
     * @param edition The patch for the corresponding language item
     *
     * @see #registerEnchantmentPatch(String, EnchantmentLevelLangPatch)
     * @see #registerPotionPatch(String, EnchantmentLevelLangPatch)
     */
    static void registerPatch(Predicate<String> keyPredicate,
                              EnchantmentLevelLangPatch edition) {
        LangPatchImpl.register(Objects.requireNonNull(keyPredicate, "keyPredicate"), Objects.requireNonNull(edition, "edition"));
    }

    /**
     * Provides an algorithm for int-to-roman translation.
     * Since there are only 3,998 roman number entries, this implementation
     * enumerates them from a precalculated table.
     *
     * @param num the integer
     * @return The number in roman format, or {@code null} if
     * {@code num} is out of range ({@code 1..3998}).
     */
    @NullUnmarked
    static String intToRoman(@Range(from = 1, to = 3998) int num) {
        return NumberFormatUtil.intToRoman(num);
    }

    /**
     * Converts a non-negative integer to Chinese numerals.
     *
     * <p>This overload uses the same shared memoization cache as the mod's
     * enchantment-level rendering, and is equivalent to
     * {@link #intToChinese(int, boolean, boolean) intToChinese(num, upper, true)}.
     * The cache is bounded and thread-safe, so repeated conversions of the same
     * values are cheap. If you convert many mostly-unique values, consider the
     * three-argument overload with {@code enableCache} set to {@code false} to
     * avoid polluting the shared cache.</p>
     *
     * @param num the non-negative integer to convert
     * @param upper whether to use uppercase (financial) Chinese numerals such as
     *              {@code 壹} and {@code 貳}, instead of the common forms such
     *              as {@code 一} and {@code 二}
     * @return the Chinese numeral representation of {@code num}; never
     *         {@code null}
     * @throws IllegalArgumentException if {@code num} is negative
     * @see #intToChinese(int, boolean, boolean)
     *
     * @since 3.13.0
     */
    @API(status = API.Status.EXPERIMENTAL, since = "3.13.0")
    static String intToChinese(@Range(from = 0, to = Integer.MAX_VALUE) int num, boolean upper) {
        return intToChinese(num, upper, true);
    }

    /**
     * Converts a non-negative integer to Chinese numerals, optionally using the
     * shared memoization cache.
     *
     * <p>The cache is bounded and thread-safe. Caching is recommended when the
     * same values are converted repeatedly, for example once per frame while
     * rendering a tooltip. For one-off or mostly-unique values above the
     * precomputed table range, passing {@code false} avoids cache pollution and
     * is usually faster. Disabling the cache only disables the shared
     * memoization cache; the precomputed table for values below {@code 256} is
     * still used.</p>
     *
     * @param num the non-negative integer to convert
     * @param upper whether to use uppercase (financial) Chinese numerals such as
     *              {@code 壹} and {@code 貳}, instead of the common forms such
     *              as {@code 一} and {@code 二}
     * @param enableCache whether to use the shared memoization cache
     * @return the Chinese numeral representation of {@code num}; never
     *         {@code null}
     * @throws IllegalArgumentException if {@code num} is negative
     * @see #intToChinese(int, boolean)
     *
     * @since 3.13.0
     */
    @API(status = API.Status.EXPERIMENTAL, since = "3.13.0")
    static String intToChinese(@Range(from = 0, to = Integer.MAX_VALUE) int num, boolean upper, boolean enableCache) {
        int format = upper ? ChineseExchange.UPPER : ChineseExchange.NORMAL;
        if (enableCache || num < 256) {
            return ChineseExchange.numberToChinese(num, format);
        } else {
            return ChineseExchange.numberToChineseCacheless(num, format);
        }
    }
    
    /**
     * <p>Register an extra rendering syntax for enchantment levels. </p>
     * <p>Won't be applied without invoking
     * {@link EnchantmentLevelLangPatchConfig#setCurrentEnchantmentHooks},
     * which switches the enchantment level patch to whichever you want.</p>
     *
     * @param id <a href="https://minecraft.wiki/w/Identifier">
     *           Namespaced key</a> for your patch. Please follow the naming rule
     *           of namespaced keys.
     * @param edition Your patch for enchantment levels.
     *
     * @see EnchantmentLevelLangPatchConfig#setCurrentEnchantmentHooks
     *
     * @see #registerPatch
     * @see #registerPotionPatch
     */
    static void registerEnchantmentPatch(
            @Pattern("^([0-9a-z_\\-]+:)?[0-9a-z_\\-/]+$") String id,
            EnchantmentLevelLangPatch edition) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(edition, "patch");
        LangPatchImpl.hookEnchantmentPatch(NamespacedKey.of(id), edition);
    }

    /**
     * <p>Register an extra rendering syntax for potion potency. </p>
     * <p>Won't be applied without invoking
     * {@link EnchantmentLevelLangPatchConfig#setCurrentPotionHooks},
     * which switches the potion potency patch to whichever you want.</p>
     *
     * @param id <a href="https://minecraft.wiki/w/Identifier">
     *           Namespaced key</a> for your patch. Please follow the naming rule
     *           of namespaced keys.
     * @param edition Your patch for potion potencies.
     *
     * @see EnchantmentLevelLangPatchConfig#setCurrentPotionHooks
     *
     * @see #registerPatch
     * @see #registerEnchantmentPatch
     */
    static void registerPotionPatch(
            @Pattern("^([0-9a-z_\\-]+:)?[0-9a-z_\\-/]+$") String id,
            EnchantmentLevelLangPatch edition) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(edition, "patch");
        LangPatchImpl.hookPotionPatch(NamespacedKey.of(id), edition);
    }

    /**
     * The entrypoint for {@link EnchantmentLevelLangPatch}.
     *
     * @param translationStorage an unmodifiable wrapping of
     *                          the current key-translation map
     * @param key the provided translation key when this
     * {@link EnchantmentLevelLangPatch patch} is applied.
     *
     * @return the translation (value) you modify. Returning null indicates remaining unchanged.
     * @see #apply(Map, String, String)
     */
    @Nullable String apply(@Unmodifiable Map<String, String> translationStorage, String key);

    /**
     * The entrypoint for {@link EnchantmentLevelLangPatch}, with fallback string given.
     *
     * @param translationStorage an unmodifiable wrapping of
     *                          the current key-translation map
     * @param key the provided translation key when this
     * {@link EnchantmentLevelLangPatch patch} is applied.
     * @param fallback the fallback translation provided.
     *
     * @return the translation (value) you modify. Returning null indicates remaining unchanged.
     *
     * @implNote <p>This method is invoked by Minecraft 1.19.4 or above, which always
     * gives a fallback that is defaulted to {@code key}. So if you want to override
     * this method, please check whether {@code key} is equal to {@code fallback}.</p>
     * <p>In addition, {@link #apply(Map, String)} should be implemented as well even
     * if your mod is not designed for 1.19.3 or older versions.</p>
     *
     * @see #apply(Map, String)
     */
    default @Nullable String apply(@Unmodifiable Map<String, String> translationStorage, String key, String fallback) {
        return apply(translationStorage, key);
    }

    /**
     * <p>An {@link EnchantmentLevelLangPatch} that receives a fallback string.</p>
     * <p>This should be used when your patch is <b>only</b> applied in Minecraft 1.19.4+,
     * as the patch will be <b>ignored</b> when the fallback string is absent.</p>
     *
     * Example: <blockquote><pre>
     *     EnchantmentLevelLangPatch.registerPatch(
     *         key -> key.startsWith("example.prefix."),
     *         EnchantmentLevelLangPatch.withFallback((storage, key, fallback) -> Example.hook(key, fallback))
     *     )
     * </pre></blockquote>
     */
    @FunctionalInterface
    interface WithFallback extends EnchantmentLevelLangPatch {
        @Nullable
        default String apply(@Unmodifiable Map<String, String> translationStorage, String key) {
            return null;
        }

        @Override
        @Nullable
        String apply(@Unmodifiable Map<String, String> translationStorage, String key, String fallback);
    }

    /**
     * <p>Creates an {@link EnchantmentLevelLangPatch} that receives a fallback string.</p>
     * <p>This should be used when your patch is <b>only</b> applied in Minecraft 1.19.4+,
     * as the patch will be <b>ignored</b> when the fallback string is absent.</p>
     *
     * Example: <blockquote><pre>
     *     EnchantmentLevelLangPatch.registerPatch(
     *         key -> key.startsWith("example.prefix."),
     *         EnchantmentLevelLangPatch.withFallback((storage, key, fallback) -> Example.hook(key, fallback))
     *     )
     * </pre></blockquote>
     *
     * @param patch the patch, recommended to be a lambda
     * @return the patch itself
     */
    @SuppressWarnings("unused")
    @Contract(pure = true, value = "_ -> param1")
    static EnchantmentLevelLangPatch withFallback(WithFallback patch) {
        return patch;
    }
}
