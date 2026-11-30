package com.apache.navbridge.manual;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure Java offline BM25 search engine over the 2025 Apache RTR 160 2V manual chunks.
 */
public final class ManualSearchEngine {

    public static final class SearchResult {
        public final int page;
        public final String section;
        public final String snippet;
        public final String fullText;
        public final double score;

        public SearchResult(int page, String section, String snippet, String fullText, double score) {
            this.page = page;
            this.section = section;
            this.snippet = snippet;
            this.fullText = fullText;
            this.score = score;
        }
    }

    private static final double K1 = 1.5;
    private static final double B = 0.75;

    private final List<ManualChunk> chunks;
    private final List<Map<String, Integer>> docTermFreqs;
    private final List<Integer> docLengths;
    private final Map<String, Integer> docFreq;
    private final double avgDocLen;

    public ManualSearchEngine(List<ManualChunk> chunks) {
        this.chunks = chunks != null ? chunks : Collections.emptyList();
        this.docTermFreqs = new ArrayList<>(this.chunks.size());
        this.docLengths = new ArrayList<>(this.chunks.size());
        this.docFreq = new HashMap<>();

        long totalLen = 0;
        for (ManualChunk chunk : this.chunks) {
            List<String> tokens = tokenize(chunk.text + " " + chunk.section);
            Map<String, Integer> tf = new HashMap<>();
            for (String t : tokens) {
                tf.put(t, tf.getOrDefault(t, 0) + 1);
            }
            for (String uniqueTerm : tf.keySet()) {
                docFreq.put(uniqueTerm, docFreq.getOrDefault(uniqueTerm, 0) + 1);
            }
            docTermFreqs.add(tf);
            docLengths.add(tokens.size());
            totalLen += tokens.size();
        }
        this.avgDocLen = this.chunks.isEmpty() ? 1.0 : (totalLen / (double) this.chunks.size());
    }

    public List<SearchResult> search(String query, int limit) {
        if (query == null || query.trim().isEmpty() || chunks.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> qTokens = tokenize(query);
        if (qTokens.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> uniqueQuery = new HashSet<>(qTokens);
        String lowerPhrase = query.trim().toLowerCase(Locale.US);
        int n = chunks.size();

        List<SearchResult> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Map<String, Integer> tfMap = docTermFreqs.get(i);
            int dl = docLengths.get(i);
            double score = 0.0;

            for (String term : uniqueQuery) {
                Integer tfObj = tfMap.get(term);
                if (tfObj == null || tfObj == 0) {
                    continue;
                }
                int df = docFreq.getOrDefault(term, 0);
                double idf = Math.log(1.0 + (n - df + 0.5) / (df + 0.5));
                double tf = tfObj;
                double denom = tf + K1 * (1.0 - B + B * (dl / avgDocLen));
                score += idf * ((tf * (K1 + 1.0)) / denom);
            }

            if (score > 0.0) {
                ManualChunk chunk = chunks.get(i);
                if (chunk.text.toLowerCase(Locale.US).contains(lowerPhrase)) {
                    score += 2.0; // exact phrase boost
                }
                results.add(new SearchResult(
                        chunk.page,
                        chunk.section,
                        buildSnippet(chunk.text, qTokens),
                        chunk.text,
                        score
                ));
            }
        }

        results.sort((a, b) -> Double.compare(b.score, a.score));
        return results.size() > limit ? results.subList(0, limit) : results;
    }

    private static String buildSnippet(String text, List<String> qTokens) {
        if (text.length() <= 260) {
            return text;
        }
        String low = text.toLowerCase(Locale.US);
        int bestPos = 0;
        for (String t : qTokens) {
            int idx = low.indexOf(t);
            if (idx >= 0) {
                bestPos = Math.max(0, idx - 60);
                break;
            }
        }
        int end = Math.min(text.length(), bestPos + 260);
        String prefix = bestPos > 0 ? "..." : "";
        String suffix = end < text.length() ? "..." : "";
        return prefix + text.substring(bestPos, end).trim() + suffix;
    }

    public static List<String> getHighlightTerms(String query) {
        if (query == null || query.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String[] raw = query.toLowerCase(Locale.US).split("[^a-z0-9]+");
        Set<String> terms = new HashSet<>();
        for (String r : raw) {
            if (r.length() < 2) continue;
            terms.add(r);
            String norm = normalizeTerm(r);
            terms.add(norm);
            if ("tyre".equals(norm)) {
                terms.add("tyre");
                terms.add("tyres");
                terms.add("tire");
            } else if ("lubricate".equals(norm)) {
                terms.add("lube");
                terms.add("lubricate");
                terms.add("lubrication");
            } else if ("fuel".equals(norm)) {
                terms.add("fuel");
                terms.add("petrol");
            } else if ("pressure".equals(norm)) {
                terms.add("pressure");
                terms.add("psi");
            } else if ("fuse".equals(norm)) {
                terms.add("fuse");
                terms.add("fuses");
            } else if ("mode".equals(norm)) {
                terms.add("mode");
                terms.add("modes");
            }
        }
        return new ArrayList<>(terms);
    }

    static List<String> tokenize(String input) {
        if (input == null || input.isEmpty()) {
            return Collections.emptyList();
        }
        String[] raw = input.toLowerCase(Locale.US).split("[^a-z0-9]+");
        List<String> out = new ArrayList<>(raw.length);
        for (String r : raw) {
            if (r.length() < 2) {
                continue;
            }
            out.add(normalizeTerm(r));
        }
        return out;
    }

    private static String normalizeTerm(String t) {
        switch (t) {
            case "tire":
            case "tires":
            case "tyres":
                return "tyre";
            case "lube":
            case "lubrication":
            case "lubricate":
                return "lubricate";
            case "petrol":
                return "fuel";
            case "kilometer":
            case "kilometers":
            case "kms":
                return "km";
            case "fuses":
                return "fuse";
            case "modes":
                return "mode";
            case "psi":
                return "pressure";
            default:
                return t;
        }
    }
}
