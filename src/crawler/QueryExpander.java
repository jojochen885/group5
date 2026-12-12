package crawler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import model.Keyword;

public final class QueryExpander {
    public static final String VERSION = "2";

    private QueryExpander() {
    }

    public static String expand(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return "";
        }
        return analyze(rawQuery).getExpandedQuery();
    }

    public static Expansion analyze(String rawQuery) {
        String cleaned = rawQuery != null ? rawQuery.trim().replaceAll("\\s+", " ") : "";
        if (cleaned.isEmpty()) {
            return new Expansion("", "", Collections.emptyMap());
        }
        String lower = cleaned.toLowerCase(Locale.ROOT);
        Set<String> additions = new LinkedHashSet<>();

        boolean japanese = containsScript(cleaned, Character.UnicodeScript.HIRAGANA)
                || containsScript(cleaned, Character.UnicodeScript.KATAKANA);
        boolean korean = containsScript(cleaned, Character.UnicodeScript.HANGUL);
        boolean chinese = containsScript(cleaned, Character.UnicodeScript.HAN);
        boolean latin = containsLatinOrDigit(cleaned);

        if (japanese) {
            addIfMissing(additions, lower, "ファッション");
            addIfMissing(additions, lower, "服");
            addIfMissing(additions, lower, "コーデ");
        } else if (korean) {
            addIfMissing(additions, lower, "패션");
            addIfMissing(additions, lower, "의류");
            addIfMissing(additions, lower, "코디");
        } else if (chinese) {
            addIfMissing(additions, lower, "穿搭");
            addIfMissing(additions, lower, "服飾", "服裝", "服飾商品");
        } else if (latin) {
            addIfMissing(additions, lower, "clothing", "clothing", "apparel", "fashion");
            addIfMissing(additions, lower, "outfit", "outfit", "fashion", "clothing");
        } else {
            addIfMissing(additions, lower, "服飾");
            addIfMissing(additions, lower, "穿搭");
        }

        Map<String, Set<String>> intent = findNormalizedIntent(cleaned);
        Set<String> queryTypes = intent.keySet();
        if (!japanese && !korean) {
            String productWord = chinese ? "商品" : "products";
            if (queryTypes.contains("品牌")) {
                addIfMissing(additions, lower, productWord);
                addIfMissing(additions, lower, chinese ? "官方商店" : "official store");
            } else if (queryTypes.contains("種類")) {
                addIfMissing(additions, lower, productWord);
            } else if (queryTypes.contains("風格")) {
                addIfMissing(additions, lower, chinese ? "穿搭" : "outfit");
            }
        }

        String expanded = additions.isEmpty()
                ? cleaned : cleaned + " " + String.join(" ", additions);
        return new Expansion(cleaned, expanded, intent);
    }

    private static Map<String, Set<String>> findNormalizedIntent(String query) {
        Map<String, Set<String>> intent = new LinkedHashMap<>();
        List<String> terms = new ArrayList<>(Keyword.getRegisteredTerms());
        terms.sort((left, right) -> Integer.compare(right.length(), left.length()));
        for (String term : terms) {
            if (!containsTerm(query, term)) {
                continue;
            }
            String type = new Keyword(term).getType();
            if (type != null) {
                intent.computeIfAbsent(type, ignored -> new LinkedHashSet<>())
                        .add(new Keyword(term).getName());
            }
        }
        intent.put("domain", new LinkedHashSet<>(Collections.singleton("fashion")));
        Map<String, Set<String>> immutableIntent = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> entry : intent.entrySet()) {
            immutableIntent.put(entry.getKey(),
                    Collections.unmodifiableSet(new LinkedHashSet<>(entry.getValue())));
        }
        return Collections.unmodifiableMap(immutableIntent);
    }

    private static boolean containsTerm(String text, String term) {
        String lowerText = text.toLowerCase(Locale.ROOT);
        String lowerTerm = term.toLowerCase(Locale.ROOT);
        int from = 0;
        while ((from = lowerText.indexOf(lowerTerm, from)) >= 0) {
            int end = from + lowerTerm.length();
            if ((!isAsciiWordCharacter(lowerTerm.charAt(0)) || from == 0
                    || !isAsciiWordCharacter(lowerText.charAt(from - 1)))
                    && (!isAsciiWordCharacter(lowerTerm.charAt(lowerTerm.length() - 1))
                    || end == lowerText.length()
                    || !isAsciiWordCharacter(lowerText.charAt(end)))) {
                return true;
            }
            from = end;
        }
        return false;
    }

    private static boolean isAsciiWordCharacter(char character) {
        return (character >= 'A' && character <= 'Z')
                || (character >= 'a' && character <= 'z')
                || (character >= '0' && character <= '9');
    }

    private static void addIfMissing(
            Set<String> additions, String lowerQuery, String term, String... alternatives) {
        if (lowerQuery.contains(term.toLowerCase(Locale.ROOT))) {
            return;
        }
        for (String alternative : alternatives) {
            if (lowerQuery.contains(alternative.toLowerCase(Locale.ROOT))) {
                return;
            }
        }
        additions.add(term);
    }

    private static void addIfMissing(Set<String> additions, String lowerQuery, String term) {
        addIfMissing(additions, lowerQuery, term, new String[0]);
    }

    private static boolean containsScript(String text, Character.UnicodeScript script) {
        return text.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == script);
    }

    private static boolean containsLatinOrDigit(String text) {
        return text.codePoints().anyMatch(cp ->
                Character.isDigit(cp) || Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN);
    }

    public static final class Expansion {
        private final String rawQuery;
        private final String expandedQuery;
        private final Map<String, Set<String>> normalizedIntent;

        private Expansion(String rawQuery, String expandedQuery, Map<String, Set<String>> normalizedIntent) {
            this.rawQuery = rawQuery;
            this.expandedQuery = expandedQuery;
            this.normalizedIntent = normalizedIntent;
        }

        public String getRawQuery() {
            return rawQuery;
        }

        public String getExpandedQuery() {
            return expandedQuery;
        }

        public Map<String, Set<String>> getNormalizedIntent() {
            return normalizedIntent;
        }
    }
}
