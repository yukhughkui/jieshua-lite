package com.jieshua.blocker;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * 极简 ListView 适配器：ViewHolder + 图标懒加载 + 小容量缓存。
 * 老机器上也不掉帧，不引入任何三方库。
 */
final class AppAdapter extends BaseAdapter {

    interface Listener {
        void onToggle(AppEntry entry, boolean blocked);
    }

    private static final class Holder {
        ImageView icon;
        TextView name;
        TextView pkg;
        Switch sw;
    }

    private final Context ctx;
    private final List<AppEntry> items;
    private final Listener listener;
    private final Prefs prefs;
    private final PackageManager pm;
    private final LayoutInflater inflater;
    private final ExecutorService io;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Drawable> icons = new LruCache<>(48);

    AppAdapter(Context ctx, List<AppEntry> items, Prefs prefs, Listener listener, ExecutorService io) {
        this.ctx = ctx;
        this.items = items;
        this.prefs = prefs;
        this.listener = listener;
        this.io = io;
        this.pm = ctx.getPackageManager();
        this.inflater = LayoutInflater.from(ctx);
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public AppEntry getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Holder h;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_app, parent, false);
            h = new Holder();
            h.icon = convertView.findViewById(R.id.icon);
            h.name = convertView.findViewById(R.id.name);
            h.pkg = convertView.findViewById(R.id.pkg);
            h.sw = convertView.findViewById(R.id.sw);
            convertView.setTag(h);
        } else {
            h = (Holder) convertView.getTag();
        }

        final AppEntry e = getItem(position);
        h.name.setText(e.label);
        h.pkg.setText(e.pkg);

        h.sw.setOnCheckedChangeListener(null);
        h.sw.setChecked(prefs.isBlocked(e.pkg));
        h.sw.setOnCheckedChangeListener((buttonView, isChecked) -> listener.onToggle(e, isChecked));

        final Holder fh = h;
        convertView.setOnClickListener(v -> fh.sw.toggle());

        bindIcon(e.pkg, h.icon);
        return convertView;
    }

    private void bindIcon(final String pkg, final ImageView view) {
        view.setTag(pkg);
        Drawable cached = icons.get(pkg);
        if (cached != null) {
            view.setImageDrawable(cached);
            return;
        }
        view.setImageDrawable(null);
        io.execute(() -> {
            Drawable d = null;
            try {
                d = pm.getApplicationIcon(pkg);
            } catch (Throwable ignored) {
            }
            final Drawable result = d;
            if (result != null) {
                icons.put(pkg, result);
            }
            main.post(() -> {
                if (result != null && pkg.equals(view.getTag())) {
                    view.setImageDrawable(result);
                }
            });
        });
    }
}
