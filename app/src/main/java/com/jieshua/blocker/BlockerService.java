package com.jieshua.blocker;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 拦截核心。
 *
 * 设计要点（对应原项目的两个硬伤）：
 * 1. 不做"计时"，也不做"额度"：命中即刻 HOME。原项目靠事件补记时长导致计时偏慢，
 *    这里根本不需要累计时间，所以不存在漏计问题，且"一点不给用"。
 * 2. 微信视频号的识别不依赖读屏文案：
 *    优先级 ① 事件 class name 以 com.tencent.mm.plugin.finder 开头（最可靠、零成本）；
 *           ② 窗口状态变化时对当前根节点做一次有预算的遍历，查找类名/ViewId 含 finder 的节点；
 *           ③ 服务内 1 秒心跳，用根窗口包名兜底"完全没有事件"的空档。
 *    聊天的 class 是 com.tencent.mm.ui.LauncherUI / com.tencent.mm.ui.chatting.ChattingUI，不会误伤。
 * 3. 视频号页面级白名单：自己的主页/我的作品/发布创作等页面放行（见 FINDER_ALLOW_KEYWORDS），
 *    推荐流、全屏播放、单条详情等"刷"的页面照旧拦截（FINDER_ALWAYS_BLOCK_KEYWORDS 优先级最高，
 *    保证从自己主页点开任意一条视频仍然会被拦）。
 */
public class BlockerService extends AccessibilityService {

    private static final String WECHAT = "com.tencent.mm";
    private static final String FINDER_PREFIX = "com.tencent.mm.plugin.finder";
    private static final String REASON_FINDER = "finder";

    private static final long BLOCK_COOLDOWN_MS = 800L;
    private static final long PROBE_MIN_GAP_MS = 1200L;
    private static final long HEARTBEAT_MS = 1000L;
    private static final long FINDER_STATE_TTL_MS = 4000L;
    private static final long TOAST_MIN_GAP_MS = 2500L;
    private static final int NODE_BUDGET = 150;
    private static final int MAX_DEPTH = 8;
    /*
     * 视图树兜底判定的阈值。主信号是"页面 Activity 类名以 com.tencent.mm.plugin.finder 开头"，
     * 命中即拦；只有类名拿不到时才看视图树，且要求足够多的标记，
     * 以免微信聊天气泡里的视频号卡片、"发现"页的视频号入口把人误踢出微信。
     */
    private static final int FINDER_CLASS_MIN_HITS = 3;
    private static final int FINDER_ID_MIN_HITS = 5;

    /**
     * 视频号页面白名单：这些页面放行，只拦推荐流/全屏视频等"刷"的页面。
     * 匹配方式是"类名（小写）包含以下片段"，按需增删即可。
     * 备注：微信不同版本类名略有差异，所以用片段匹配而不是全等。
     */
    static final String[] FINDER_ALLOW_KEYWORDS = {
            "finderself",        // 我的主页 / 我的作品
            "finderprofile",     // 他人主页
            "findermine",        // 我的一类入口
            "findermylist",      // 我的作品列表
            "finderpublish",     // 发布页
            "finderpost",        // 发表视频/图文入口
            "finderalbum",       // 发表时选相册（FinderAlbumUI，用户实测被误拦）
            "findergallery",     // 发表时选图/选视频
            "finderpreview",     // 发表前的预览
            "findercrop",        // 发表前的裁剪
            "finderselect",      // 发表前的素材选择
            "findercapture",     // 拍摄
            "findercover",       // 发表前选封面
            "finderedit",        // 编辑（含图文/视频编辑）
            "finderdraft",       // 草稿箱
            "findercreate",      // 创作中心
            "findersetting",     // 视频号设置
            "finderaccount",     // 账号管理
            "findermsg",         // 视频号私信
            "finderconversation" // 会话
    };

    /**
     * 强制拦截的页面：优先于白名单。
     * 保证"从自己主页点开任意一条视频"仍然会被拦（播放页/详情页一定落在这一侧）。
     */
    static final String[] FINDER_ALWAYS_BLOCK_KEYWORDS = {
            "fullscreen",    // 全屏播放（FinderFullScreenVideoUI 等）
            "finderfeed",    // 单条视频详情/列表（FinderFeedDetailUI）
            "feeddetail",    // 详情页的其他命名变体
            "finderhome",    // 推荐流首页
            "finderlive",    // 直播
            "findernearby"   // 附近
    };

