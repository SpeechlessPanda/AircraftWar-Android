package edu.hitsz.battle;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 客户端网络层的端到端验证：真的开两条 Socket，跑完一整局。
 * <p>
 * 为什么值得单独写这一个测试：协议单测只证明「拼出来的字符串能被自己解析」，
 * 证明不了「服务端认这份协议」。而协议是<b>两份独立实现</b>（服务端与客户端各写
 * 一份解析），错位的表现是「连上了但没反应」——历史上最难排的一类问题。
 * <p>
 * <b>服务端没启动时自动跳过</b>（{@code assumeTrue}），因此它不会让
 * {@code ./gradlew test} 在没有服务端的机器上变红。
 * <p>
 * 手动跑法：
 * <pre>
 * ./gradlew :server:run        # 另开一个终端
 * ./gradlew :app:testDebugUnitTest --tests "*BattleClientIntegrationTest"
 * </pre>
 */
class BattleClientIntegrationTest {

    /** @brief 集成测试固定连本机默认端口。 */
    private static final String HOST = "127.0.0.1";
    /** @brief 与实验指导书一致的服务端端口。 */
    private static final int PORT = 8888;
    /** @brief 单个等待动作的上限，局域网下远超实际耗时。 */
    private static final long WAIT_MILLIS = 5000;

    @Test
    void twoClientsPlayAFullMatchThroughRealSockets() throws Exception {
        assumeTrue(serverReachable(), "服务端 " + HOST + ":" + PORT + " 未启动，跳过联机集成测试");

        Recorder recorderA = new Recorder();
        Recorder recorderB = new Recorder();
        BattleClient clientA = new BattleClient(HOST, PORT, recorderA);
        BattleClient clientB = null;
        try {
            clientA.connect();
            assertTrue(recorderA.connected.await(WAIT_MILLIS, TimeUnit.MILLISECONDS),
                    "A 应能连上服务端");

            clientA.createRoom("集成测试甲", "normal");
            RoomInfo roomA = recorderA.awaitRoom();
            assertNotNull(roomA, "建房后应收到 ROOM");
            assertEquals(4, roomA.code().length(), "房间号应为 4 位");
            assertEquals("A", roomA.mySide(), "房主阵营应为 A");

            clientB = new BattleClient(HOST, PORT, recorderB);
            clientB.connect();
            assertTrue(recorderB.connected.await(WAIT_MILLIS, TimeUnit.MILLISECONDS),
                    "B 应能连上服务端");

            clientB.joinRoom("集成测试乙", roomA.code());
            RoomInfo roomB = recorderB.awaitRoom();
            assertNotNull(roomB, "加入后应收到 ROOM");
            assertEquals("B", roomB.mySide(), "加入方阵营应为 B");
            assertEquals("集成测试甲", roomB.host(), "B 应看到房主名字");
            assertEquals("normal", roomB.difficulty(), "难度由房主决定，加入方只读");

            // 只有一方准备时不该开局。
            clientA.setReady(true);
            assertNotNull(recorderA.awaitRoom(), "A 准备后应收到广播");
            assertNull(recorderA.starts.poll(400, TimeUnit.MILLISECONDS),
                    "单方准备时不应开局");

            clientB.setReady(true);
            String[] startA = recorderA.starts.poll(WAIT_MILLIS, TimeUnit.MILLISECONDS);
            String[] startB = recorderB.starts.poll(WAIT_MILLIS, TimeUnit.MILLISECONDS);
            assertNotNull(startA, "A 应收到 START");
            assertNotNull(startB, "B 应收到 START");
            assertEquals("A", startA[0]);
            assertEquals("B", startB[0]);
            assertEquals("集成测试乙", startA[1], "A 看到对手名字");
            assertNotNull(startA[2], "START 应带难度");

            // 分数：只转给对端。
            clientA.sendScore(350);
            await(() -> recorderB.rivalScore.get() == 350, "B 应收到 A 的分数 350");
            assertEquals(-1, recorderA.rivalScore.get(), "分数不应回传给发送方自己");

            // 位置：只同步英雄机。
            clientA.sendState(new RivalPosition(256, 900));
            await(() -> recorderB.position.get() != null, "B 应收到 A 的位置");
            assertEquals(256, recorderB.position.get().x());
            assertEquals(900, recorderB.position.get().y());

            // 结算：双方阵亡才出结果，且胜负相反。
            clientA.sendDead(980);
            assertNull(recorderA.result.get(), "只死一方时不结算");
            clientB.sendDead(850);
            assertTrue(recorderA.resultLatch.await(WAIT_MILLIS, TimeUnit.MILLISECONDS),
                    "A 应收到结算");
            assertTrue(recorderB.resultLatch.await(WAIT_MILLIS, TimeUnit.MILLISECONDS),
                    "B 应收到结算");

            BattleResult resultA = recorderA.result.get();
            BattleResult resultB = recorderB.result.get();
            assertTrue(resultA.win(), "A 分高应判胜");
            assertEquals(980, resultA.my());
            assertEquals(850, resultA.rival());
            assertFalse(resultB.win(), "B 分低应判负");
            assertEquals(850, resultB.my());
            assertEquals(BattleResult.REASON_BOTH_DEAD, resultA.reason());
        } finally {
            clientA.close();
            if (clientB != null) {
                clientB.close();
            }
        }
    }

