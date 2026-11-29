package com.prdmanage.module.system;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import net.sourceforge.pinyin4j.PinyinHelper;

public final class PersonLoginName {

    private static final int MAX_LENGTH = 64;
    private static final Map<Integer, String> SURNAMES = Map.ofEntries(
            Map.entry((int) '单', "shan"), Map.entry((int) '曾', "zeng"), Map.entry((int) '解', "xie"),
            Map.entry((int) '仇', "qiu"), Map.entry((int) '区', "ou"), Map.entry((int) '查', "zha"),
            Map.entry((int) '乐', "yue"), Map.entry((int) '沈', "shen"), Map.entry((int) '翟', "zhai"),
            Map.entry((int) '贠', "yun"), Map.entry((int) '覃', "qin"), Map.entry((int) '朴', "piao"),
            Map.entry((int) '尉', "yu"), Map.entry((int) '盖', "ge"), Map.entry((int) '种', "chong"));

    private PersonLoginName() {
    }

    public static String allocate(String name, Predicate<String> taken) {
        String base = base(name);
        for (long occurrence = 1; ; occurrence++) {
            String suffix = occurrence == 1 ? "" : Long.toString(occurrence);
            String candidate = base.substring(0, Math.min(base.length(), MAX_LENGTH - suffix.length())) + suffix;
            if (!candidate.equals("admin") && !taken.test(candidate)) return candidate;
        }
    }

    private static String base(String name) {
        String normalized = Normalizer.normalize(name.strip(), Normalizer.Form.NFKC);
        var result = new StringBuilder();
        normalized.codePoints().forEachOrdered(codePoint -> {
            if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) {
                result.append(pinyin(codePoint, result.isEmpty()));
            } else {
                Normalizer.normalize(Character.toString(codePoint), Normalizer.Form.NFKD)
                        .toLowerCase(Locale.ROOT).chars()
                        .filter(c -> (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))
                        .forEach(result::appendCodePoint);
            }
        });
        return result.isEmpty() ? "user" : result.toString();
    }

    private static String pinyin(int codePoint, boolean surname) {
        if (surname && SURNAMES.containsKey(codePoint)) return SURNAMES.get(codePoint);
        String[] readings = Character.isBmpCodePoint(codePoint)
                ? PinyinHelper.toHanyuPinyinStringArray((char) codePoint) : null;
        if (readings == null || readings.length == 0) return "u" + Integer.toHexString(codePoint);
        String reading = readings[0];
        return reading.substring(0, reading.length() - 1).replace("u:", "v");
    }
}
