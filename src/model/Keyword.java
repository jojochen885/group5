package model;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Records canonical keyword names, types, weights, and match counts.
 */
public class Keyword {
    private String name;
    private double count;
    private double weight;

    private static final Map<String, Double> WEIGHT_TABLE = new HashMap<>();
    private static final Map<String, String> TERM_TYPE = new HashMap<>();
    private static final Map<String, String> REGISTERED_TERMS = new HashMap<>();
    private static final Map<String, String> CANONICAL_TERMS = new HashMap<>();

    static {
        loadDictionary();
    }

    private static void loadDictionary() {
        try (InputStream resource = Keyword.class.getClassLoader().getResourceAsStream("synonyms.csv")) {
            if (resource != null) {
                loadDictionary(new BufferedReader(
                        new java.io.InputStreamReader(resource, StandardCharsets.UTF_8)));
                return;
            }
        } catch (IOException e) {
            throw new ExceptionInInitializerError("Could not load synonyms.csv: " + e.getMessage());
        }

        Path dictionaryPath = Paths.get("src", "resources", "synonyms.csv");
        if (!Files.isRegularFile(dictionaryPath)) {
            dictionaryPath = Paths.get("resources", "synonyms.csv");
        }
        if (!Files.isRegularFile(dictionaryPath)) {
            throw new ExceptionInInitializerError(
                    "Required keyword dictionary not found: src/resources/synonyms.csv");
        }
        try {
            loadDictionary(Files.newBufferedReader(dictionaryPath, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ExceptionInInitializerError(
                    "Could not read " + dictionaryPath + ": " + e.getMessage());
        }
    }

    private static void loadDictionary(BufferedReader reader) throws IOException {
        try (BufferedReader input = reader) {
            String header = input.readLine();
            if (!"type,weight,canonical,aliases".equals(header)) {
                throw new IllegalStateException("synonyms.csv must start with type,weight,canonical,aliases");
            }
            String row;
            int rowNumber = 1;
            while ((row = input.readLine()) != null) {
                rowNumber++;
                if (row.isBlank()) {
                    continue;
                }
                String[] columns = row.split(",", -1);
                if (columns.length != 4 || columns[0].isBlank() || columns[2].isBlank()) {
                    throw new IllegalStateException("Invalid synonyms.csv row " + rowNumber);
                }
                double weight;
                try {
                    weight = Double.parseDouble(columns[1].trim());
                } catch (NumberFormatException e) {
                    throw new IllegalStateException("Invalid weight on synonyms.csv row " + rowNumber, e);
                }
                if (!Double.isFinite(weight) || weight < 0) {
                    throw new IllegalStateException("Invalid weight on synonyms.csv row " + rowNumber);
                }
                String type = columns[0].trim();
                String canonical = columns[2].trim();
                register(columns[2].trim(), canonical, weight, type);
                if (!columns[3].isBlank()) {
                    for (String alias : columns[3].split("\\|", -1)) {
                        if (alias.isBlank()) {
                            throw new IllegalStateException("Empty alias on synonyms.csv row " + rowNumber);
                        }
                        register(alias.trim(), canonical, weight, type);
                    }
                }
            }
            if (REGISTERED_TERMS.isEmpty()) {
                throw new IllegalStateException("synonyms.csv contains no terms");
            }
        }
    }

    private static void register(String term, String canonical, double weight, String type) {
        String key = normalize(term);
        String canonicalKey = normalize(canonical);
        String existingCanonical = CANONICAL_TERMS.get(key);
        if (existingCanonical != null && !existingCanonical.equals(canonical)) {
            throw new IllegalStateException(
                    "Duplicate keyword or alias maps to different canonical terms: " + term);
        }
        if (existingCanonical != null
                && (!weightEquals(WEIGHT_TABLE.get(key), weight)
                || !type.equals(TERM_TYPE.get(key)))) {
            throw new IllegalStateException("Conflicting keyword configuration: " + term);
        }
        CANONICAL_TERMS.put(key, canonical);
        WEIGHT_TABLE.put(key, weight);
        TERM_TYPE.put(key, type);
        REGISTERED_TERMS.put(key, term);
        CANONICAL_TERMS.put(canonicalKey, canonical);
    }

    private static boolean weightEquals(Double existing, double expected) {
        return existing != null && Double.compare(existing, expected) == 0;
    }

    private static String normalize(String word) {
        return word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
    }

    public Keyword(String name, double weight) {
        this.name = canonicalize(name);
        this.weight = weight;
        this.count = 0;
    }

    public Keyword(String name) {
        this.name = canonicalize(name);
        this.weight = WEIGHT_TABLE.getOrDefault(normalize(name), 1.0);
        this.count = 0;
    }

    private static String canonicalize(String word) {
        String trimmed = word != null ? word.trim() : "";
        return CANONICAL_TERMS.getOrDefault(normalize(trimmed), trimmed);
    }

    public String getName() { return name; }
    public double getCount() { return count; }
    public double getWeight() { return weight; }

    public String getType() {
        return TERM_TYPE.get(normalize(name));
    }

    public static Set<String> getRegisteredTerms() {
        return Collections.unmodifiableSet(new HashSet<>(REGISTERED_TERMS.values()));
    }

    public static Set<String> getRegisteredTerms(String type) {
        Set<String> terms = new HashSet<>();
        for (Map.Entry<String, String> entry : TERM_TYPE.entrySet()) {
            if (type != null && type.equals(entry.getValue())) {
                terms.add(REGISTERED_TERMS.get(entry.getKey()));
            }
        }
        return Collections.unmodifiableSet(terms);
    }

    public static Set<String> getCanonicalTerms() {
        return Collections.unmodifiableSet(new HashSet<>(CANONICAL_TERMS.values()));
    }

    public static Set<String> getTermsForCanonical(String canonical) {
        Set<String> terms = new HashSet<>();
        for (Map.Entry<String, String> entry : CANONICAL_TERMS.entrySet()) {
            if (canonical != null && canonical.equals(entry.getValue())) {
                terms.add(REGISTERED_TERMS.get(entry.getKey()));
            }
        }
        return Collections.unmodifiableSet(terms);
    }

    public double getScore() {
        return count * weight;
    }

    public void setCount(double count) {
        this.count = Math.max(0.0, Math.min(count, 10.0));
    }
}
