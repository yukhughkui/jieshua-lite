package com.jieshua.blocker;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31)
public class MainActivitySmokeTest {

    @Test
    public void activityStarts() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();

        assertNotNull(a.findViewById(R.id.list));
        assertNotNull(a.findViewById(R.id.tvStatus));
        assertNotNull(a.findViewById(R.id.swFinder));

        ListView list = a.findViewById(R.id.list);
        assertNotNull(list.getAdapter());

        // 默认状态下"微信视频号"是开启拦截的
        Switch sw = a.findViewById(R.id.swFinder);
        assertTrue(sw.isChecked());

        // 昵称输入框初始可用，保存按钮可见
        android.widget.EditText etNick = a.findViewById(R.id.etNick);
        assertNotNull(etNick);
        assertTrue(etNick.isEnabled());
        assertNotNull(a.findViewById(R.id.btnSaveNick));

        TextView status = a.findViewById(R.id.tvStatus);
        assertNotNull(status.getText());

        ShadowLooper.idleMainLooper();
    }
}
