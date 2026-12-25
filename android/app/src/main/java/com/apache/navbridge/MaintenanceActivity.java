package com.apache.navbridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.manual.FuelLogEntry;
import com.apache.navbridge.manual.FuelLogStore;
import com.apache.navbridge.manual.ManualChunk;
import com.apache.navbridge.manual.ManualSearchEngine;
import com.apache.navbridge.manual.ServiceHistoryEntry;
import com.apache.navbridge.manual.ServiceHistoryStore;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bike Care & Offline Owner's Manual screen:
 * - Exact Periodic Maintenance Schedule & Lubricants loaded from assets/maintenance_schedule.json (PDF p.80-84)
 * - KM-based interval trackers with Done reset
 * - 100% offline BM25 search across all 123 manual pages with expandable full-page text
 */
public class MaintenanceActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "apache_nav_prefs";
    private static final String KEY_ODO_KM = "odo_km";
    private static final String KEY_SERVICE_HISTORY = "service_history_v1";
    private static final String KEY_FUEL_LOG = "fuel_log_v1";

    private static final String[] SERVICE_TYPES = new String[]{
            "1st Free Service (500-750 km)",
            "2nd Free Service (2,500-3,000 km)",
            "3rd Free Service (5,000-6,000 km)",
            "4th Free Service (8,500-9,000 km)",
            "5th Free Service (11,500-12,000 km)",
            "Paid Service (3,000 km)",
            "Paid Service (6,000 km)",
            "Drive Chain Clean & Lube",
            "Oil & Filter Change",
            "Custom / Repair"
    };

    private static final class TrackerItem {
        final String key;
        final String title;
        final int intervalKm;
        final String action;

        TrackerItem(String key, String title, int intervalKm, String action) {
            this.key = key;
            this.title = title;
            this.intervalKm = intervalKm;
            this.action = action;
        }
    }

    private static final class ScheduleRow {
        final String item;
        final String s1, s2, s3, s4, s5, e3k, e6k;
        final String remarks;

        ScheduleRow(String item, String s1, String s2, String s3, String s4, String s5,
                    String e3k, String e6k, String remarks) {
            this.item = item;
            this.s1 = s1;
            this.s2 = s2;
            this.s3 = s3;
            this.s4 = s4;
            this.s5 = s5;
            this.e3k = e3k;
            this.e6k = e6k;
            this.remarks = remarks;
        }

        String actionForStage(int stageIndex) {
            switch (stageIndex) {
                case 1: return s1;
                case 2: return s2;
                case 3: return s3;
                case 4: return s4;
                case 5: return s5;
                case 6: return e3k;
                default: return e6k;
            }
        }
    }

    private static final class LubricantRow {
        final String app;
        final String qty;
        final String brand;

        LubricantRow(String app, String qty, String brand) {
            this.app = app;
            this.qty = qty;
            this.brand = brand;
        }
    }

    private static final String[] QUICK_QUERIES = new String[]{
            "Tyre pressure", "Chain lube", "Trip F", "Ride mode", "Fuse", "Battery"
    };

    private SharedPreferences prefs;
    private EditText edtOdoKm;
    private LinearLayout serviceListContainer;
    private TextView txtStageHeader;
    private LinearLayout stageChecklistContainer;
    private MaterialButton btnToggleFullSchedule;
    private LinearLayout lubricantsContainer;

    private View panelService;
    private View panelHistory;
    private View panelFuel;
    private View panelManual;
    private TextView txtHistorySummary;
    private LinearLayout historyListContainer;
    private TextView txtFuelSummary;
    private LinearLayout fuelListContainer;
    private EditText edtManualQuery;
    private TextView txtManualStatus;
    private LinearLayout manualResultsContainer;

    private final List<TrackerItem> trackers = new ArrayList<>();
    private final List<ScheduleRow> scheduleRows = new ArrayList<>();
    private final List<LubricantRow> lubricantRows = new ArrayList<>();
    private boolean showAllSchedule = false;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile ManualSearchEngine searchEngine;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_maintenance);

        prefs = getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        findViewById(R.id.btnMaintBack).setOnClickListener(v -> finish());

        panelService = findViewById(R.id.panelService);
        panelHistory = findViewById(R.id.panelHistory);
        panelFuel = findViewById(R.id.panelFuel);
        panelManual = findViewById(R.id.panelManual);
        txtHistorySummary = findViewById(R.id.txtHistorySummary);
        historyListContainer = findViewById(R.id.historyListContainer);
        txtFuelSummary = findViewById(R.id.txtFuelSummary);
        fuelListContainer = findViewById(R.id.fuelListContainer);
        edtOdoKm = findViewById(R.id.edtOdoKm);
        serviceListContainer = findViewById(R.id.serviceListContainer);
        txtStageHeader = findViewById(R.id.txtStageHeader);
        stageChecklistContainer = findViewById(R.id.stageChecklistContainer);
        btnToggleFullSchedule = findViewById(R.id.btnToggleFullSchedule);
        lubricantsContainer = findViewById(R.id.lubricantsContainer);

        edtManualQuery = findViewById(R.id.edtManualQuery);
        txtManualStatus = findViewById(R.id.txtManualStatus);
        manualResultsContainer = findViewById(R.id.manualResultsContainer);

        int savedOdo = prefs.getInt(KEY_ODO_KM, 0);
        if (savedOdo > 0) {
            edtOdoKm.setText(String.valueOf(savedOdo));
        }

        findViewById(R.id.btnSaveOdo).setOnClickListener(v -> {
            int odo = parseOdoInput();
            prefs.edit().putInt(KEY_ODO_KM, odo).apply();
            renderServiceList();
            renderStageChecklist();
            Toast.makeText(this, "Odometer updated: " + odo + " km", Toast.LENGTH_SHORT).show();
        });

        btnToggleFullSchedule.setOnClickListener(v -> {
            showAllSchedule = !showAllSchedule;
            btnToggleFullSchedule.setText(showAllSchedule
                    ? "Show Active Stage Only   ▲"
                    : "Show All " + scheduleRows.size() + " Schedule Items   ▼");
            renderStageChecklist();
        });

        MaterialButtonToggleGroup tabGroup = findViewById(R.id.maintTabGroup);
        tabGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            panelService.setVisibility(checkedId == R.id.btnTabService ? View.VISIBLE : View.GONE);
            panelHistory.setVisibility(checkedId == R.id.btnTabHistory ? View.VISIBLE : View.GONE);
            panelFuel.setVisibility(checkedId == R.id.btnTabFuel ? View.VISIBLE : View.GONE);
            panelManual.setVisibility(checkedId == R.id.btnTabManual ? View.VISIBLE : View.GONE);
        });

        findViewById(R.id.btnAddServiceRecord).setOnClickListener(v -> showAddServiceDialog());
        renderServiceHistory();

        findViewById(R.id.btnAddFuelLog).setOnClickListener(v -> showAddFuelDialog());
        renderFuelLogs();

        setupQuickChips();
        findViewById(R.id.btnManualSearch).setOnClickListener(v -> runSearch(edtManualQuery.getText().toString()));
        edtManualQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch(edtManualQuery.getText().toString());
                return true;
            }
            return false;
        });

        loadAssetsAsync();
    }

    private int parseOdoInput() {
        String raw = edtOdoKm.getText().toString().trim();
        if (raw.isEmpty()) return 0;
        try {
            return Math.max(0, Integer.parseInt(raw));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void loadAssetsAsync() {
        executor.execute(() -> {
            // 1. Load exact PDF maintenance schedule
            try {
                String schedJson = readAsset("maintenance_schedule.json");
                JSONObject root = new JSONObject(schedJson);

                JSONArray trArr = root.getJSONArray("trackers");
                List<TrackerItem> loadedTrackers = new ArrayList<>(trArr.length());
                for (int i = 0; i < trArr.length(); i++) {
                    JSONObject o = trArr.getJSONObject(i);
                    loadedTrackers.add(new TrackerItem(
                            o.getString("key"),
                            o.getString("title"),
                            o.getInt("intervalKm"),
                            o.getString("action")
                    ));
                }

                JSONArray scArr = root.getJSONArray("schedule");
                List<ScheduleRow> loadedSched = new ArrayList<>(scArr.length());
                for (int i = 0; i < scArr.length(); i++) {
                    JSONObject o = scArr.getJSONObject(i);
                    loadedSched.add(new ScheduleRow(
                            o.getString("item"),
                            o.getString("s1"),
                            o.getString("s2"),
                            o.getString("s3"),
                            o.getString("s4"),
                            o.getString("s5"),
                            o.getString("e3k"),
                            o.getString("e6k"),
                            o.optString("remarks", "")
                    ));
                }

                JSONArray lubArr = root.getJSONArray("lubricants");
                List<LubricantRow> loadedLubs = new ArrayList<>(lubArr.length());
                for (int i = 0; i < lubArr.length(); i++) {
                    JSONObject o = lubArr.getJSONObject(i);
                    loadedLubs.add(new LubricantRow(
                            o.getString("app"),
                            o.getString("qty"),
                            o.getString("brand")
                    ));
                }

                mainHandler.post(() -> {
                    trackers.clear();
                    trackers.addAll(loadedTrackers);
                    scheduleRows.clear();
                    scheduleRows.addAll(loadedSched);
                    lubricantRows.clear();
                    lubricantRows.addAll(loadedLubs);
                    btnToggleFullSchedule.setText("Show All " + scheduleRows.size() + " Schedule Items   ▼");
                    renderServiceList();
                    renderStageChecklist();
                    renderLubricants();
                });
            } catch (Exception e) {
                mainHandler.post(() -> txtStageHeader.setText("Schedule load error: " + e.getMessage()));
            }

            // 2. Load offline manual search index
            try {
                String manualJson = readAsset("manual_chunks.json");
                JSONArray arr = new JSONArray(manualJson);
                List<ManualChunk> chunks = new ArrayList<>(arr.length());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    chunks.add(new ManualChunk(
                            obj.getInt("page"),
                            obj.getString("section"),
                            obj.getString("text")
                    ));
                }
                searchEngine = new ManualSearchEngine(chunks);
                mainHandler.post(() -> txtManualStatus.setText("Indexed " + chunks.size() + " pages offline. Ready."));
            } catch (Exception e) {
                mainHandler.post(() -> txtManualStatus.setText("Failed to load manual index: " + e.getMessage()));
            }
        });
    }

    private String readAsset(String filename) throws Exception {
        try (InputStream is = getAssets().open(filename)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toString(StandardCharsets.UTF_8.name());
        }
    }

    private void renderServiceList() {
        serviceListContainer.removeAllViews();
        int currentOdo = prefs.getInt(KEY_ODO_KM, 0);
        int pad = dp(10);

        for (TrackerItem item : trackers) {
            int lastDone = prefs.getInt("last_done_" + item.key, 0);
            int nextDue = lastDone + item.intervalKm;
            int remaining = nextDue - currentOdo;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackgroundResource(R.drawable.bg_tile);
            row.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = dp(8);
            row.setLayoutParams(lp);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView titleView = new TextView(this);
            titleView.setText(item.title);
            titleView.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            titleView.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView statusView = new TextView(this);
            if (remaining <= 0) {
                statusView.setText("OVERDUE by " + Math.abs(remaining) + " km (Due @ " + nextDue + " km · " + item.action + ")");
                statusView.setTextColor(ContextCompat.getColor(this, R.color.accent_red));
            } else if (remaining <= 200) {
                statusView.setText("Due soon: " + remaining + " km left (Due @ " + nextDue + " km · " + item.action + ")");
                statusView.setTextColor(ContextCompat.getColor(this, R.color.accent_amber));
            } else {
                statusView.setText(remaining + " km left (Due @ " + nextDue + " km · " + item.action + ")");
                statusView.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
            }
            statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);

            textCol.addView(titleView);
            textCol.addView(statusView);

            MaterialButton doneBtn = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            doneBtn.setText("Done");
            doneBtn.setAllCaps(false);
            doneBtn.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            doneBtn.setOnClickListener(v -> {
                int odo = parseOdoInput();
                prefs.edit()
                        .putInt(KEY_ODO_KM, odo)
                        .putInt("last_done_" + item.key, odo)
                        .apply();
                appendHistoryEntry(new ServiceHistoryEntry(
                        String.valueOf(System.currentTimeMillis()),
                        todayStr(),
                        odo,
                        item.title,
                        "Action: " + item.action + " (Interval " + item.intervalKm + " km)",
                        0,
                        "",
                        "Logged from interval tracker"
                ));
                renderServiceList();
                renderStageChecklist();
                Toast.makeText(this, item.title + " logged in History at " + odo + " km", Toast.LENGTH_SHORT).show();
            });

            row.addView(textCol);
            row.addView(doneBtn);
            serviceListContainer.addView(row);
        }
    }

    private int activeStageIndex(int odoKm) {
        if (odoKm <= 750) return 1;
        if (odoKm <= 3000) return 2;
        if (odoKm <= 6000) return 3;
        if (odoKm <= 9000) return 4;
        if (odoKm <= 12000) return 5;
        int mod6k = odoKm % 6000;
        return (mod6k > 0 && mod6k <= 3000) ? 6 : 7;
    }

    private String stageLabel(int stageIndex) {
        switch (stageIndex) {
            case 1: return "1st Free Service (500–750 km / 1 mo)";
            case 2: return "2nd Free Service (2,500–3,000 km / 3 mo)";
            case 3: return "3rd Free Service (5,000–6,000 km / 6 mo)";
            case 4: return "4th Free Service (8,500–9,000 km / 9 mo)";
            case 5: return "5th Free Service (11,500–12,000 km / 12 mo)";
            case 6: return "Paid Service (Every 3,000 km / 3 mo)";
            default: return "Paid Service (Every 6,000 km / 6 mo)";
        }
    }

    private void renderStageChecklist() {
        stageChecklistContainer.removeAllViews();
        int odo = prefs.getInt(KEY_ODO_KM, 0);
        int stage = activeStageIndex(odo);
        txtStageHeader.setText(showAllSchedule
                ? ("Complete Official Schedule (" + scheduleRows.size() + " items)")
                : stageLabel(stage));

        int pad = dp(8);
        for (ScheduleRow row : scheduleRows) {
            String action = row.actionForStage(stage);
            boolean hasAction = action != null && !action.equals("–") && !action.isEmpty();
            if (!showAllSchedule && !hasAction && row.remarks.isEmpty()) {
                continue;
            }

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackgroundResource(R.drawable.bg_tile);
            box.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = dp(6);
            box.setLayoutParams(lp);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);

            TextView nameView = new TextView(this);
            nameView.setText(row.item);
            nameView.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            nameView.setTypeface(null, android.graphics.Typeface.BOLD);
            nameView.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView actView = new TextView(this);
            actView.setText(hasAction ? action : "See note");
            actView.setTextColor(ContextCompat.getColor(
                    this,
                    (action.contains("R")) ? R.color.accent_red : R.color.accent_green
            ));
            actView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            actView.setTypeface(null, android.graphics.Typeface.BOLD);

            top.addView(nameView);
            top.addView(actView);
            box.addView(top);

            if (!row.remarks.isEmpty()) {
                TextView remView = new TextView(this);
                remView.setText(row.remarks);
                remView.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
                remView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                box.addView(remView);
            }
            stageChecklistContainer.addView(box);
        }
    }

    private void renderLubricants() {
        lubricantsContainer.removeAllViews();
        for (LubricantRow lub : lubricantRows) {
            TextView tv = new TextView(this);
            tv.setText("• " + lub.app + ": " + lub.brand + " (" + lub.qty + ")");
            tv.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setPadding(0, dp(2), 0, dp(4));
            lubricantsContainer.addView(tv);
        }
    }

    private void setupQuickChips() {
        LinearLayout row = findViewById(R.id.quickChipsRow);
        for (String q : QUICK_QUERIES) {
            MaterialButton chip = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            chip.setText(q);
            chip.setAllCaps(false);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(38)
            );
            lp.rightMargin = dp(6);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                edtManualQuery.setText(q);
                runSearch(q);
            });
            row.addView(chip);
        }
    }

    private void runSearch(String query) {
        manualResultsContainer.removeAllViews();
        if (searchEngine == null) {
            txtManualStatus.setText("Still indexing manual, try again in a second...");
            return;
        }
        String q = query != null ? query.trim() : "";
        if (q.isEmpty()) {
            txtManualStatus.setText("Enter a keyword or tap a topic above.");
            return;
        }
        List<ManualSearchEngine.SearchResult> results = searchEngine.search(q, 5);
        List<String> highlightTerms = ManualSearchEngine.getHighlightTerms(q);
        txtManualStatus.setText("Found " + results.size() + " matching manual sections for \"" + q + "\":");

        int pad = dp(12);
        for (ManualSearchEngine.SearchResult r : results) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);
            card.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = dp(10);
            card.setLayoutParams(lp);

            TextView header = new TextView(this);
            header.setText("Manual p." + r.page + " · " + r.section + "   ▼");
            header.setTextColor(ContextCompat.getColor(this, R.color.accent_red));
            header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            header.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView body = new TextView(this);
            body.setText(highlightText(r.snippet, highlightTerms));
            body.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            body.setPadding(0, dp(4), 0, 0);

            final boolean[] expanded = new boolean[]{false};
            card.setOnClickListener(v -> {
                expanded[0] = !expanded[0];
                body.setText(highlightText(expanded[0] ? r.fullText : r.snippet, highlightTerms));
                header.setText("Manual p." + r.page + " · " + r.section + (expanded[0] ? "   ▲" : "   ▼"));
            });

            card.addView(header);
            card.addView(body);
            manualResultsContainer.addView(card);
        }
    }

    private CharSequence highlightText(String text, List<String> terms) {
        if (text == null || text.isEmpty() || terms == null || terms.isEmpty()) {
            return text;
        }
        SpannableStringBuilder ssb = new SpannableStringBuilder(text);
        String lower = text.toLowerCase(java.util.Locale.US);
        int bgColor = ContextCompat.getColor(this, R.color.accent_red);
        int fgColor = android.graphics.Color.WHITE;

        for (String term : terms) {
            if (term.isEmpty()) continue;
            int idx = 0;
            while ((idx = lower.indexOf(term, idx)) >= 0) {
                int end = idx + term.length();
                ssb.setSpan(new BackgroundColorSpan(bgColor), idx, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new ForegroundColorSpan(fgColor), idx, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), idx, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                idx = end;
            }
        }
        return ssb;
    }

    private String todayStr() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private List<ServiceHistoryEntry> loadHistory() {
        return ServiceHistoryStore.deserialize(prefs.getString(KEY_SERVICE_HISTORY, ""));
    }

    private void saveHistory(List<ServiceHistoryEntry> entries) {
        prefs.edit().putString(KEY_SERVICE_HISTORY, ServiceHistoryStore.serialize(entries)).apply();
    }

    private List<FuelLogEntry> loadFuelLogs() {
        return FuelLogStore.deserialize(prefs.getString(KEY_FUEL_LOG, ""));
    }

    private void saveFuelLogs(List<FuelLogEntry> entries) {
        FuelLogStore.recalculateMileages(entries);
        prefs.edit().putString(KEY_FUEL_LOG, FuelLogStore.serialize(entries)).apply();
    }

    private void renderFuelLogs() {
        fuelListContainer.removeAllViews();
        List<FuelLogEntry> entries = loadFuelLogs();
        double avgKmpl = FuelLogStore.averageMileageKmpl(entries);
        double lastKmpl = FuelLogStore.lastMileageKmpl(entries);
        double costPerKm = FuelLogStore.averageCostPerKm(entries);

        if (entries.isEmpty()) {
            txtFuelSummary.setText("No fuel-ups yet · Live ODO auto-fills when you log");
        } else if (avgKmpl <= 0.0) {
            txtFuelSummary.setText(entries.size() + " fill-up logged · Log 1 more to calculate km/L");
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format(Locale.US, "Avg: %.1f km/L · Last: %.1f km/L", avgKmpl, lastKmpl));
            if (costPerKm > 0.0) {
                sb.append(String.format(Locale.US, " · ₹%.2f/km", costPerKm));
            }
            txtFuelSummary.setText(sb.toString());
        }

        int pad = dp(12);
        for (FuelLogEntry e : entries) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);
            card.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = dp(10);
            card.setLayoutParams(lp);

            TextView title = new TextView(this);
            String kmplTag = e.mileageKmpl > 0.0
                    ? String.format(Locale.US, " · %.1f km/L", e.mileageKmpl)
                    : " · Baseline";
            title.setText(String.format(Locale.US, "%s · %.1f km%s", e.date, e.odoKm, kmplTag));
            title.setTextColor(ContextCompat.getColor(this,
                    e.mileageKmpl > 0.0 ? R.color.accent_green : R.color.text_primary));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            title.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView sub = new TextView(this);
            String costStr = e.costInr > 0.0 ? String.format(Locale.US, " · ₹%.0f", e.costInr) : "";
            sub.setText(String.format(Locale.US, "%.2f L filled%s", e.liters, costStr));
            sub.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            sub.setPadding(0, dp(3), 0, 0);

            card.addView(title);
            card.addView(sub);
            card.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                        .setTitle("Delete Fuel-Up?")
                        .setMessage(String.format(Locale.US, "Remove %.2f L at %.1f km?", e.liters, e.odoKm))
                        .setPositiveButton("Delete", (d, w) -> {
                            List<FuelLogEntry> cur = loadFuelLogs();
                            cur.removeIf(item -> item.id.equals(e.id));
                            saveFuelLogs(cur);
                            renderFuelLogs();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                return true;
            });
            fuelListContainer.addView(card);
        }
    }

    private void showAddFuelDialog() {
        int pad = dp(16);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, dp(8), pad, 0);

        EditText edtOdo = new EditText(this);
        edtOdo.setHint("Odometer (km)");
        edtOdo.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        float parkedOdo = prefs.getFloat("parked_odo_km", 0f);
        int savedOdo = prefs.getInt(KEY_ODO_KM, 0);
        double defaultOdo = parkedOdo > savedOdo ? parkedOdo : savedOdo;
        if (defaultOdo > 0) {
            edtOdo.setText(String.format(Locale.US, "%.1f", defaultOdo));
        }

        EditText edtLiters = new EditText(this);
        edtLiters.setHint("Fuel filled (Liters, e.g. 5.5)");
        edtLiters.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);

        EditText edtCost = new EditText(this);
        edtCost.setHint("Total cost (₹, optional)");
        edtCost.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);

        form.addView(edtOdo);
        form.addView(edtLiters);
        form.addView(edtCost);

        new AlertDialog.Builder(this)
                .setTitle("Log Fuel-Up")
                .setView(form)
                .setPositiveButton("Save", (dialog, which) -> {
                    double odo = parseDoubleSafe(edtOdo.getText().toString());
                    double liters = parseDoubleSafe(edtLiters.getText().toString());
                    double cost = parseDoubleSafe(edtCost.getText().toString());
                    if (odo <= 0 || liters <= 0) {
                        Toast.makeText(this, "Enter valid ODO and Liters", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    List<FuelLogEntry> cur = loadFuelLogs();
                    cur.add(new FuelLogEntry(
                            String.valueOf(System.currentTimeMillis()),
                            todayStr(),
                            odo,
                            liters,
                            cost,
                            0.0
                    ));
                    saveFuelLogs(cur);
                    renderFuelLogs();
                    Toast.makeText(this, "Fuel-up logged", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static double parseDoubleSafe(String raw) {
        try {
            return Double.parseDouble(raw.trim());
        } catch (Exception e) {
            return 0.0;
        }
    }

    private void appendHistoryEntry(ServiceHistoryEntry entry) {
        List<ServiceHistoryEntry> list = loadHistory();
        list.add(0, entry); // newest first
        saveHistory(list);
        renderServiceHistory();
    }

    private void showAddServiceDialog() {
        ScrollView sv = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        form.setPadding(pad, pad, pad, pad);
        sv.addView(form);

        Spinner spType = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SERVICE_TYPES);
        spType.setAdapter(adapter);
        form.addView(spType);

        EditText edtDate = makeDialogField("Date (YYYY-MM-DD)", todayStr(), android.text.InputType.TYPE_CLASS_TEXT);
        int currentOdo = parseOdoInput();
        EditText edtOdo = makeDialogField("Odometer (km)", currentOdo > 0 ? String.valueOf(currentOdo) : "", android.text.InputType.TYPE_CLASS_NUMBER);
        EditText edtWork = makeDialogField("Work Done / Parts Changed", "", android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        EditText edtCenter = makeDialogField("Service Center / Workshop (optional)", "", android.text.InputType.TYPE_CLASS_TEXT);
        EditText edtCost = makeDialogField("Total Cost in INR (optional)", "", android.text.InputType.TYPE_CLASS_NUMBER);
        EditText edtNotes = makeDialogField("Notes (optional)", "", android.text.InputType.TYPE_CLASS_TEXT);

        form.addView(edtDate);
        form.addView(edtOdo);
        form.addView(edtWork);
        form.addView(edtCenter);
        form.addView(edtCost);
        form.addView(edtNotes);

        new AlertDialog.Builder(this)
                .setTitle("Add Service Record")
                .setView(sv)
                .setPositiveButton("Save", (dialog, which) -> {
                    String date = edtDate.getText().toString().trim();
                    if (date.isEmpty()) date = todayStr();
                    int odo = safeParseInt(edtOdo.getText().toString(), currentOdo);
                    int cost = safeParseInt(edtCost.getText().toString(), 0);
                    String type = spType.getSelectedItem() != null ? spType.getSelectedItem().toString() : "Custom";
                    String work = edtWork.getText().toString().trim();
                    if (work.isEmpty()) work = type;
                    String center = edtCenter.getText().toString().trim();
                    String notes = edtNotes.getText().toString().trim();

                    appendHistoryEntry(new ServiceHistoryEntry(
                            String.valueOf(System.currentTimeMillis()),
                            date, odo, type, work, cost, center, notes
                    ));
                    if (odo > currentOdo) {
                        prefs.edit().putInt(KEY_ODO_KM, odo).apply();
                        edtOdoKm.setText(String.valueOf(odo));
                        renderServiceList();
                        renderStageChecklist();
                    }
                    Toast.makeText(this, "Service record saved", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText makeDialogField(String hint, String initial, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        if (initial != null && !initial.isEmpty()) {
            et.setText(initial);
        }
        et.setInputType(inputType);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(8);
        et.setLayoutParams(lp);
        return et;
    }

    private int safeParseInt(String s, int fallback) {
        try {
            String t = s.trim();
            return t.isEmpty() ? fallback : Math.max(0, Integer.parseInt(t));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void renderServiceHistory() {
        List<ServiceHistoryEntry> entries = loadHistory();
        int totalCost = ServiceHistoryStore.totalCost(entries);
        txtHistorySummary.setText(entries.size() + " record(s) · Total spent ₹" + totalCost);
        historyListContainer.removeAllViews();

        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No service records yet. Tap \"+ Add Service Record\" above or tap \"Done\" on any maintenance item.");
            empty.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            historyListContainer.addView(empty);
            return;
        }

        int pad = dp(12);
        for (int i = 0; i < entries.size(); i++) {
            ServiceHistoryEntry e = entries.get(i);
            final int index = i;

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);
            card.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = dp(10);
            card.setLayoutParams(lp);

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);

            TextView title = new TextView(this);
            title.setText(e.serviceType);
            title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView costBadge = new TextView(this);
            costBadge.setText(e.costInr > 0 ? ("₹" + e.costInr) : (e.odoKm + " km"));
            costBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_red));
            costBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            costBadge.setTypeface(null, android.graphics.Typeface.BOLD);

            topRow.addView(title);
            topRow.addView(costBadge);
            card.addView(topRow);

            TextView meta = new TextView(this);
            StringBuilder metaText = new StringBuilder(e.date + " · " + e.odoKm + " km");
            if (!e.serviceCenter.isEmpty()) {
                metaText.append(" · ").append(e.serviceCenter);
            }
            meta.setText(metaText.toString());
            meta.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
            meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            meta.setPadding(0, dp(2), 0, dp(4));
            card.addView(meta);

            if (!e.workDone.isEmpty()) {
                TextView work = new TextView(this);
                work.setText("Work: " + e.workDone);
                work.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
                work.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                card.addView(work);
            }

            if (!e.notes.isEmpty()) {
                TextView notes = new TextView(this);
                notes.setText("Note: " + e.notes);
                notes.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
                notes.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                notes.setPadding(0, dp(2), 0, 0);
                card.addView(notes);
            }

            TextView deleteLink = new TextView(this);
            deleteLink.setText("Delete");
            deleteLink.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
            deleteLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            deleteLink.setPadding(0, dp(8), 0, 0);
            deleteLink.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Delete Record?")
                    .setMessage("Remove \"" + e.serviceType + "\" (" + e.date + ")?")
                    .setPositiveButton("Delete", (d, w) -> {
                        List<ServiceHistoryEntry> updated = loadHistory();
                        if (index >= 0 && index < updated.size()) {
                            updated.remove(index);
                            saveHistory(updated);
                            renderServiceHistory();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show());
            card.addView(deleteLink);

            historyListContainer.addView(card);
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
