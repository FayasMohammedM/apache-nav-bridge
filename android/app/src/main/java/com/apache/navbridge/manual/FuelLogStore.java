package com.apache.navbridge.manual;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pure Java serializer, deserializer, and mileage calculator for fuel-up records.
 */
public final class FuelLogStore {

    private static final String RECORD_SEP = "\n";
    private static final String FIELD_SEP = "\t";

    private FuelLogStore() {}

    public static void recalculateMileages(List<FuelLogEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        List<FuelLogEntry> asc = new ArrayList<>(entries);
        Collections.sort(asc, Comparator.comparingDouble(e -> e.odoKm));
        for (int i = 0; i < asc.size(); i++) {
            FuelLogEntry cur = asc.get(i);
            if (i == 0) {
                cur.mileageKmpl = 0.0;
            } else {
                double dist = cur.odoKm - asc.get(i - 1).odoKm;
                if (dist > 0.0 && cur.liters > 0.0) {
                    cur.mileageKmpl = dist / cur.liters;
                } else {
                    cur.mileageKmpl = 0.0;
                }
            }
        }
        // Keep UI list newest-ODO first
        entries.sort((a, b) -> Double.compare(b.odoKm, a.odoKm));
    }

    public static double averageMileageKmpl(List<FuelLogEntry> entries) {
        if (entries == null || entries.size() < 2) {
            return 0.0;
        }
        List<FuelLogEntry> asc = new ArrayList<>(entries);
        Collections.sort(asc, Comparator.comparingDouble(e -> e.odoKm));
        double totalDist = 0.0;
        double totalLiters = 0.0;
        for (int i = 1; i < asc.size(); i++) {
            double dist = asc.get(i).odoKm - asc.get(i - 1).odoKm;
            if (dist > 0.0 && asc.get(i).liters > 0.0) {
                totalDist += dist;
                totalLiters += asc.get(i).liters;
            }
        }
        return totalLiters > 0.0 ? (totalDist / totalLiters) : 0.0;
    }

    public static double lastMileageKmpl(List<FuelLogEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return 0.0;
        }
        recalculateMileages(entries);
        for (FuelLogEntry e : entries) {
            if (e.mileageKmpl > 0.0) {
                return e.mileageKmpl;
            }
        }
        return 0.0;
    }

    public static double averageCostPerKm(List<FuelLogEntry> entries) {
        if (entries == null || entries.size() < 2) {
            return 0.0;
        }
        List<FuelLogEntry> asc = new ArrayList<>(entries);
        Collections.sort(asc, Comparator.comparingDouble(e -> e.odoKm));
        double totalDist = 0.0;
        double totalCost = 0.0;
        for (int i = 1; i < asc.size(); i++) {
            double dist = asc.get(i).odoKm - asc.get(i - 1).odoKm;
            if (dist > 0.0 && asc.get(i).costInr > 0.0) {
                totalDist += dist;
                totalCost += asc.get(i).costInr;
            }
        }
        return totalDist > 0.0 ? (totalCost / totalDist) : 0.0;
    }

    public static String serialize(List<FuelLogEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            FuelLogEntry e = entries.get(i);
            if (i > 0) {
                sb.append(RECORD_SEP);
            }
            sb.append(esc(e.id)).append(FIELD_SEP)
              .append(esc(e.date)).append(FIELD_SEP)
              .append(e.odoKm).append(FIELD_SEP)
              .append(e.liters).append(FIELD_SEP)
              .append(e.costInr).append(FIELD_SEP)
              .append(e.mileageKmpl);
        }
        return sb.toString();
    }

    public static List<FuelLogEntry> deserialize(String raw) {
        List<FuelLogEntry> list = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return list;
        }
        String[] lines = raw.split(RECORD_SEP);
        for (String line : lines) {
            if (line.trim().isEmpty()) {
                continue;
            }
            String[] parts = line.split(FIELD_SEP, -1);
            if (parts.length < 6) {
                continue;
            }
            list.add(new FuelLogEntry(
                    unesc(parts[0]),
                    unesc(parts[1]),
                    safeDouble(parts[2]),
                    safeDouble(parts[3]),
                    safeDouble(parts[4]),
                    safeDouble(parts[5])
            ));
        }
        recalculateMileages(list);
        return list;
    }

    private static double safeDouble(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return 0.0;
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
