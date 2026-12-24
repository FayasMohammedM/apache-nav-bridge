package com.apache.navbridge.protocol;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Calendar;
import java.util.regex.Pattern;

/**
 * Pure Java BLE packet encoder for the 2025 TVS Apache RTR 160 2V instrument cluster.
 * Produces 20-byte frames for characteristic 0x5352 with XOR 0xEB obfuscation
 * and 8-bit 1's-complement checksum on navigation frames (5A 4E / 5B 4F).
 */
public final class TvsPacketEncoder {

    public static final int FRAME_LENGTH = 20;
    public static final byte XOR_KEY = (byte) 0xEB;
    public static final byte FOOTER = (byte) 0xFF;
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{Mn}+");
    private static final char[] HEX_DIGITS = "0123456789ABCDEF".toCharArray();
    private static final byte[] CLEAR_NAV_FRAME = buildClearNavFrame();
    private static final byte[] SECONDARY_SYNC_FRAME = buildSecondarySyncFrame();

    private TvsPacketEncoder() {}

    /**
     * Encodes the 5A 4E navigation metrics and turn-arrow frame.
     *
     * @param distanceToTurnMeters Distance to next turn in meters (0..65535).
     * @param etaMinutes           Remaining route time in minutes (0..65535).
     * @param totalRemainingMeters Total remaining route distance in meters (0..16777215).
     * @param arrowOpcode          Turn arrow opcode (e.g. 0x03 for Right Turn).
     * @param navState             Navigation state (0x01 active/coming, 0x08 arrived).
     */
    public static byte[] encodeNavMetrics(
            int distanceToTurnMeters,
            int etaMinutes,
            int totalRemainingMeters,
            int arrowOpcode,
            int navState
    ) {
        byte[] frame = new byte[FRAME_LENGTH];
        frame[0] = (byte) 0x5A;
        frame[1] = (byte) 0x4E;

        int dist = Math.max(0, Math.min(0xFFFF, distanceToTurnMeters));
        frame[2] = (byte) ((dist >> 8) & 0xFF);
        frame[3] = (byte) (dist & 0xFF);

        int mins = Math.max(0, Math.min(0xFFFF, etaMinutes));
        frame[4] = (byte) ((mins >> 8) & 0xFF);
        frame[5] = (byte) (mins & 0xFF);

        int leftM = Math.max(0, Math.min(0xFFFFFF, totalRemainingMeters));
        frame[6] = (byte) ((leftM >> 16) & 0xFF);
        frame[7] = (byte) ((leftM >> 8) & 0xFF);
        frame[8] = (byte) (leftM & 0xFF);

        frame[9] = (byte) (arrowOpcode & 0xFF);
        frame[10] = (byte) 0x01; // 1 text line
        frame[11] = (byte) 0xFF; // Apache-specific flag verified in capture
        frame[14] = (byte) (navState & 0xFF);

        return finalizeFrame(frame, true);
    }

    public static byte[] encodeNavMetrics(int distanceToTurnMeters, int totalRemainingMeters, int arrowOpcode) {
        return encodeNavMetrics(distanceToTurnMeters, 0, totalRemainingMeters, arrowOpcode, 0x01);
    }

    /**
     * The 2025 Apache RTR 160 2V LCD truncates distances under 100m to "0 0m".
     * Clamping active turn distances (1..99m) to 100m keeps the turn prompt visible.
     */
    public static int clusterSafeDistance(int distanceToTurnMeters) {
        if (distanceToTurnMeters > 0 && distanceToTurnMeters < 100) {
            return 100;
        }
        return Math.max(0, distanceToTurnMeters);
    }

    /**
     * Encodes the 5A 4E idle / clear-navigation frame.
     */
    public static byte[] encodeClearNav() {
        return CLEAR_NAV_FRAME.clone();
    }

    private static byte[] buildClearNavFrame() {
        byte[] frame = new byte[FRAME_LENGTH];
        frame[0] = (byte) 0x5A;
        frame[1] = (byte) 0x4E;
        return finalizeFrame(frame, true);
    }

