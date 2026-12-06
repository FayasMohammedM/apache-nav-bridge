package com.apache.navbridge.manual;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure Java serializer/deserializer and helper for motorcycle service history records.
 * Uses an escaped line format so it runs identically on Android and in pure-Java unit tests.
 */
public final class ServiceHistoryStore {

    private static final String RECORD_SEP = "\n";
    private static final String FIELD_SEP = "\t";

    private ServiceHistoryStore() {}

    public static String serialize(List<ServiceHistoryEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            ServiceHistoryEntry e = entries.get(i);
            if (i > 0) {
                sb.append(RECORD_SEP);
            }
            sb.append(esc(e.id)).append(FIELD_SEP)
              .append(esc(e.date)).append(FIELD_SEP)
              .append(e.odoKm).append(FIELD_SEP)
              .append(esc(e.serviceType)).append(FIELD_SEP)
              .append(esc(e.workDone)).append(FIELD_SEP)
              .append(e.costInr).append(FIELD_SEP)
              .append(esc(e.serviceCenter)).append(FIELD_SEP)
              .append(esc(e.notes));
        }
        return sb.toString();
    }

    public static List<ServiceHistoryEntry> deserialize(String raw) {
        List<ServiceHistoryEntry> list = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return list;
        }
        String[] lines = raw.split(RECORD_SEP);
        for (String line : lines) {
            if (line.trim().isEmpty()) {
                continue;
            }
            String[] parts = line.split(FIELD_SEP, -1);
            if (parts.length < 8) {
                continue;
            }
            int odo = safeInt(parts[2]);
            int cost = safeInt(parts[5]);
            list.add(new ServiceHistoryEntry(
                    unesc(parts[0]),
                    unesc(parts[1]),
                    odo,
                    unesc(parts[3]),
                    unesc(parts[4]),
                    cost,
                    unesc(parts[6]),
                    unesc(parts[7])
            ));
        }
        return list;
    }

    public static int totalCost(List<ServiceHistoryEntry> entries) {
        int sum = 0;
        if (entries != null) {
            for (ServiceHistoryEntry e : entries) {
                sum += e.costInr;
            }
        }
        return sum;
    }

    private static int safeInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\t", "\\t")
                .replace("\n", "\\n")
                .replace("\r", "");
    }

    private static String unesc(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                if (next == 't') {
                    sb.append('\t');
                    i++;
                    continue;
                } else if (next == 'n') {
                    sb.append('\n');
                    i++;
                    continue;
                } else if (next == '\\') {
                    sb.append('\\');
                    i++;
                    continue;
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
