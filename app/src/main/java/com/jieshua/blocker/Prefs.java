package com.jieshua.blocker;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 全部配置只有几项：黑名单包名集合、是否拦微信视频号、最近一次拦截的现场信息。
 * 拦截服务与界面同进程，改动通过 OnSharedPreferenceChangeListener 实时同步。
 */
public final class Prefs {

    static final String FILE = "jieshua";
    private static final String K_APPS = "blocked_apps";
    private static final String K_FINDER = "finder";
    private static final String K_DAY = "stat_day";
    private static final String K_COUNT = "stat_count";
    private static final String K_LAST_PKG = "last_pkg";
    private static final String K_LAST_CLS = "last_cls";
    private static final String K_LAST_AT = "last_at";
    private static final String K_NICK = "author_nick";
    private static final String K_NICK_SET = "author_nick_set";

    private final SharedPreferences sp;

    Prefs(Context c) {
        this.sp = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static SharedPreferences raw(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    Set<String> blockedApps() {
        return new HashSet<>(sp.getStringSet(K_APPS, Collections.<String>emptySet()));
    }

    boolean isBlocked(String pkg) {
        return sp.getStringSet(K_APPS, Collections.<String>emptySet()).contains(pkg);
    }

    void setBlocked(String pkg, boolean blocked) {
        Set<String> cur = blockedApps();
        boolean changed = blocked ? cur.add(pkg) : cur.remove(pkg);
        if (changed) {
            sp.edit().putStringSet(K_APPS, cur).apply();
        }
    }

    boolean finderBlocked() {
        return sp.getBoolean(K_FINDER, true);
    }

    void setFinderBlocked(boolean blocked) {
        sp.edit().putBoolean(K_FINDER, blocked).apply();
    }

    int todayCount() {
        if (!today().equals(sp.getString(K_DAY, ""))) {
            return 0;
        }
        return sp.getInt(K_COUNT, 0);
    }

    /** 记录一次拦截，同时留下现场（包名 + 页面类名 + 时间），方便用户回读给我们补白名单 */
    void recordBlock(String pkg, String cls) {
        String day = today();
        int n = day.equals(sp.getString(K_DAY, "")) ? sp.getInt(K_COUNT, 0) : 0;
        sp.edit()
                .putString(K_DAY, day)
                .putInt(K_COUNT, n + 1)
                .putString(K_LAST_PKG, pkg == null ? "" : pkg)
                .putString(K_LAST_CLS, cls == null ? "" : cls)
                .putLong(K_LAST_AT, System.currentTimeMillis())
                .apply();
    }

    String lastBlockPkg() {
        return sp.getString(K_LAST_PKG, "");
    }

    String lastBlockCls() {
        return sp.getString(K_LAST_CLS, "");
    }

    long lastBlockAt() {
        return sp.getLong(K_LAST_AT, 0L);
    }

    /**
     * 自己的视频号作者昵称。只允许设置一次：设置过就永久锁定，
     * 界面不再提供修改入口（要改只能清除应用数据）。
     */
    boolean nicknameSet() {
        return sp.getBoolean(K_NICK_SET, false);
    }

    String nickname() {
        return sp.getString(K_NICK, "");
    }

    void setNickname(String nick) {
        if (nicknameSet()) {
            return;
        }
        sp.edit()
                .putString(K_NICK, nick == null ? "" : nick)
                .putBoolean(K_NICK_SET, true)
                .apply();
    }

    private static String today() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }
}
