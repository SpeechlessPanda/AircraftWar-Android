package edu.hitsz.net;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @brief 挑战的标识与路径规则。
 * <p>
 * 挑战按「次」发布，同一天可以有好几个；标识是发布时刻的时间戳，因此路径里
 * 没有年度目录。这三条如果破了，客户端就会去读一个不存在的地址，表现为
 * 「服务器还没有发布挑战」而不是报错，很难从界面看出来。
 */
class ChallengePathTest {

    /**
     * @brief 定义文件路径不带年度目录。
     */
    @Test
    void definitionPathHasNoYearDirectory() {
        assertEquals("challenges/20261208120000001.json",
                Challenge.challengePath("20261208120000001"));
    }

    /**
     * @brief 分片路径同样不带年度目录。
     */
    @Test
    void shardPathHasNoYearDirectory() {
        Challenge challenge = new Challenge("20261208120000001", "t", "hard", 42L, 1.0, 3, "",
                new ArrayList<String>());
        assertEquals("challenges/20261208120000001/shards/2.json", challenge.shardPath(2));
        assertEquals(Challenge.challengePath("20261208120000001"), challenge.path());
    }

    /**
     * @brief 两个不同时刻的挑战标识必须不同，且都只由数字组成。
     * <p>
     * 这是「按次而不是按天」的底线：同一天发布两个挑战，标识不能撞。
     */
    @Test
    void differentPublishMomentsYieldDistinctIds() {
        Challenge a = new Challenge("20261208120000001", "a", "easy", 1L, 1.0, 3, "",
                new ArrayList<String>());
        Challenge b = new Challenge("20261208120000002", "b", "hard", 2L, 1.0, 3, "",
                new ArrayList<String>());
        assertNotEquals(a.id(), b.id());
        assertTrue(a.id().matches("\\d{17}"));
        assertNotEquals(a.path(), b.path());
    }

    /**
     * @brief 同一挑战的成绩分片仍然独立于时间：分数只按挑战归集。
     */
    @Test
    void shardsAreScopedPerChallengeNotPerDay() {
        Challenge first = new Challenge("20261208120000001", "a", "normal", 1L, 1.0, 3, "",
                new ArrayList<String>());
        Challenge second = new Challenge("20261208120000002", "b", "normal", 2L, 1.0, 3, "",
                new ArrayList<String>());
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            assertNotEquals(first.shardPath(i), second.shardPath(i));
        }
        assertEquals(Arrays.asList("easy", "normal", "hard"), NetConfig.MODES);
    }
}