    /**
     * Encodes the 5B 4F instruction text frame (16-byte ASCII, null-padded).
     */
    public static byte[] encodeNavText(String instruction) {
        return encodeTextFrame((byte) 0x4F, instruction, 16, true);
    }

    /**
     * Encodes the 5B 43 incoming call alert frame (17-char ASCII caller name/number).
     */
    public static byte[] encodeCallerAlert(String caller) {
        return encodeTextFrame((byte) 0x43, caller, 17, false);
    }

    /**
     * Encodes the 5B 53 incoming SMS/message alert frame (16-char ASCII).
     */
    public static byte[] encodeSmsAlert(String message) {
        return encodeTextFrame((byte) 0x53, message, 16, false);
    }

    /**
     * Rounds distance for clean rider countdown:
     * - 1..20m: 1m steps (20, 19, 18...)
     * - 21..50m: 5m steps (50, 45, 40, 35, 30, 25)
     * - >50m: exact meters
     */
    public static int stepDisplayDistance(int distanceMeters) {
        if (distanceMeters <= 0) {
            return 0;
        }
        if (distanceMeters <= 20) {
            return distanceMeters;
        }
        if (distanceMeters <= 50) {
            return (distanceMeters / 5) * 5;
        }
        return distanceMeters;
    }

    /**
     * Formats Line 1 (5B 4F) text for the cluster:
     * - 1..50m: shows stepped countdown ("45m Turn right", "18m Turn right")
     *   because the LCD's numeric Line 2 holds at 100m under 100m.
     * - 51..99m: prefixes "NOW: "
     */
    public static String formatClusterNavText(String instruction, int distanceMeters) {
        String base = sanitizeForCluster(instruction);
        int stepped = stepDisplayDistance(distanceMeters);
        if (stepped > 0 && stepped <= 50) {
            String prefix = stepped + "m ";
            base = base.isEmpty() ? (stepped + "m") : (prefix + base);
        } else if (distanceMeters > 50 && distanceMeters < 100 && !base.toUpperCase().startsWith("NOW")) {
            base = base.isEmpty() ? "NOW" : ("NOW: " + base);
        }
        return base.length() > 16 ? base.substring(0, 16).trim() : base;
    }

