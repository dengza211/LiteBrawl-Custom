package com.litebrawl.boot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R5：bin 产物缺类时必须写清楚「缺哪个类、已整体回退」，不能静默混版。
 */
class BinFallbackTest {

    @Test
    @DisplayName("缺类：文案写明缺哪个类，并且说明是整体回退")
    void missingClassMessage() {
        String message = BinFallback.missingClassMessage("com.litebrawl.game.RoundStats", null);
        assertNotNull(message, "缺类必须有文案");
        assertTrue(message.contains("com.litebrawl.game.RoundStats"), "要写明缺的是哪个类：" + message);
        assertTrue(message.contains("整体回退"), "要说清是整份回退：" + message);
        assertTrue(message.contains("不混用两版核心"), "要说明不会新旧混版：" + message);
    }

    @Test
    @DisplayName("ClassNotFoundException 与包着它的 NoClassDefFoundError 都能找出类名")
    void findsClassNameFromErrorChain() {
        assertEquals("com.litebrawl.X", BinFallback.missingClass(
                new ClassNotFoundException("com.litebrawl.X")));

        Throwable wrapped = new NoClassDefFoundError("com/litebrawl/X");
        wrapped.initCause(new ClassNotFoundException("com.litebrawl.X"));
        assertEquals("com.litebrawl.X", BinFallback.missingClass(wrapped));
        assertNotNull(BinFallback.missingClassMessage(null, wrapped),
                "异常链里能找出类名时也要有文案");
    }

    @Test
    @DisplayName("不是缺类问题：不编造类名，按普通失败处理")
    void otherFailuresHaveNoClassName() {
        assertNull(BinFallback.missingClass(new IllegalStateException("启动失败")));
        assertNull(BinFallback.missingClass(null));
        assertNull(BinFallback.missingClassMessage(null, new IllegalStateException("启动失败")));
    }

    @Test
    @DisplayName("类加载器记下的缺失类名优先于异常链里的")
    void loaderNameWins() {
        String message = BinFallback.missingClassMessage("com.litebrawl.First",
                new ClassNotFoundException("com.litebrawl.Second"));
        assertTrue(message.contains("com.litebrawl.First"), "以第一个缺的类为准：" + message);
        assertTrue(!message.contains("Second"), "不该把后面的类名当成根因：" + message);
    }
}
