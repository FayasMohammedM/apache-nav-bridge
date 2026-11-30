package com.apache.navbridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.manual.ManualChunk;
import com.apache.navbridge.manual.ManualSearchEngine;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bike Care & Offline Owner's Manual screen:
 * - KM-based Periodic Maintenance Tracker (from official 2025 Apache RTR 160 2V manual)
 * - Quick-reference specifications
 * - 100% offline BM25 search across all 126 manual pages
 */
public class MaintenanceActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "apache_nav_prefs";
    private static final String KEY_ODO_KM = "odo_km";

    private static final class ServiceItem {
        final String key;
        final String title;
        final int intervalKm;

        ServiceItem(String key, String title, int intervalKm) {
            this.key = key;
            this.title = title;
            this.intervalKm = intervalKm;
        }
    }

    private static final ServiceItem[] SERVICE_ITEMS = new ServiceItem[]{
            new ServiceItem("chain_lube", "Drive Chain Clean & Lube", 500),
            new ServiceItem("oil_inspect", "Engine Oil Inspect & Tappet Check", 3000),
            new ServiceItem("oil_replace", "Engine Oil (10W30) & Filter Replace", 6000),
            new ServiceItem("spark_air", "Spark Plug & Air Filter Replace", 12000),
            new ServiceItem("clutch_hose", "Clutch Plates & Breather Hose Check", 21000)
    };

    private static final String[] QUICK_QUERIES = new String[]{
            "Tyre pressure", "Chain lube", "Trip F", "Ride mode", "Fuse", "Battery"
    };

    private SharedPreferences prefs;
    private EditText edtOdoKm;
    private LinearLayout serviceListContainer;

    private View panelService;
    private View panelManual;
    private EditText edtManualQuery;
    private TextView txtManualStatus;
    private LinearLayout manualResultsContainer;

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
        panelManual = findViewById(R.id.panelManual);
        edtOdoKm = findViewById(R.id.edtOdoKm);
        serviceListContainer = findViewById(R.id.serviceListContainer);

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
            Toast.makeText(this, "Odometer updated: " + odo + " km", Toast.LENGTH_SHORT).show();
        });

        MaterialButtonToggleGroup tabGroup = findViewById(R.id.maintTabGroup);
        tabGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            boolean showService = (checkedId == R.id.btnTabService);
            panelService.setVisibility(showService ? View.VISIBLE : View.GONE);
            panelManual.setVisibility(showService ? View.GONE : View.VISIBLE);
        });

        setupQuickChips();
        findViewById(R.id.btnManualSearch).setOnClickListener(v -> runSearch(edtManualQuery.getText().toString()));
        edtManualQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch(edtManualQuery.getText().toString());
                return true;
            }
            return false;
        });

        renderServiceList();
        loadManualIndexAsync();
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

    private void renderServiceList() {
        serviceListContainer.removeAllViews();
        int currentOdo = prefs.getInt(KEY_ODO_KM, 0);
        int pad = dp(10);

        for (ServiceItem item : SERVICE_ITEMS) {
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
            titleView.setText(item.title + " (" + item.intervalKm + " km)");
            titleView.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            titleView.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView statusView = new TextView(this);
            if (remaining <= 0) {
                statusView.setText("OVERDUE by " + Math.abs(remaining) + " km (Due @ " + nextDue + " km)");
                statusView.setTextColor(ContextCompat.getColor(this, R.color.accent_red));
            } else if (remaining <= 200) {
                statusView.setText("Due soon: " + remaining + " km left (Due @ " + nextDue + " km)");
                statusView.setTextColor(ContextCompat.getColor(this, R.color.accent_amber));
            } else {
                statusView.setText(remaining + " km left (Due @ " + nextDue + " km)");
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
                renderServiceList();
                Toast.makeText(this, item.title + " marked done at " + odo + " km", Toast.LENGTH_SHORT).show();
            });

            row.addView(textCol);
            row.addView(doneBtn);
            serviceListContainer.addView(row);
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

    private void loadManualIndexAsync() {
        executor.execute(() -> {
            try (InputStream is = getAssets().open("manual_chunks.json")) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                JSONArray arr = new JSONArray(bos.toString(StandardCharsets.UTF_8.name()));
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
            header.setText("Page " + r.page + " · " + r.section + "   ▼");
            header.setTextColor(ContextCompat.getColor(this, R.color.accent_red));
            header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            header.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView body = new TextView(this);
            body.setText(r.snippet);
            body.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            body.setPadding(0, dp(4), 0, 0);

            final boolean[] expanded = new boolean[]{false};
            card.setOnClickListener(v -> {
                expanded[0] = !expanded[0];
                body.setText(expanded[0] ? r.fullText : r.snippet);
                header.setText("Page " + r.page + " · " + r.section + (expanded[0] ? "   ▲" : "   ▼"));
            });

            card.addView(header);
            card.addView(body);
            manualResultsContainer.addView(card);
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