    @Test
    void joiningAWrongCodeReportsNoRoom() throws Exception {
        assumeTrue(serverReachable(), "服务端未启动，跳过联机集成测试");

        Recorder recorder = new Recorder();
        BattleClient client = new BattleClient(HOST, PORT, recorder);
        try {
            client.connect();
            assertTrue(recorder.connected.await(WAIT_MILLIS, TimeUnit.MILLISECONDS));
            // 0000 不是合法房间号（生成范围 1000–9999），必然查不到。
            client.joinRoom("集成测试丙", "0000");
            await(() -> recorder.error.get() != null, "应收到错误报文");
            assertTrue(recorder.error.get().startsWith("NO_ROOM"),
                    "应报 NO_ROOM，实际：" + recorder.error.get());
        } finally {
            client.close();
        }
    }

    // ***********************
    // 工具
    // ***********************

    private static boolean serverReachable() {
        try (Socket probe = new Socket()) {
            probe.connect(new InetSocketAddress(HOST, PORT), 800);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void await(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.currentTimeMillis() + WAIT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(20);
        }
        assertTrue(condition.getAsBoolean(), message);
    }

    private static void assertNull(Object value, String message) {
        org.junit.jupiter.api.Assertions.assertNull(value, message);
    }

    /**
     * @brief 把回调攒起来，供断言使用。
     * <p>
     * 回调来自网络线程，因此用 {@code CountDownLatch} 与 {@code BlockingQueue}
     * 而不是普通字段——直接用字段会出现「断言读到的是还没写进来的旧值」。
     */
    private static final class Recorder implements BattleListener {

        final CountDownLatch connected = new CountDownLatch(1);
        final BlockingQueue<RoomInfo> rooms = new LinkedBlockingQueue<>();
        final BlockingQueue<String[]> starts = new LinkedBlockingQueue<>();
        final CountDownLatch resultLatch = new CountDownLatch(1);
        final AtomicReference<BattleResult> result = new AtomicReference<>();
        final AtomicInteger rivalScore = new AtomicInteger(-1);
        final AtomicReference<RivalPosition> position = new AtomicReference<>();
        final AtomicReference<String> error = new AtomicReference<>();

        RoomInfo awaitRoom() throws InterruptedException {
            return rooms.poll(WAIT_MILLIS, TimeUnit.MILLISECONDS);
        }

        @Override
        public void onConnected() {
            connected.countDown();
        }

        @Override
        public void onRoom(RoomInfo room) {
            rooms.offer(room);
        }

        @Override
        public void onStart(String side, String rival, String difficulty) {
            starts.offer(new String[] { side, rival, difficulty });
        }

        @Override
        public void onRivalScore(int score) {
            rivalScore.set(score);
        }

        @Override
        public void onRivalPosition(RivalPosition value) {
            position.set(value);
        }

        @Override
        public void onResult(BattleResult value) {
            result.set(value);
            resultLatch.countDown();
        }

        @Override
        public void onClosed() {
            // 集成测试不关心房间销毁，留空即可。
        }

        @Override
        public void onError(String code, String message) {
            error.compareAndSet(null, code + ":" + message);
        }
    }
}
