package com.apache.navbridge;

import com.apache.navbridge.manual.ManualChunk;
import com.apache.navbridge.manual.ManualSearchEngine;
import com.apache.navbridge.manual.FuelLogEntry;
import com.apache.navbridge.manual.FuelLogStore;
import com.apache.navbridge.manual.ServiceHistoryEntry;
import com.apache.navbridge.manual.ServiceHistoryStore;
import com.apache.navbridge.nav.MapsNotificationParser;
import com.apache.navbridge.nav.NavUpdate;
import com.apache.navbridge.protocol.ManeuverType;
import com.apache.navbridge.protocol.TvsPacketEncoder;
import com.apache.navbridge.protocol.TvsTelemetryDecoder;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class TvsPacketEncoderTest {

    @Test
    public void testClearNavMatchesCapture() {
        byte[] frame = TvsPacketEncoder.encodeClearNav();
        assertEquals("5A4EEBEBEBEBEBEBEBEBEBEBEBEBEBEBEBEBBCFF", TvsPacketEncoder.bytesToHex(frame));
    }

    @Test
    public void testRightTurn200mMatchesCapture() {
        byte[] frame = TvsPacketEncoder.encodeNavMetrics(200, 234, ManeuverType.RIGHT.getOpcode());
        assertEquals("5A4EEB23EBEBEBEB01E8EA14EBEBEAEBEBEB4AFF", TvsPacketEncoder.bytesToHex(frame));
    }

    @Test
    public void testTurnRightTextMatchesCapture() {
        byte[] frame = TvsPacketEncoder.encodeNavText("Turn right");
        assertEquals("5B4FBF9E9985CB99828C839FEBEBEBEBEBEB85FF", TvsPacketEncoder.bytesToHex(frame));
    }

    @Test
    public void testClockHeartbeatMatchesCapture() {
        // 23:09:57 IST, 2026-11-29, 4 bars, statusFlags=0x41
        byte[] frame = TvsPacketEncoder.encodeClockHeartbeat(11, 9, 57, true, 4, 29, 11, 26, 0x41);
        assertEquals("5B4AAA93EBEBE0E2D2EADBEFF6E0F1EBEBEBEBFF", TvsPacketEncoder.bytesToHex(frame));
    }

    @Test
    public void testSecondarySyncMatchesCapture() {
        byte[] frame = TvsPacketEncoder.encodeSecondarySync();
        assertEquals("5AF1EEEEEBE9EBEBEBF6E101EBEAEBEBEBEBEBFF", TvsPacketEncoder.bytesToHex(frame));
    }

    @Test
    public void testMapsNotificationParser() {
        NavUpdate update = MapsNotificationParser.parse(
                "200 m",
                "Turn right onto MG Road",
                "1 min · 234 m · 11:12 PM",
                ""
        );
        assertNotNull(update);
        assertEquals(200, update.distanceMeters);
        assertEquals(1, update.etaMinutes);
        assertEquals(234, update.totalRemainingMeters);
        assertEquals(ManeuverType.RIGHT, update.maneuver);
        assertEquals("Turn right", update.instruction);
    }

    @Test
    public void testLongRouteAndFallbackManeuver() {
        NavUpdate update = MapsNotificationParser.parse(
                "350 m",
                "MG Road",
                "1 hr 5 min · 12.3 km · 12:15 PM",
                "",
                ManeuverType.LEFT
        );
        assertNotNull(update);
        assertEquals(350, update.distanceMeters);
        assertEquals(65, update.etaMinutes);
        assertEquals(12300, update.totalRemainingMeters);
        assertEquals(ManeuverType.LEFT, update.maneuver);

        byte[] frame = TvsPacketEncoder.encodeNavMetrics(
                update.distanceMeters, update.etaMinutes, update.totalRemainingMeters,
                update.maneuver.getOpcode(), 0x01
        );
        // Verify XOR'd bytes[4..8]: eta=0x0041 (65), leftM=0x00300C (12300)
        assertEquals((byte) (0x00 ^ 0xEB), frame[4]);
        assertEquals((byte) (0x41 ^ 0xEB), frame[5]);
        assertEquals((byte) (0x00 ^ 0xEB), frame[6]);
        assertEquals((byte) (0x30 ^ 0xEB), frame[7]);
        assertEquals((byte) (0x0C ^ 0xEB), frame[8]);
        assertEquals((byte) (0x00 ^ 0xEB), frame[9]); // LEFT = 0x00
    }

    @Test
    public void testTelemetryDecoderFromCapturedFrame() {
        // Decoded 0x18 frame from bt_hci_20261129_230837_d.cfa:
        // 5a 18 00 00 00 00 00 22 50 00 f3 7d 00 00 00 00 00 00 ab ff
        byte[] decoded = new byte[] {
                0x5A, 0x18, 0x00, 0x00, 0x00, 0x00, 0x00, 0x22,
                0x50, 0x00, (byte) 0xF3, 0x7D, 0x00, 0x00, 0x00, 0x00,
                0x00, 0x00, (byte) 0xAB, (byte) 0xFF
        };
        byte[] wire = decoded.clone();
        for (int i = 2; i <= 18; i++) {
            wire[i] = (byte) (wire[i] ^ TvsPacketEncoder.XOR_KEY);
        }
        TvsTelemetryDecoder.TelemetrySnapshot snap = new TvsTelemetryDecoder.TelemetrySnapshot();
        org.junit.Assert.assertTrue(TvsTelemetryDecoder.decodeInto(wire, snap));
        assertEquals(40, snap.engineTempC);
        assertEquals(12.5, snap.batteryVolts, 0.01);
    }

    @Test
    public void testManualSearchEngineBm25AndSynonyms() {
        List<ManualChunk> chunks = Arrays.asList(
                new ManualChunk(44, "KNOW YOUR TVS APACHE", "Urban mode max speed is 97 km/h and Sport mode is 107 km/h."),
                new ManualChunk(121, "TECHNICAL SPECIFICATIONS", "Front tyre pressure 25 psi, Rear tyre pressure Solo 28 psi, Dual 32 psi."),
                new ManualChunk(99, "MAINTENANCE", "Clean and lubricate the drive chain every 500 km using TRU SPRAY.")
        );
        ManualSearchEngine engine = new ManualSearchEngine(chunks);
        List<ManualSearchEngine.SearchResult> res = engine.search("tire pressure", 3);
        org.junit.Assert.assertFalse(res.isEmpty());
        assertEquals(121, res.get(0).page);
    }

    @Test
    public void testNonNavZeroDistanceNotificationIgnored() {
        NavUpdate ignored = MapsNotificationParser.parse("Searching for GPS", "Google Maps", "", "");
        org.junit.Assert.assertNull(ignored);
    }

    @Test
    public void testCallerAndSmsAlerts() {
        byte[] call = TvsPacketEncoder.encodeCallerAlert("SUNIL");
        assertEquals(20, call.length);
        assertEquals((byte) 0x5B, call[0]);
        assertEquals((byte) 0x43, call[1]);
        assertEquals((byte) ('S' ^ 0xEB), call[2]);
        assertEquals((byte) 0xFF, call[19]);

        byte[] sms = TvsPacketEncoder.encodeSmsAlert("SMS FROM AKASH");
        assertEquals(20, sms.length);
        assertEquals((byte) 0x5B, sms[0]);
        assertEquals((byte) 0x53, sms[1]);
        assertEquals((byte) ('S' ^ 0xEB), sms[2]);
        assertEquals((byte) 0xFF, sms[19]);
    }

    @Test
    public void testClusterSafeDistanceClampsUnder100m() {
        assertEquals(0, TvsPacketEncoder.clusterSafeDistance(0));
        assertEquals(100, TvsPacketEncoder.clusterSafeDistance(30));
        assertEquals(100, TvsPacketEncoder.clusterSafeDistance(45));
        assertEquals(100, TvsPacketEncoder.clusterSafeDistance(100));
        assertEquals(200, TvsPacketEncoder.clusterSafeDistance(200));
    }

    @Test
    public void testSanitizeAndNowPrefix() {
        assertEquals("MG Road NH-44", TvsPacketEncoder.sanitizeForCluster("MG Róad, NH-44 🚗"));
        assertEquals(45, TvsPacketEncoder.stepDisplayDistance(48));
        assertEquals(18, TvsPacketEncoder.stepDisplayDistance(18));
        assertEquals("45m Turn right", TvsPacketEncoder.formatClusterNavText("Turn right", 48));
        assertEquals("18m Turn right", TvsPacketEncoder.formatClusterNavText("Turn right", 18));
        assertEquals("NOW: Turn right", TvsPacketEncoder.formatClusterNavText("Turn right", 75));
        assertEquals("Turn right", TvsPacketEncoder.formatClusterNavText("Turn right", 200));
    }

    @Test
    public void testServiceHistoryStoreRoundTrip() {
        List<ServiceHistoryEntry> entries = Arrays.asList(
                new ServiceHistoryEntry("1", "2026-12-06", 2550, "2nd Free Service", "Oil top-up\nChain lube", 650, "TVS Main Dealer", "Smooth"),
                new ServiceHistoryEntry("2", "2026-11-01", 650, "1st Free Service", "TRU4 10W30 + Filter", 820, "TVS Service", "")
        );
        String encoded = ServiceHistoryStore.serialize(entries);
        List<ServiceHistoryEntry> decoded = ServiceHistoryStore.deserialize(encoded);
        assertEquals(2, decoded.size());
        assertEquals(2550, decoded.get(0).odoKm);
        assertEquals("Oil top-up\nChain lube", decoded.get(0).workDone);
        assertEquals(1470, ServiceHistoryStore.totalCost(decoded));
    }

    @Test
    public void testOdometerDecodedFromCaptured0x10Frame() {
        // Decoded 0x10 frame from bt_hci_20261129_230837_d.cfa:
        // 5a 10 00 02 f9 d5 04 00 00 74 00 00 63 00 01 11 00 00 d8 ff
        byte[] decoded = new byte[] {
                0x5A, 0x10, 0x00, 0x02, (byte) 0xF9, (byte) 0xD5, 0x04, 0x00,
                0x00, 0x74, 0x00, 0x00, 0x63, 0x00, 0x01, 0x11,
                0x00, 0x00, (byte) 0xD8, (byte) 0xFF
        };
        byte[] wire = decoded.clone();
        for (int i = 2; i <= 18; i++) {
            wire[i] = (byte) (wire[i] ^ TvsPacketEncoder.XOR_KEY);
        }
        TvsTelemetryDecoder.TelemetrySnapshot snap = new TvsTelemetryDecoder.TelemetrySnapshot();
        org.junit.Assert.assertTrue(TvsTelemetryDecoder.decodeInto(wire, snap));
        assertEquals(19502.9, snap.odoKm, 0.05);
        assertEquals(4, snap.fuelBars);
    }

    @Test
    public void testFuelLogStoreMileageCalculation() {
        List<FuelLogEntry> logs = Arrays.asList(
                new FuelLogEntry("1", "2026-12-01", 19000.0, 6.0, 600.0, 0.0),
                new FuelLogEntry("2", "2026-12-10", 19225.0, 5.0, 500.0, 0.0),
                new FuelLogEntry("3", "2026-12-20", 19450.0, 4.5, 450.0, 0.0)
        );
        String raw = FuelLogStore.serialize(logs);
        List<FuelLogEntry> decoded = FuelLogStore.deserialize(raw);
        assertEquals(3, decoded.size());
        // Sorted newest ODO first: 19450.0 -> (225 / 4.5) = 50.0 km/L
        assertEquals(50.0, FuelLogStore.lastMileageKmpl(decoded), 0.01);
        // Weighted avg: (225 + 225) / (5.0 + 4.5) = 450 / 9.5 = 47.368 km/L
        assertEquals(47.37, FuelLogStore.averageMileageKmpl(decoded), 0.05);
    }

    @Test
    public void testEcoZoneEvaluation() {
        assertEquals("--", TvsTelemetryDecoder.evaluateEcoZone(1200, 0, 0));
        assertEquals("ECO", TvsTelemetryDecoder.evaluateEcoZone(4200, 5, 55));
        assertEquals("LUG", TvsTelemetryDecoder.evaluateEcoZone(2000, 4, 25));
        assertEquals("HIGH", TvsTelemetryDecoder.evaluateEcoZone(7200, 3, 60));
    }
}
