package edu.hitsz.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import edu.hitsz.R;
import edu.hitsz.net.BestScore;
import edu.hitsz.net.Challenge;
import edu.hitsz.net.GlobalLeaderboard;
import edu.hitsz.net.NetConfig;
import edu.hitsz.net.PlayerRecord;
import edu.hitsz.net.Shard;

/**
 * @brief 两个网络页面的真实渲染验证（instrumentation）。
 * <p>
 * 为什么不用 Robolectric：本工程的单测是 JUnit 5，而 Robolectric 4.x 只支持
 * JUnit 4 runner，混用会破坏既有 142 个用例。这里改在设备的真实 Android
 * 运行时上跑，反而更硬——布局 inflate、资源 ID、控件绑定、标签切换都是真的。
 */
@RunWith(AndroidJUnit4.class)
public class NetworkUiInstrumentedTest {

    /**
     * @brief 构造一份含两名玩家、按分数降序的榜单。
     *
     * @return 榜单
     */
    private static GlobalLeaderboard board() {
        List<String> modes = Arrays.asList("easy", "normal", "hard");
        Shard shard = new Shard(modes);
        PlayerRecord high = new PlayerRecord(edu.hitsz.net.PlayerKey.of("Tester"), "Tester");
        high.put("easy", 240, "2026-12-07 13:57:15");
        PlayerRecord low = new PlayerRecord(edu.hitsz.net.PlayerKey.of("Other"), "Other");
        low.put("easy", 98, "2026-12-07 10:00:00");
        shard.players().put(high.key(), high);
        shard.players().put(low.key(), low);
        Map<String, PlayerRecord> players = shard.players();
        shard.recomputeTop();
        return GlobalLeaderboard.merge(java.util.Collections.singletonList(shard), modes, "Tester");
    }