    /**
     * "全屏播放页"的识别关键字。刻意只放 fullscreen：
     * 其他 finder 页面要么属于白名单（发布/编辑），要么本来就该拦，不宜扩大。
     */
    static final String[] FINDER_PLAYER_KEYWORDS = {
            "fullscreen"
    };

    /*
     * 昵称放行的口径（为什么这么定）：
     * 全屏播放页的文本节点里，作者昵称在视图树中位置很靠前，而评论区长在播放器/描述之后，
     * 且通常位于屏幕下半部分的评论浮层里。因此只在满足下列任一条件时才算"作者昵称"：
     *   ① 它是页面前 12 个非空文本节点之一；
     *   ② 它位于窗口高度上方 55% 区域且可见。
     * 这样评论区里出现的同名文本不会被当成作者（否则任何人在评论里 @ 一下就能放行）。
     */
    private static final int AUTHOR_MAX_TEXT_INDEX = 12;
    private static final float AUTHOR_TOP_RATIO = 0.55f;
    private static final int AUTHOR_NODE_BUDGET = 220;
    private static final int AUTHOR_MAX_DEPTH = 14;

    private volatile String authorNick = "";

    private volatile Set<String> blocked = Collections.emptySet();
    private volatile boolean finderBlocked = true;
    private volatile String selfPkg = "";

    private final Handler handler = new Handler(Looper.getMainLooper());

