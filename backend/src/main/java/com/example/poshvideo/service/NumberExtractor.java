package com.example.poshvideo.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the numbers in English text, written as digits ("₹50,000") or words ("fifty thousand"),
 * and normalises them so the two forms compare equal. Supports lakh and crore.
 */
public final class NumberExtractor {

    private static final Pattern DIGITS = Pattern.compile("\\d+(?:,\\d+)*(?:\\.\\d+)?");
    private static final Pattern WORD = Pattern.compile("[A-Za-z]+");

    private static final Map<String, Long> SMALL = Map.ofEntries(
            Map.entry("zero", 0L), Map.entry("one", 1L), Map.entry("two", 2L), Map.entry("three", 3L),
            Map.entry("four", 4L), Map.entry("five", 5L), Map.entry("six", 6L), Map.entry("seven", 7L),
            Map.entry("eight", 8L), Map.entry("nine", 9L), Map.entry("ten", 10L), Map.entry("eleven", 11L),
            Map.entry("twelve", 12L), Map.entry("thirteen", 13L), Map.entry("fourteen", 14L),
            Map.entry("fifteen", 15L), Map.entry("sixteen", 16L), Map.entry("seventeen", 17L),
            Map.entry("eighteen", 18L), Map.entry("nineteen", 19L), Map.entry("twenty", 20L),
            Map.entry("thirty", 30L), Map.entry("forty", 40L), Map.entry("fifty", 50L),
            Map.entry("sixty", 60L), Map.entry("seventy", 70L), Map.entry("eighty", 80L),
            Map.entry("ninety", 90L));

    private static final Map<String, Long> SCALE = Map.of(
            "thousand", 1_000L, "lakh", 100_000L, "lakhs", 100_000L,
            "crore", 10_000_000L, "crores", 10_000_000L, "million", 1_000_000L);

    private NumberExtractor() {
    }

    public static Set<String> extract(String text) {
        Set<String> found = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return found;
        }
        Matcher d = DIGITS.matcher(text);
        while (d.find()) {
            found.add(normalise(new BigDecimal(d.group().replace(",", ""))));
        }
        extractWords(text, found);
        return found;
    }

    private record Token(String word, int start, int end) {
    }

    private static void extractWords(String text, Set<String> found) {
        List<Token> tokens = new ArrayList<>();
        Matcher w = WORD.matcher(text);
        while (w.find()) {
            tokens.add(new Token(w.group().toLowerCase(), w.start(), w.end()));
        }
        int i = 0;
        while (i < tokens.size()) {
            if (!isNumberWord(tokens.get(i).word())) {
                i++;
                continue;
            }
            long current = 0;
            long total = 0;
            int count = 0;
            boolean lastWasScale = false;
            int j = i;
            while (j < tokens.size()) {
                Token t = tokens.get(j);
                if (j > i && !gapIsJoiner(text, tokens.get(j - 1), t)) {
                    break;
                }
                String word = t.word();
                if (SMALL.containsKey(word)) {
                    current += SMALL.get(word);
                    lastWasScale = false;
                    count++;
                } else if (word.equals("hundred")) {
                    current = (current == 0 ? 1 : current) * 100;
                    lastWasScale = true;
                    count++;
                } else if (SCALE.containsKey(word)) {
                    total += (current == 0 ? 1 : current) * SCALE.get(word);
                    current = 0;
                    lastWasScale = true;
                    count++;
                } else if (word.equals("and") && lastWasScale && j + 1 < tokens.size()
                        && isNumberWord(tokens.get(j + 1).word())) {
                    // "one hundred and five"
                    lastWasScale = false;
                } else {
                    break;
                }
                j++;
            }
            boolean loneOne = count == 1 && tokens.get(i).word().equals("one");
            if (!loneOne) {
                found.add(normalise(BigDecimal.valueOf(total + current)));
            }
            i = Math.max(j, i + 1);
        }
    }

    private static boolean isNumberWord(String word) {
        return SMALL.containsKey(word) || SCALE.containsKey(word) || word.equals("hundred");
    }

    /** Words belong to one number only if separated by spaces or a hyphen. */
    private static boolean gapIsJoiner(String text, Token a, Token b) {
        return text.substring(a.end(), b.start()).matches("[\\s-]+");
    }

    private static String normalise(BigDecimal n) {
        BigDecimal s = n.stripTrailingZeros();
        return s.scale() < 0 ? s.setScale(0).toPlainString() : s.toPlainString();
    }
}