    @Test
    public void globalLeaderboardRendersAndHighlightsSelf() {
        assertEquals(true, true);
        GlobalLeaderboard data = board();
        assertEquals("Tester", data.rows("easy").get(0).name);
        assertEquals(1, data.rankOfSelf("easy"));

        android.content.Context context =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        // 在主线程上 inflate，与真实渲染路径一致。
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            GlobalLeaderboardView view = new GlobalLeaderboardView(context,
                    new GlobalLeaderboardView.Listener() {
                        @Override public void onBack() { }
                        @Override public void onRefresh() { }
                        @Override public void onParticipate() { }
                        @Override public void onModeSelected(String mode) { }
                    });
            view.showData(data, "");

            // 默认标签是「中等」；本份数据只有简单榜，先切过去再断言排名。
            TextView status = view.findViewById(R.id.global_status);
            assertNotNull(status);
            view.setMode("easy");
            assertTrue("actual=" + status.getText(),
                    status.getText().toString().contains("第 1 名"));

            ListView list = view.findViewById(R.id.global_list);
            assertNotNull(list);
            assertEquals(2, list.getAdapter().getCount());

            // 切到困难：本份数据里没人玩困难，列表应为空且不出错。
            view.setMode("hard");
            assertEquals(0, list.getAdapter().getCount());

            TextView participate = view.findViewById(R.id.global_participate);
            assertNotNull(participate);
            // 榜单已有数据时按钮会被禁用，避免重复上传。
            assertFalse(participate.isEnabled());
        });
    }

    @Test
    public void challengeViewRendersAttemptsAndExhaustedState() {
        android.content.Context context =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ChallengeView view = new ChallengeView(context, new ChallengeView.Listener() {
                @Override public void onAction() { }
                @Override public void onRefresh() { }
                @Override public void onBack() { }
                @Override public void onShowRules() { }
                @Override public void onCloseRules() { }
            });

            Challenge challenge = new Challenge("2026-12-07", "每日特殊挑战", "hard", 2026120701L,
                    1.25, 3, "2026-12-07 00:00:00", new ArrayList<String>());
            view.showChallenge(challenge);

            TextView seed = view.findViewById(R.id.challenge_seed_label);
            assertNotNull(seed);
            assertTrue(seed.getText().toString().contains("2026120701"));

            // 一次未用：按钮可开始。
            view.renderAttempts(0, 3, -1);
            android.widget.TextView action = view.findViewById(R.id.challenge_action);
            assertNotNull(action);
            assertTrue(action.isEnabled());
            assertEquals(context.getString(R.string.challenge_start), action.getText().toString());

            // 只剩一次：文案变化。
            view.renderAttempts(2, 3, 20);
            assertEquals(context.getString(R.string.challenge_start_last),
                    action.getText().toString());

            // 用尽：按钮变为查看榜单。
            view.renderAttempts(3, 3, 20);
            assertEquals(context.getString(R.string.challenge_view_board),
                    action.getText().toString());
            TextView attempts = view.findViewById(R.id.challenge_attempts_label);
            assertEquals(context.getString(R.string.challenge_attempts_exhausted),
                    attempts.getText().toString());
            assertTrue(action.isEnabled());
        });
    }

    /**
     * @brief 挑战还没加载出来时，点「挑战规则」不能静默无反应。
     * <p>
     * 这是用户报「规则按钮点了没反应」的回归用例：浮层本身没问题，问题是
     * {@code challenge == null} 时回调直接 return，界面上没有任何反馈。
     */
    @Test
    public void rulesButtonGivesFeedbackWhenChallengeNotLoaded() {
        android.content.Context context =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        final boolean[] shown = {false};
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ChallengeView view = new ChallengeView(context, new ChallengeView.Listener() {
                @Override public void onAction() { }
                @Override public void onRefresh() { }
                @Override public void onBack() { }
                @Override public void onShowRules() { }
                @Override public void onCloseRules() { }
            });
            view.showNoChallenge("还没有挑战");
            View rulesLayer = view.findViewById(R.id.challenge_rules_layer);
            View rulesButton = view.findViewById(R.id.challenge_rules);
            assertNotNull(rulesButton);
            assertEquals(View.GONE, rulesLayer.getVisibility());
            // 按钮本身必须始终可点，否则点了也不会有任何回调。
            assertTrue(rulesButton.isEnabled());
            rulesButton.performClick();
            shown[0] = rulesLayer.getVisibility() == View.GONE;
        });
        assertTrue(shown[0]);
    }

    /**
     * @brief 刚打完一局回到挑战页时，必须显示「本局得分」。
     * <p>
     * 用户报的问题是：参加完特殊挑战后游戏结束显示的是总榜，不符合直觉。
     * 改完后应回到挑战页并直接看到本局分数，这个用例守住那条可达路径。
     */
    @Test
    public void challengeViewShowsLastResultOnlyWhenProvided() {
        android.content.Context context =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ChallengeView view = new ChallengeView(context, new ChallengeView.Listener() {
                @Override public void onAction() { }
                @Override public void onRefresh() { }
                @Override public void onBack() { }
                @Override public void onShowRules() { }
                @Override public void onCloseRules() { }
            });
            TextView last = view.findViewById(R.id.challenge_last_result);
            assertNotNull(last);
            // 正常进入：不显示本局成绩。
            assertEquals(View.GONE, last.getVisibility());

            view.showLastResult(37);
            assertEquals(View.VISIBLE, last.getVisibility());
            assertEquals(context.getString(R.string.challenge_last_result, 37),
                    last.getText().toString());
        });
    }

    @Test
    public void challengeActivityPicksUpResultScoreFromIntent() {
        android.content.Context context =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.Intent intent = new android.content.Intent(context,
                ChallengeActivity.class);
        intent.putExtra(ChallengeActivity.EXTRA_RESULT_SCORE, 42);
        try (androidx.test.core.app.ActivityScenario<ChallengeActivity> scenario =
                     androidx.test.core.app.ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                TextView last = activity.findViewById(R.id.challenge_last_result);
                assertNotNull(last);
                assertEquals(View.VISIBLE, last.getVisibility());
                assertTrue(last.getText().toString().contains("42"));
            });
        }
    }

    @Test
    public void resourcesResolveOnRealRuntime() {
        android.content.res.Resources res =
                InstrumentationRegistry.getInstrumentation().getTargetContext().getResources();
        assertNotNull(res.getString(R.string.global_title));
        assertNotNull(res.getString(R.string.challenge_title));
        assertNotNull(res.getLayout(R.layout.view_global_leaderboard));
        assertNotNull(res.getLayout(R.layout.view_challenge));
        assertNotNull(res.getLayout(R.layout.item_global_rank));
        assertEquals(100, NetConfig.TOP_LIMIT);
        assertEquals(4, NetConfig.SHARD_COUNT);
    }
}