    private long lastBlockAt;
    private long lastProbeAt;
    private long lastToastAt;
    private boolean finderState;
    private long finderStateAt;
    private String pageClass = "";

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    loadPrefs();
                }
            };

    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            try {
                onHeartbeat();
            } catch (Throwable ignored) {
                // 任何异常都不能让服务崩掉
            }
            handler.postDelayed(this, HEARTBEAT_MS);
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        selfPkg = getPackageName();

        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    | AccessibilityEvent.TYPE_WINDOWS_CHANGED;
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            info.notificationTimeout = 60;
            try {
                setServiceInfo(info);
            } catch (Throwable ignored) {
            }
        }

        try {
            Prefs.raw(this).registerOnSharedPreferenceChangeListener(prefListener);
        } catch (Throwable ignored) {
        }
        loadPrefs();

        handler.removeCallbacks(heartbeat);
        handler.postDelayed(heartbeat, HEARTBEAT_MS);

        // 服务刚起来时可能已经停在"该被拦"的界面上
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    checkForeground(true);
                } catch (Throwable ignored) {
                }
            }
        }, 700L);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) {
            return;
        }
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) {
            return;
        }
        String pkg = pkgCs.toString();
        if (pkg.isEmpty() || pkg.equals(selfPkg)) {
            return;
        }

        boolean windowChanged = event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        if (windowChanged) {
            CharSequence c = event.getClassName();
            if (c != null) {
                pageClass = c.toString();
            }
        }

        // ① 普通黑名单：任何事件都算命中，直接送桌面
        if (blocked.contains(pkg)) {
            blockNow(pkg, windowChanged);
            return;
        }

        // ② 微信：只在视频号页面命中
        if (!WECHAT.equals(pkg) || !finderBlocked) {
            return;
        }

        CharSequence clsCs = event.getClassName();
        String cls = clsCs == null ? "" : clsCs.toString();

        if (isFinderClass(cls)) {
            if (!isFinderBlockablePage(cls)) {
                // 白名单页面（我的主页、我的作品、发布创作等）：整页放行
                markFinder(false);
                return;
            }
            if (nicknameAllowsPage(cls)) {
                // 全屏播放页且作者就是自己：放行
                markFinder(false);
                return;
            }
            markFinder(true);
            blockNow(REASON_FINDER, windowChanged);
            return;
        }

        // 窗口切换时一律复核一次（微信版本不同，class name 未必带 finder 前缀）
        if (windowChanged) {
            boolean f = probeFinder(false);
            markFinder(f);
            if (f) {
                blockNow(REASON_FINDER, true);
            }
        }
    }

    @Override
    public void onInterrupt() {
        // 不需要处理
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        stop();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        stop();
        super.onDestroy();
    }

    private void stop() {
        handler.removeCallbacksAndMessages(null);
        try {
            Prefs.raw(this).unregisterOnSharedPreferenceChangeListener(prefListener);
        } catch (Throwable ignored) {
        }
    }

    private void loadPrefs() {
        try {
            Prefs p = new Prefs(this);
            blocked = new HashSet<>(p.blockedApps());
            finderBlocked = p.finderBlocked();
            authorNick = p.nicknameSet() ? p.nickname() : "";
        } catch (Throwable ignored) {
        }
    }

    // ---------------- 心跳兜底 ----------------

    private void onHeartbeat() {
        checkForeground(false);
    }

    /**
     * @param force 服务刚启动时强制探一次视频号，忽略 TTL
     */
    private void checkForeground(boolean force) {
        String pkg = rootPackage();
        if (pkg == null || pkg.isEmpty() || pkg.equals(selfPkg)) {
            return;
        }
        if (blocked.contains(pkg)) {
            blockNow(pkg, true);
            return;
        }
        if (!WECHAT.equals(pkg) || !finderBlocked) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        boolean stale = force || now - finderStateAt > FINDER_STATE_TTL_MS;
        if (force || !finderState || stale) {
            boolean f = probeFinder(true);
            if (f) {
                markFinder(true);
                blockNow(REASON_FINDER, true);
            } else if (stale) {
                markFinder(false);
            }
        }
    }

    private void markFinder(boolean on) {
        finderState = on;
        finderStateAt = SystemClock.uptimeMillis();
    }

    /**
     * 视频号页面的窗口/控件类名，微信统一在 com.tencent.mm.plugin.finder 包下。
     * 聊天页是 com.tencent.mm.ui.LauncherUI 之类，不会被命中。
     */
    static boolean isFinderClass(CharSequence className) {
        return className != null && className.toString().startsWith(FINDER_PREFIX);
    }

    /** 兜底：控件 id 里带 finder 也算视频号（不同微信版本类名可能被混淆） */
    static boolean isFinderId(String viewId) {
        return viewId != null && viewId.toLowerCase(Locale.US).contains("finder");
    }

    /** 是否属于视频号里允许放行的页面（我的主页/作品、发布创作等） */
    static boolean isFinderAllowedPage(CharSequence className) {
        if (className == null) {
            return false;
        }
        String s = className.toString().toLowerCase(Locale.US);
        for (String k : FINDER_ALLOW_KEYWORDS) {
            if (s.contains(k)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 该视频号页面是否要拦。
     * 强制拦截的关键字优先（保证全屏播放页一定被拦），其余默认拦、白名单放行。
     */
    static boolean isFinderBlockablePage(CharSequence className) {
        if (!isFinderClass(className)) {
            return false;
        }
        String s = className.toString().toLowerCase(Locale.US);
        for (String k : FINDER_ALWAYS_BLOCK_KEYWORDS) {
            if (s.contains(k)) {
                return true;
            }
        }
        return !isFinderAllowedPage(s);
    }

    /** 是否全屏播放页（只有这类页面支持"按作者昵称放行"） */
    static boolean isFinderPlayerPage(CharSequence className) {
        if (className == null) {
            return false;
        }
        String s = className.toString().toLowerCase(Locale.US);
        for (String k : FINDER_PLAYER_KEYWORDS) {
            if (s.contains(k)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 文本是否等于昵称。同时容忍被省略号截断的昵称（"表里如一…"），
     * 但要求截断部分至少 2 个字，避免过短前缀误命中。
     */
    static boolean textMatchesNickname(String text, String nick) {
        if (text == null || nick == null) {
            return false;
        }
        String t = text.trim();
        String n = nick.trim();
        if (t.isEmpty() || n.isEmpty()) {
            return false;
        }
        if (t.equals(n)) {
            return true;
        }
        boolean tail = t.endsWith("…") || t.endsWith("...");
        if (!tail) {
            return false;
        }
        String head = t.endsWith("…")
                ? t.substring(0, t.length() - 1).trim()
                : t.substring(0, t.length() - 3).trim();
        return head.length() >= 2 && n.startsWith(head);
    }

    // ---------------- 拦截动作 ----------------

    /**
     * @param trusted 事件本身是否来自"窗口切换"，来自窗口切换则无需再核对前台包名
     */
    private void blockNow(String why, boolean trusted) {
        long now = SystemClock.uptimeMillis();
        if (now - lastBlockAt < BLOCK_COOLDOWN_MS) {
            return;
        }

        // 取一次前台窗口信息：既用于核对是不是误踢，也用作"探针"记录
        String fgPkg = null;
        String fgCls = null;
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root != null) {
                CharSequence p = root.getPackageName();
                CharSequence c = root.getClassName();
                fgPkg = p == null ? null : p.toString();
                fgCls = c == null ? null : c.toString();
            }
        } catch (Throwable ignored) {
        } finally {
            recycle(root);
        }

        // 内容变化类事件可能来自后台窗口，核对一下前台确实是它，避免误踢
        if (!trusted && fgPkg != null
                && !fgPkg.equals(why) && !(REASON_FINDER.equals(why) && WECHAT.equals(fgPkg))) {
            return;
        }
        lastBlockAt = now;

        try {
            performGlobalAction(GLOBAL_ACTION_HOME);
        } catch (Throwable ignored) {
        }

        try {
            String recordPkg = REASON_FINDER.equals(why) ? WECHAT : why;
            String recordCls = fgCls != null && !fgCls.isEmpty() ? fgCls : pageClass;
            new Prefs(this).recordBlock(recordPkg, recordCls);
        } catch (Throwable ignored) {
        }

        if (now - lastToastAt > TOAST_MIN_GAP_MS) {
            lastToastAt = now;
            try {
                String msg = REASON_FINDER.equals(why)
                        ? getString(R.string.toast_finder)
                        : getString(R.string.toast_blocked) + "：" + labelOf(why);
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        }
    }

    private String labelOf(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(ai));
        } catch (Throwable t) {
            return pkg;
        }
    }

    // ---------------- 窗口信息 ----------------

    private String rootPackage() {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) {
                return null;
            }
            CharSequence p = root.getPackageName();
            return p == null ? null : p.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            recycle(root);
        }
    }

    /**
     * 判断当前微信页面是不是视频号。只读类名与 ViewId，绝不读文字，避免误判聊天内容。
     *
     * @param throttle true 表示来自心跳的探测，需要限频；窗口切换时的探测必须实时
     */
    private boolean probeFinder(boolean throttle) {
        long now = SystemClock.uptimeMillis();
        if (throttle && now - lastProbeAt < PROBE_MIN_GAP_MS) {
            return finderState;
        }
        lastProbeAt = now;

        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) {
                return finderState;
            }
            CharSequence p = root.getPackageName();
            if (p == null || !WECHAT.contentEquals(p)) {
                return false;
            }
            CharSequence cls = root.getClassName();
            if (isFinderClass(cls)) {
                // 白名单页面（如自己的主页）不做视图树兜底，避免把主页当成推荐流
                if (!isFinderBlockablePage(cls)) {
                    return false;
                }
                // 全屏播放页：作者是自己就放行
                return !nicknameAllowsPage(cls.toString());
            }
            int[] hits = new int[]{0, 0};
            int[] budget = new int[]{NODE_BUDGET};
            scan(root, 0, hits, budget);
            return hits[0] >= FINDER_CLASS_MIN_HITS || hits[1] >= FINDER_ID_MIN_HITS;
        } catch (Throwable t) {
            return finderState;
        } finally {
            recycle(root);
        }
    }

    /**
     * @param hits 长度 2：[0] 类名命中数，[1] 控件 id 命中数
     */
    private void scan(AccessibilityNodeInfo node, int depth, int[] hits, int[] budget) {
        if (node == null || done(hits) || budget[0] <= 0) {
            return;
        }
        budget[0]--;

        CharSequence cls = node.getClassName();
        if (isFinderClass(cls)) {
            hits[0]++;
        } else {
            String vid = null;
            try {
                vid = node.getViewIdResourceName();
            } catch (Throwable ignored) {
            }
            if (isFinderId(vid)) {
                hits[1]++;
            }
        }
        if (done(hits) || depth >= MAX_DEPTH) {
            return;
        }
        int count;
        try {
            count = node.getChildCount();
        } catch (Throwable t) {
            return;
        }
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = null;
            try {
                child = node.getChild(i);
            } catch (Throwable ignored) {
            }
            if (child == null) {
                continue;
            }
            try {
                scan(child, depth + 1, hits, budget);
            } finally {
                recycle(child);
            }
            if (done(hits) || budget[0] <= 0) {
                return;
            }
        }
    }

    private static boolean done(int[] hits) {
        return hits[0] >= FINDER_CLASS_MIN_HITS || hits[1] >= FINDER_ID_MIN_HITS;
    }

    // ---------------- 昵称放行（仅全屏播放页） ----------------

    /**
     * 全屏播放页上如果确认作者是自己（页面里有作者昵称），就放行；否则照旧拦。
     * 只在 fullscreen 类页面生效，个人主页/作品列表页走的是另一条白名单，不需要昵称。
     */
    private boolean nicknameAllowsPage(String pageClass) {
        String nick = authorNick;
        if (nick == null || nick.isEmpty()) {
            return false;
        }
        if (!isFinderPlayerPage(pageClass)) {
            return false;
        }
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) {
                return false;
            }
            CharSequence p = root.getPackageName();
            if (p == null || !WECHAT.contentEquals(p)) {
                return false;
            }
            return containsAuthorText(root, nick);
        } catch (Throwable t) {
            return false;
        } finally {
            recycle(root);
        }
    }

    private boolean containsAuthorText(AccessibilityNodeInfo root, String nick) {
        Rect window = new Rect();
        try {
            root.getBoundsInScreen(window);
        } catch (Throwable ignored) {
        }
        int[] budget = new int[]{AUTHOR_NODE_BUDGET};
        int[] index = new int[]{0};
        return scanAuthor(root, 0, nick, window.height(), budget, index);
    }

    /**
     * @param index 遍历过程中遇到的第几个非空文本节点（用于"前 N 个"判定）
     */
    private boolean scanAuthor(AccessibilityNodeInfo node, int depth, String nick,
                               int windowHeight, int[] budget, int[] index) {
        if (node == null || budget[0] <= 0) {
            return false;
        }
        budget[0]--;

        CharSequence raw = null;
        try {
            raw = node.getText();
        } catch (Throwable ignored) {
        }
        String text = raw == null ? "" : raw.toString().trim();
        if (!text.isEmpty()) {
            if (textMatchesNickname(text, nick)) {
                boolean visible = false;
                try {
                    visible = node.isVisibleToUser();
                } catch (Throwable ignored) {
                }
                boolean inTopArea = false;
                Rect bounds = new Rect();
                try {
                    node.getBoundsInScreen(bounds);
                    if (windowHeight > 0) {
                        inTopArea = bounds.centerY() < windowHeight * AUTHOR_TOP_RATIO;
                    }
                } catch (Throwable ignored) {
                }
                if (visible && (index[0] < AUTHOR_MAX_TEXT_INDEX || inTopArea)) {
                    return true;
                }
            }
            index[0]++;
        }

        if (depth >= AUTHOR_MAX_DEPTH) {
            return false;
        }
        int count;
        try {
            count = node.getChildCount();
        } catch (Throwable t) {
            return false;
        }
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = null;
            try {
                child = node.getChild(i);
            } catch (Throwable ignored) {
            }
            if (child == null) {
                continue;
            }
            try {
                if (scanAuthor(child, depth + 1, nick, windowHeight, budget, index)) {
                    return true;
                }
            } finally {
                recycle(child);
            }
            if (budget[0] <= 0) {
                return false;
            }
        }
        return false;
    }

    private static void recycle(AccessibilityNodeInfo n) {
        if (n == null) {
            return;
        }
        try {
            n.recycle();
        } catch (Throwable ignored) {
        }
    }
}
