package xland.mcmod.enchlevellangpatch.impl;

import org.intellij.lang.annotations.MagicConstant;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.VisibleForTesting;

public final class ChineseExchange {
    private final NumResultCacheMap cacheMap = new NumResultCacheMap();

    private final String[] digitUnits;
    private final char[] digits;
    private final String[] sectionUnits;
    private final char zero;
    private final String zeroString;
    private final boolean omitLeadingOneInTen;

    public static final int NORMAL = 0, UPPER = 1;

    private static final class Lazy {
        static final ChineseExchange[] EXCHANGES = {
                new ChineseExchange(
                        new String[]{"", "十", "百", "千"},
                        "零一二三四五六七八九".toCharArray(),
                        new String[]{"", "万", "亿", "万亿"},
                        "零", true
                ),
                new ChineseExchange(
                        new String[]{"", "拾", "佰", "仟"},
                        "零壹貳叄肆伍陸柒捌玖".toCharArray(),
                        new String[]{"", "萬", "億", "兆"},
                        "零", true
                )
        };
    }

    ChineseExchange(
            String[] digitUnits,
            char[] digits,
            String[] sectionUnits,
            String zeroString,
            boolean omitLeadingOneInTen
    ) {
        this.digitUnits = digitUnits;
        this.digits = digits;
        this.sectionUnits = sectionUnits;
        this.zero = digits[0];
        this.zeroString = zeroString;
        this.omitLeadingOneInTen = omitLeadingOneInTen;
    }

    public static String numberToChinese(
            @Range(from = 0, to = Integer.MAX_VALUE) int num,
            @MagicConstant(intValues = {NORMAL, UPPER}) int type
    ) {
        checkArguments(num, type);

        if (Debug.NO_CACHE_CHINESE) {
            return numberToChineseCacheless(num, type);
        }

        if (num < 256) {
            return ValueTableHolder.CHINESE[type * 256 + num];
        }

        return Lazy.EXCHANGES[type].numberToChinese(num);
    }

    @VisibleForTesting
    public static String numberToChineseCacheless(
            int num,
            @MagicConstant(intValues = {NORMAL, UPPER}) int type
    ) {
        checkArguments(num, type);
        return Lazy.EXCHANGES[type].numberToChinese0(num);
    }

    private static void checkArguments(int num, int type) {
        if (num < 0) {
            throw new IllegalArgumentException("num must be non-negative: " + num);
        }

        if (type != NORMAL && type != UPPER) {
            throw new IllegalArgumentException("Unknown number type: " + type);
        }
    }

    /**
     * Converts a non-negative integer to Chinese numerals, using the FIFO cache.
     */
    String numberToChinese(int num) {
        return cacheMap.computeIfAbsent(num, this::numberToChinese0);
    }

    /**
     * Converts a non-negative integer without using the cache.
     */
    private String numberToChinese0(int num) {
        if (num == 0) {
            return zeroString;
        }

        // An int has at most three 4-digit sections.
        int[] sections = new int[3];
        int count = 0;

        while (num > 0) {
            sections[count++] = num % 10000;
            num /= 10000;
        }

        StringBuilder result = new StringBuilder(24);
        boolean skippedSection = false;

        // Process sections from high to low.
        for (int i = count - 1; i >= 0; i--) {
            int section = sections[i];

            if (section == 0) {
                skippedSection = true;
                continue;
            }

            // A zero is needed between sections if:
            // 1. One or more entire sections were skipped.
            // 2. The current section has leading zero digits.
            if (result.length() > 0 && (skippedSection || section < 1000)) {
                result.append(zero);
            }

            // Only omit the leading one in the highest significant section.
            boolean omitOne = result.length() == 0
                    && omitLeadingOneInTen
                    && section >= 10
                    && section < 20;

            appendSection(section, result, omitOne);
            result.append(sectionUnits[i]);

            skippedSection = false;
        }

        return result.toString();
    }

    /**
     * Appends a 4-digit section in Chinese numerals.
     *
     * @param num      section value (0-9999)
     * @param result   destination builder
     * @param omitOne  whether to omit the leading one in the tens position
     */
    private void appendSection(int num, StringBuilder result, boolean omitOne) {
        boolean emitted = false;
        boolean pendingZero = false;

        for (int position = 3; position >= 0; position--) {
            int digit = num / POWERS_OF_TEN[position] % 10;

            if (digit == 0) {
                if (emitted) {
                    pendingZero = true;
                }
                continue;
            }

            if (pendingZero) {
                result.append(zero);
                pendingZero = false;
            }

            if (!(omitOne && !emitted && position == 1 && digit == 1)) {
                result.append(digits[digit]);
            }

            result.append(digitUnits[position]);
            emitted = true;
        }
    }

    private static final int[] POWERS_OF_TEN = {
            1, 10, 100, 1000
    };
}