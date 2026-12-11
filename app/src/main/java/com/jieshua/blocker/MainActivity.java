package com.jieshua.blocker;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements AppAdapter.Listener {

    private final List<AppEntry> all = new ArrayList<>();
    private final List<AppEntry> shown = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());

    private Prefs prefs;
    private ExecutorService io;
    private AppAdapter adapter;

    private View dot;
    private TextView tvStatus;
    private TextView tvStatusDesc;
    private TextView tvToday;
    private TextView tvLastBlock;
    private TextView btnEnable;
    private TextView chipAll;
    private TextView chipBlocked;
    private TextView tvEmpty;
    private EditText etSearch;
    private EditText etNick;
    private TextView btnSaveNick;
    private TextView tvNickHint;
    private Switch swFinder;
    private ListView list;

    private String homePkg = "";
    private boolean onlyBlocked;
    private boolean loaded;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        io = Executors.newSingleThreadExecutor();
        setContentView(R.layout.activity_main);

        dot = findViewById(R.id.dot);
        tvStatus = findViewById(R.id.tvStatus);
        tvStatusDesc = findViewById(R.id.tvStatusDesc);
        tvToday = findViewById(R.id.tvToday);
        tvLastBlock = findViewById(R.id.tvLastBlock);
        btnEnable = findViewById(R.id.btnEnable);
        chipAll = findViewById(R.id.chipAll);
        chipBlocked = findViewById(R.id.chipBlocked);
        tvEmpty = findViewById(R.id.tvEmpty);
        etSearch = findViewById(R.id.etSearch);
        etNick = findViewById(R.id.etNick);
        btnSaveNick = findViewById(R.id.btnSaveNick);
        tvNickHint = findViewById(R.id.tvNickHint);
        swFinder = findViewById(R.id.swFinder);
        list = findViewById(R.id.list);

        adapter = new AppAdapter(this, shown, prefs, this, io);
        list.setAdapter(adapter);

        findViewById(R.id.btnEnable).setOnClickListener(v -> openAccessibilitySettings());
        findViewById(R.id.btnBattery).setOnClickListener(v -> requestBatteryWhitelist());
        findViewById(R.id.btnHelp).setOnClickListener(v -> showHelp());
        tvLastBlock.setOnClickListener(v -> copyLastBlock());
        btnSaveNick.setOnClickListener(v -> saveNickname());
        applyNicknameLock();

        chipAll.setOnClickListener(v -> setFilter(false));
        chipBlocked.setOnClickListener(v -> setFilter(true));

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applyFilter();
            }
        });

        swFinder.setChecked(prefs.finderBlocked());
        swFinder.setOnCheckedChangeListener((buttonView, isChecked) -> prefs.setFinderBlocked(isChecked));

        resolveHome();
        loadApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        refreshLastBlock();
        if (loaded) {
            applyFilter();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    // ---------------- 状态 ----------------

    private void refreshStatus() {
        boolean on = serviceEnabled();
        tvStatus.setText(on ? R.string.status_on : R.string.status_off);
        tvStatusDesc.setText(on ? R.string.status_on_desc : R.string.status_off_desc);
        dot.setBackgroundResource(on ? R.drawable.dot_on : R.drawable.dot_off);
        btnEnable.setText(on ? R.string.btn_enabled : R.string.btn_enable);
        btnEnable.setBackgroundResource(on ? R.drawable.bg_pill : R.drawable.bg_pill_accent);
        btnEnable.setTextColor(on ? 0xFF9AA2AC : 0xFFFFFFFF);
        tvToday.setText(getString(R.string.count_fmt, prefs.todayCount()));
        swFinder.setChecked(prefs.finderBlocked());
    }

    private boolean serviceEnabled() {
        ComponentName cn = new ComponentName(this, BlockerService.class);
        try {
            String flat = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (flat != null) {
                String full = cn.flattenToString();
                String shortName = cn.flattenToShortString();
                for (String s : flat.split(":")) {
                    if (s.equalsIgnoreCase(full) || s.equalsIgnoreCase(shortName)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            AccessibilityManager am = (AccessibilityManager) getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                List<AccessibilityServiceInfo> enabled =
                        am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                for (AccessibilityServiceInfo info : enabled) {
                    String id = info.getId();
                    if (id != null && id.contains(getPackageName())) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
                Toast.makeText(this, "请手动进入：设置 → 辅助功能", Toast.LENGTH_LONG).show();
            }
        }
        Toast.makeText(this, "找到「戒刷 · 拦截服务」并打开", Toast.LENGTH_LONG).show();
    }

    private void requestBatteryWhitelist() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Toast.makeText(this, "已经在电池白名单里了", Toast.LENGTH_SHORT).show();
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Intent it = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(it);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.help_title)
                .setMessage(R.string.help_body)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------------- 作者昵称（一次性锁定） ----------------

    private void applyNicknameLock() {
        if (prefs.nicknameSet()) {
            etNick.setText(prefs.nickname());
            etNick.setEnabled(false);
            etNick.clearFocus();
            etNick.setHint("");
            etNick.setTextColor(0xFF6B727C);
            btnSaveNick.setVisibility(View.GONE);
            tvNickHint.setText(getString(R.string.nick_hint_locked, prefs.nickname()));
        } else {
            etNick.setEnabled(true);
            btnSaveNick.setVisibility(View.VISIBLE);
            tvNickHint.setText(R.string.nick_hint_new);
        }
    }

    private void saveNickname() {
        String nick = etNick.getText().toString().trim();
        if (nick.isEmpty()) {
            Toast.makeText(this, R.string.nick_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        prefs.setNickname(nick);
        try {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(etNick.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
        applyNicknameLock();
        Toast.makeText(this, R.string.nick_saved, Toast.LENGTH_LONG).show();
    }

    // ---------------- 探针 ----------------

    private void refreshLastBlock() {
        String pkg = prefs.lastBlockPkg();
        long at = prefs.lastBlockAt();
        if (pkg.isEmpty() || at == 0L) {
            tvLastBlock.setText(R.string.last_block_none);
            return;
        }
        String cls = prefs.lastBlockCls();
        if (cls.isEmpty()) {
            cls = "(没有取到类名)";
        }
        String time = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(at));
        tvLastBlock.setText(getString(R.string.last_block_fmt, time, labelOf(pkg), cls));
    }

    private void copyLastBlock() {
        String pkg = prefs.lastBlockPkg();
        if (pkg.isEmpty()) {
            Toast.makeText(this, R.string.last_block_hint, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                return;
            }
            String text = pkg + "\n" + prefs.lastBlockCls();
            cm.setPrimaryClip(ClipData.newPlainText("戒刷", text));
            Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    private String labelOf(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Throwable t) {
            return pkg;
        }
    }

    // ---------------- 列表 ----------------

    private void resolveHome() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                homePkg = ri.activityInfo.packageName;
            }
        } catch (Throwable ignored) {
        }
    }

    private void loadApps() {
        io.execute(() -> {
            final PackageManager pm = getPackageManager();
            final Map<String, AppEntry> map = new HashMap<>();
            try {
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> ris = pm.queryIntentActivities(i, 0);
                if (ris != null) {
                    for (ResolveInfo ri : ris) {
                        ActivityInfo ai = ri.activityInfo;
                        if (ai == null || ai.packageName == null) {
                            continue;
                        }
                        String p = ai.packageName;
                        if (p.equals(getPackageName()) || p.equals(homePkg) || map.containsKey(p)) {
                            continue;
                        }
                        CharSequence label;
                        try {
                            label = ri.loadLabel(pm);
                        } catch (Throwable t) {
                            label = p;
                        }
                        map.put(p, new AppEntry(p, String.valueOf(label)));
                    }
                }
            } catch (Throwable ignored) {
            }

            final List<AppEntry> loadedList = new ArrayList<>(map.values());
            final Collator collator = Collator.getInstance(Locale.CHINA);
            Collections.sort(loadedList, (a, b) -> collator.compare(a.label, b.label));

            main.post(() -> {
                all.clear();
                all.addAll(loadedList);
                loaded = true;
                applyFilter();
            });
        });
    }

    private void setFilter(boolean blockedOnly) {
        if (onlyBlocked == blockedOnly) {
            return;
        }
        onlyBlocked = blockedOnly;
        chipAll.setBackgroundResource(blockedOnly ? R.drawable.bg_pill : R.drawable.bg_pill_accent);
        chipBlocked.setBackgroundResource(blockedOnly ? R.drawable.bg_pill_accent : R.drawable.bg_pill);
        applyFilter();
    }

    private void applyFilter() {
        String q = etSearch.getText().toString().trim().toLowerCase(Locale.getDefault());
        shown.clear();
        int blockedCount = 0;
        for (AppEntry e : all) {
            boolean blocked = prefs.isBlocked(e.pkg);
            if (blocked) {
                blockedCount++;
            }
            if (onlyBlocked && !blocked) {
                continue;
            }
            if (!q.isEmpty()
                    && !e.label.toLowerCase(Locale.getDefault()).contains(q)
                    && !e.pkg.toLowerCase(Locale.US).contains(q)) {
                continue;
            }
            shown.add(e);
        }
        adapter.notifyDataSetChanged();

        chipBlocked.setText(getString(R.string.filter_blocked) + " " + blockedCount);
        tvToday.setText(getString(R.string.count_fmt, prefs.todayCount()));

        if (shown.isEmpty() && loaded) {
            tvEmpty.setVisibility(View.VISIBLE);
            tvEmpty.setText(q.isEmpty() ? R.string.empty_blocked : R.string.empty_search);
        } else {
            tvEmpty.setVisibility(View.GONE);
        }
    }

    @Override
    public void onToggle(AppEntry entry, boolean blocked) {
        prefs.setBlocked(entry.pkg, blocked);
        int count = 0;
        for (AppEntry e : all) {
            if (prefs.isBlocked(e.pkg)) {
                count++;
            }
        }
        chipBlocked.setText(getString(R.string.filter_blocked) + " " + count);
        if (onlyBlocked && !blocked) {
            applyFilter();
        }
        if (blocked && !serviceEnabled()) {
            Toast.makeText(this, R.string.need_service, Toast.LENGTH_SHORT).show();
        }
    }
}
