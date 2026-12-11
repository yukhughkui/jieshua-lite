package com.jieshua.blocker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31)
public class BlockerLogicTest {

    /** 视频号各类页面（首页、详情、全屏播放）都必须命中 */
    @Test
    public void finderPagesAreDetected() {
        assertTrue(BlockerService.isFinderClass("com.tencent.mm.plugin.finder.ui.FinderHomeUI"));
        assertTrue(BlockerService.isFinderClass("com.tencent.mm.plugin.finder.ui.FinderFeedDetailUI"));
        assertTrue(BlockerService.isFinderClass("com.tencent.mm.plugin.finder.video.FinderFullScreenVideoUI"));
        assertTrue(BlockerService.isFinderClass("com.tencent.mm.plugin.finder.ui.FinderSelfUI"));
    }

    /** 微信聊天、朋友圈、通讯录不能误伤 */
    @Test
    public void normalWechatPagesAreNotDetected() {
        assertFalse(BlockerService.isFinderClass("com.tencent.mm.ui.LauncherUI"));
        assertFalse(BlockerService.isFinderClass("com.tencent.mm.ui.chatting.ChattingUI"));
        assertFalse(BlockerService.isFinderClass("com.tencent.mm.plugin.sns.ui.SnsTimeLineUI"));
        assertFalse(BlockerService.isFinderClass("com.tencent.mm.plugin.profile.ui.ContactInfoUI"));
        assertFalse(BlockerService.isFinderClass(null));
        assertFalse(BlockerService.isFinderClass(""));
        // 只是名字里带 finder 但不是插件包，也不该当成视频号
        assertFalse(BlockerService.isFinderClass("com.tencent.mm.ui.FinderSearchUI"));
    }

    @Test
    public void finderViewIdFallback() {
        assertTrue(BlockerService.isFinderId("com.tencent.mm:id/finder_home_layout"));
        assertTrue(BlockerService.isFinderId("com.tencent.mm:id/FinderFeedRecycler"));
        assertFalse(BlockerService.isFinderId("com.tencent.mm:id/chat_content"));
        assertFalse(BlockerService.isFinderId(null));
    }

    /** 自己的主页、作品、发布相关页面：放行 */
    @Test
    public void ownProfileAndPublishPagesAreAllowed() {
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderSelfUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderProfileUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderPublishUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderPostUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.capture.FinderCaptureUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderDraftUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderConversationUI"));
        // 发表流程：选相册 / 选图 / 预览 / 裁剪，都不能拦（用户实测 FinderAlbumUI 曾被误拦）
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderAlbumUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderPreviewUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderCropUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderCoverUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderDraftUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderSettingUI"));
    }