    /**
     * Folds accented Latin characters to plain ASCII and strips unsupported
     * symbols/emojis that render as mojibake on the Apache LCD.
     */
    public static String sanitizeForCluster(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
        String noMarks = COMBINING_MARKS.matcher(decomposed).replaceAll("");
        StringBuilder sb = new StringBuilder(noMarks.length());
        boolean lastSpace = false;
        for (int i = 0; i < noMarks.length(); i++) {
            char ch = noMarks.charAt(i);
            boolean ok = (ch >= 'A' && ch <= 'Z')
                    || (ch >= 'a' && ch <= 'z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '+' || ch == '-' || ch == '<' || ch == '>' || ch == '^' || ch == ':';
            if (ok) {
                sb.append(ch);
                lastSpace = false;
            } else if (!lastSpace) {
                sb.append(' ');
                lastSpace = true;
            }
        }
        return sb.toString().trim();
    }

    private static byte[] encodeTextFrame(byte dataId, String text, int maxLen, boolean withChecksum) {
        byte[] frame = new byte[FRAME_LENGTH];
        frame[0] = (byte) 0x5B;
        frame[1] = dataId;

        String clean = sanitizeForCluster(text);
        if (!clean.isEmpty()) {
            byte[] ascii = clean.getBytes(StandardCharsets.US_ASCII);
            int copyLen = Math.min(ascii.length, maxLen);
            System.arraycopy(ascii, 0, frame, 2, copyLen);
        }

        return finalizeFrame(frame, withChecksum);
    }

    /**
     * Encodes the 5B 4A clock and phone status heartbeat frame.
     */
    public static byte[] encodeClockHeartbeat(
            int hour12,
            int minute,
            int second,
            boolean isPm,
            int signalBars,
            int dayOfMonth,
            int month1Based,
            int year2Digit,
            int statusFlags
    ) {
        byte[] frame = new byte[FRAME_LENGTH];
        frame[0] = (byte) 0x5B;
        frame[1] = (byte) 0x4A;
        frame[2] = (byte) (statusFlags & 0xFF);
        frame[3] = (byte) 0x78;
        frame[6] = (byte) (hour12 & 0xFF);
        frame[7] = (byte) (minute & 0xFF);
        frame[8] = (byte) (second & 0xFF);
        frame[9] = (byte) (isPm ? 0x01 : 0x00);
        frame[10] = (byte) 0x30;
        frame[11] = (byte) Math.max(0, Math.min(4, signalBars));
        frame[12] = (byte) (dayOfMonth & 0xFF);
        frame[13] = (byte) (month1Based & 0xFF);
        frame[14] = (byte) (year2Digit & 0xFF);
        return finalizeFrame(frame, false);
    }

    /**
     * Convenience helper using the device's current wall-clock time,
     * packing (signalBars << 4) | batteryBars into byte[2].
     */
    public static byte[] encodeCurrentClockHeartbeat(int signalBars, int batteryBars) {
        Calendar cal = Calendar.getInstance();
        int hour12 = cal.get(Calendar.HOUR);
        if (hour12 == 0) {
            hour12 = 12;
        }
        int minute = cal.get(Calendar.MINUTE);
        int second = cal.get(Calendar.SECOND);
        boolean isPm = cal.get(Calendar.AM_PM) == Calendar.PM;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int month = cal.get(Calendar.MONTH) + 1;
        int year2 = cal.get(Calendar.YEAR) % 100;
        int sig = Math.max(0, Math.min(4, signalBars));
        int batt = Math.max(0, Math.min(4, batteryBars));
        int statusFlags = (sig << 4) | batt;
        return encodeClockHeartbeat(hour12, minute, second, isPm, sig, day, month, year2, statusFlags);
    }

    /**
     * Encodes the constant 5A F1 secondary sync frame sent ~150 ms after 5B 4A.
     */
    public static byte[] encodeSecondarySync() {
        return SECONDARY_SYNC_FRAME.clone();
    }

    private static byte[] buildSecondarySyncFrame() {
        byte[] frame = new byte[FRAME_LENGTH];
        frame[0] = (byte) 0x5A;
        frame[1] = (byte) 0xF1;
        frame[2] = (byte) 0x05;
        frame[3] = (byte) 0x05;
        frame[5] = (byte) 0x02;
        frame[9] = (byte) 0x1D;
        frame[10] = (byte) 0x0A;
        frame[11] = (byte) 0xEA;
        frame[13] = (byte) 0x01;
        return finalizeFrame(frame, false);
    }

    /**
     * Computes optional 1's-complement checksum on decoded bytes[0..17],
     * XORs bytes[2..18] with 0xEB, and sets byte[19] = 0xFF.
     */
    private static byte[] finalizeFrame(byte[] decoded, boolean withChecksum) {
        if (withChecksum) {
            int sum = 0;
            for (int i = 0; i < 18; i++) {
                sum += (decoded[i] & 0xFF);
            }
            decoded[18] = (byte) ((~sum) & 0xFF);
        }

        byte[] wire = new byte[FRAME_LENGTH];
        wire[0] = decoded[0];
        wire[1] = decoded[1];
        for (int i = 2; i <= 18; i++) {
            wire[i] = (byte) (decoded[i] ^ XOR_KEY);
        }
        wire[19] = FOOTER;
        return wire;
    }

    public static String bytesToHex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = HEX_DIGITS[v >>> 4];
            out[i * 2 + 1] = HEX_DIGITS[v & 0x0F];
        }
        return new String(out);
    }
}
