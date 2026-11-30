package com.apache.navbridge.nav;

import com.apache.navbridge.protocol.ManeuverType;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java parser for Google Maps navigation notification fields.
 */
public final class MapsNotificationParser {

    private static final Pattern DISTANCE_PATTERN = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(m|km|ft|mi)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern ETA_CLOCK_PATTERN = Pattern.compile(
            "(\\d{1,2}:\\d{2}(?:\\s*[AP]M)?)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern HOURS_PATTERN = Pattern.compile(
            "(\\d+)\\s*(?:hr|hrs|h)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern MINUTES_PATTERN = Pattern.compile(
            "(\\d+)\\s*(?:min|mins|m)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private MapsNotificationParser() {}

    public static NavUpdate parse(String title, String text, String subText, String bigText) {
        return parse(title, text, subText, bigText, null);
    }

    public static NavUpdate parse(
            String title,
            String text,
            String subText,
            String bigText,
            ManeuverType fallbackManeuver
    ) {
        String safeTitle = title != null ? title.trim() : "";
        String safeText = text != null ? text.trim() : "";
        String safeSub = subText != null ? subText.trim() : "";
        String safeBig = bigText != null ? bigText.trim() : "";

        int distanceMeters = parseDistanceToMeters(safeTitle);
        String distanceText = extractDistanceToken(safeTitle);
        String instruction = safeText;

        if (distanceMeters < 0) {
            distanceMeters = parseDistanceToMeters(safeText);
            distanceText = extractDistanceToken(safeText);
            if (!safeTitle.isEmpty()) {
                instruction = safeTitle;
            }
        }
        if (distanceMeters < 0) {
            distanceMeters = 0;
        }
        if (instruction.isEmpty()) {
            instruction = !safeBig.isEmpty() ? safeBig : safeTitle;
        }
        if (instruction.isEmpty()) {
            return null;
        }

        String etaText = "";
        Matcher etaMatcher = ETA_CLOCK_PATTERN.matcher(safeSub);
        if (etaMatcher.find()) {
            etaText = etaMatcher.group(1).trim();
        }

        int etaMinutes = parseEtaMinutes(safeSub);
        int totalRemainingMeters = parseDistanceToMeters(safeSub);
        if (totalRemainingMeters < 0) {
            totalRemainingMeters = distanceMeters;
        }

        ManeuverType maneuver = ManeuverType.fromInstructionOrNull(instruction);
        if (maneuver == null) {
            maneuver = fallbackManeuver != null ? fallbackManeuver : ManeuverType.STRAIGHT;
        }

        // Ignore non-navigation ongoing Maps notifications (e.g. "Driving", "Searching GPS")
        // that have no distance unless we have arrived at the destination.
        if (distanceMeters <= 0 && totalRemainingMeters <= 0 && maneuver != ManeuverType.DESTINATION) {
            return null;
        }

        String shortInstruction = shortenInstruction(instruction, maneuver);

        return new NavUpdate(
                shortInstruction,
                distanceMeters,
                distanceText.isEmpty() ? (distanceMeters + " m") : distanceText,
                etaText,
                etaMinutes,
                totalRemainingMeters,
                maneuver
        );
    }

    public static int parseEtaMinutes(String subText) {
        if (subText == null || subText.isEmpty()) {
            return 0;
        }
        // Only examine the duration segment before the first separator if present
        String durationPart = subText.split("[·|]")[0].trim();
        int totalMinutes = 0;
        Matcher hm = HOURS_PATTERN.matcher(durationPart);
        if (hm.find()) {
            totalMinutes += Integer.parseInt(hm.group(1)) * 60;
        }
        Matcher mm = MINUTES_PATTERN.matcher(durationPart);
        if (mm.find()) {
            totalMinutes += Integer.parseInt(mm.group(1));
        }
        return Math.max(0, totalMinutes);
    }

    public static int parseDistanceToMeters(String input) {
        if (input == null || input.isEmpty()) {
            return -1;
        }
        Matcher m = DISTANCE_PATTERN.matcher(input);
        if (!m.find()) {
            return -1;
        }
        try {
            double val = Double.parseDouble(m.group(1));
            String unit = m.group(2).toLowerCase();
            switch (unit) {
                case "km":
                    return (int) Math.round(val * 1000.0);
                case "m":
                    return (int) Math.round(val);
                case "mi":
                    return (int) Math.round(val * 1609.34);
                case "ft":
                    return (int) Math.round(val * 0.3048);
                default:
                    return -1;
            }
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String extractDistanceToken(String input) {
        if (input == null) {
            return "";
        }
        Matcher m = DISTANCE_PATTERN.matcher(input);
        return m.find() ? m.group(0).trim() : "";
    }

    private static String shortenInstruction(String instruction, ManeuverType maneuver) {
        String cleaned = instruction.replaceAll("\\s+", " ").trim();
        if (cleaned.length() <= 16) {
            return cleaned;
        }
        int ontoIdx = cleaned.toLowerCase().indexOf(" onto ");
        if (ontoIdx > 0 && ontoIdx <= 16) {
            return cleaned.substring(0, ontoIdx).trim();
        }
        int towardIdx = cleaned.toLowerCase().indexOf(" toward ");
        if (towardIdx > 0 && towardIdx <= 16) {
            return cleaned.substring(0, towardIdx).trim();
        }
        String label = maneuver.getDefaultLabel();
        return label.length() <= 16 ? label : cleaned.substring(0, 16);
    }
}