    /** 推荐流、全屏播放、单条详情、直播：必须继续拦 */
    @Test
    public void feedAndPlayerPagesAreBlocked() {
        assertTrue(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderHomeUI"));
        assertTrue(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.video.FinderFullScreenVideoUI"));
        assertTrue(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderFeedDetailUI"));
        assertTrue(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.live.ui.FinderLiveUI"));
        assertTrue(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.nearby.ui.FinderNearbyUI"));
    }

    /** 关键边界：从自己主页点开作品，会进到播放页/详情页，此时必须拦 */
    @Test
    public void openingOwnWorkStillGetsBlocked() {
        // 主页本身放行
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderSelfUI"));
        // 点开作品后的播放页 / 详情页：拦
        assertTrue(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.video.FinderFullScreenVideoUI"));
        assertTrue(BlockerService.isFinderBlockablePage("com.tencent.mm.plugin.finder.ui.FinderFeedDetailUI"));
    }

    /** 强制拦截关键字优先于白名单：即使类名同时带白名单片段，也照样拦 */
    @Test
    public void alwaysBlockWinsOverWhitelist() {
        assertTrue(BlockerService.isFinderBlockablePage(
                "com.tencent.mm.plugin.finder.ui.FinderSelfFullScreenVideoUI"));
        assertTrue(BlockerService.isFinderBlockablePage(
                "com.tencent.mm.plugin.finder.ui.FinderPostFeedDetailUI"));
    }

    /** 用户实测：发表视频时点"相册"被拦（v1.1）。这一页必须放行，但播放页照旧拦。 */
    @Test
    public void albumPageAllowedButPlayerStillBlocked() {
        assertFalse(BlockerService.isFinderBlockablePage(
                "com.tencent.mm.plugin.finder.ui.FinderAlbumUI"));
        assertTrue(BlockerService.isFinderBlockablePage(
                "com.tencent.mm.plugin.finder.video.FinderFullScreenVideoUI"));
        // 即使类名同时带白名单片段和全屏关键字，也必须拦
        assertTrue(BlockerService.isFinderBlockablePage(
                "com.tencent.mm.plugin.finder.ui.FinderAlbumFullScreenVideoUI"));
    }

    /** 非视频号页面一律不参与判定 */
    @Test
    public void nonFinderPagesNeverBlockable() {
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.ui.LauncherUI"));
        assertFalse(BlockerService.isFinderBlockablePage("com.tencent.mm.ui.chatting.ChattingUI"));
        assertFalse(BlockerService.isFinderBlockablePage(null));
    }

    /** 只有全屏播放页才走昵称放行 */
    @Test
    public void onlyFullscreenPageUsesNickname() {
        assertTrue(BlockerService.isFinderPlayerPage(
                "com.tencent.mm.plugin.finder.video.FinderFullScreenVideoUI"));
        assertFalse(BlockerService.isFinderPlayerPage("com.tencent.mm.plugin.finder.ui.FinderHomeUI"));
        assertFalse(BlockerService.isFinderPlayerPage("com.tencent.mm.plugin.finder.ui.FinderPublishUI"));
        assertFalse(BlockerService.isFinderPlayerPage(null));
    }

    /** 昵称必须"整段相等"，评论区里的 @ 或包含关系不算 */
    @Test
    public void nicknameMatchingIsStrict() {
        assertTrue(BlockerService.textMatchesNickname("小明", "小明"));
        assertTrue(BlockerService.textMatchesNickname("  小明  ", "小明"));
        assertFalse(BlockerService.textMatchesNickname("小明的粉丝", "小明"));
        assertFalse(BlockerService.textMatchesNickname("@小明", "小明"));
        assertFalse(BlockerService.textMatchesNickname("", "小明"));
        assertFalse(BlockerService.textMatchesNickname(null, "小明"));
        assertFalse(BlockerService.textMatchesNickname("小明", ""));
        // 被省略号截断的昵称
        assertTrue(BlockerService.textMatchesNickname("小明是个…", "小明是个大笨蛋"));
        assertFalse(BlockerService.textMatchesNickname("小…", "小明"));
    }

    /** 昵称只能设置一次，之后永久锁定 */
    @Test
    public void nicknameIsLockedAfterFirstSave() {
        Context ctx = RuntimeEnvironment.getApplication();
        Prefs p = new Prefs(ctx);
        assertFalse(p.nicknameSet());

        p.setNickname("小明");
        assertTrue(p.nicknameSet());
        assertEquals("小明", p.nickname());

        p.setNickname("其他人");
        assertEquals("小明", new Prefs(ctx).nickname());
    }

    @Test
    public void blockListAndCounterPersist() {
        Context ctx = RuntimeEnvironment.getApplication();
        Prefs p = new Prefs(ctx);

        p.setBlocked("com.example.a", true);
        assertTrue(p.isBlocked("com.example.a"));
        p.setBlocked("com.example.a", false);
        assertFalse(p.isBlocked("com.example.a"));

        p.setFinderBlocked(false);
        assertFalse(new Prefs(ctx).finderBlocked());
        p.setFinderBlocked(true);
        assertTrue(new Prefs(ctx).finderBlocked());

        int before = p.todayCount();
        p.recordBlock("com.example.a", "com.example.a.MainActivity");
        assertEquals(before + 1, p.todayCount());
        assertEquals("com.example.a", p.lastBlockPkg());
        assertEquals("com.example.a.MainActivity", p.lastBlockCls());
        assertTrue(p.lastBlockAt() > 0);
    }
}
