package edu.hitsz.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用户名清洗规则：逗号/换行替换、超长截断、空值判断。
 */
class PlayerNameRulesTest {

    @Test
    void replacesCharactersThatWouldBreakStorageFormat() {
        // 英文逗号是存档分隔符，必须换成中文逗号，否则记录解析会错位。
        assertEquals("张三，李四", PlayerNameRules.sanitize(" 张三,李四 "));
        assertEquals("a b", PlayerNameRules.sanitize("a\nb"));
    }

    @Test
    void truncatesOverlongName() {
        String longName = "一二三四五六七八九十一二三四五六七八九十多出来的";

        assertEquals(PlayerNameRules.MAX_LENGTH, PlayerNameRules.sanitize(longName).length());
    }

    @Test
    void blankNamesAreNotUsable() {
        assertFalse(PlayerNameRules.isUsable(null));
        assertFalse(PlayerNameRules.isUsable("   "));
        assertFalse(PlayerNameRules.isUsable(PlayerNameRules.sanitize("   ")));
        assertTrue(PlayerNameRules.isUsable("张三"));
    }
}
