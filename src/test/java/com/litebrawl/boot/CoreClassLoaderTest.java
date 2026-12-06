package com.litebrawl.boot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R5：bin 版模式下 {@code com.litebrawl.*} 不许回退父加载器。
 *
 * <p>回退意味着同一次运行里同时存在两版核心（一部分类来自 bin 产物、一部分来自 jar 内置旧
 * class），行为诡异且极难排查。正确做法是：缺类就抛出去，由 {@code BootPlugin} 整份降级。</p>
 */
class CoreClassLoaderTest {

    /** 主源码的 class 输出目录（target/classes），当作「bin 产物」用。 */
    private static final String CORE_CLASS = "com.litebrawl.game.RoundStats";

    /** 目标目录：主源码编译产物，里面真的有上面那个核心类。 */
    private File mainClasses() {
        try {
            return new File(Class.forName(CORE_CLASS, false, getClass().getClassLoader())
                    .getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (Exception ex) {
            throw new IllegalStateException("找不到主源码 class 目录", ex);
        }
    }

    /** 空目录：当「bin 产物」里什么都没有。 */
    private static Path emptyBin() throws Exception {
        return Files.createTempDirectory("litebrawl-empty-bin");
    }

    @Test
    @DisplayName("bin 产物里有的核心类：由子加载器加载，不是 jar 内置旧核心那份")
    void coreClassComesFromBin() throws Exception {
        URL[] urls = {mainClasses().toURI().toURL()};
        try (CoreClassLoader loader = new CoreClassLoader(urls, getClass().getClassLoader())) {
            Class<?> loaded = loader.loadClass(CORE_CLASS);
            assertSame(loader, loaded.getClassLoader(), "核心类必须来自 bin 产物");
            assertNotSame(Class.forName(CORE_CLASS), loaded, "不能是父加载器（jar 内置旧核心）那份");
            assertNull(loader.missingCoreClass(), "没缺类就不该记着缺类");
        }
    }

    @Test
    @DisplayName("bin 产物里缺核心类：直接抛 ClassNotFoundException，不回落父加载器")
    void missingCoreClassDoesNotFallBackToParent() throws Exception {
        Path empty = emptyBin();
        URL[] urls = {empty.toUri().toURL()};
        try (CoreClassLoader loader = new CoreClassLoader(urls, getClass().getClassLoader())) {
            ClassNotFoundException error = assertThrows(ClassNotFoundException.class,
                    () -> loader.loadClass(CORE_CLASS),
                    "缺类必须抛出去让整份产物降级，不能偷偷用父加载器那份");
            assertEquals(CORE_CLASS, error.getMessage());
            assertEquals(CORE_CLASS, loader.missingCoreClass(), "必须记住缺的是哪个类，好写降级日志");
            // 父加载器明明有这一个类，也不许顶上来
            assertSame(getClass().getClassLoader(), Class.forName(CORE_CLASS).getClassLoader(),
                    "父加载器确实有这个类，所以抛异常才说明没有回落");
        }
    }

    @Test
    @DisplayName("启动层类与普通类仍然从父加载器拿（启动层不在 bin 产物里）")
    void nonCoreClassesStillComeFromParent() throws Exception {
        Path empty = emptyBin();
        URL[] urls = {empty.toUri().toURL()};
        try (CoreClassLoader loader = new CoreClassLoader(urls, getClass().getClassLoader())) {
            Class<?> boot = loader.loadClass("com.litebrawl.boot.CoreBase");
            assertSame(getClass().getClassLoader(), boot.getClassLoader(),
                    "启动层类必须来自父加载器（jar 里那份）");
            assertNull(loader.loadClass("java.util.ArrayList").getClassLoader(),
                    "JDK 类走引导加载器");
            assertNull(loader.missingCoreClass(), "启动层与 JDK 类都不算「缺核心类」");
        }
    }

    @Test
    @DisplayName("核心类判定：com.litebrawl.* 算核心，启动层不算")
    void coreClassDetection() {
        assertTrue(CoreClassLoader.isCoreClass("com.litebrawl.game.RoundStats"));
        assertTrue(CoreClassLoader.isCoreClass("com.litebrawl.LiteBrawlPlugin"));
        assertFalse(CoreClassLoader.isCoreClass("com.litebrawl.boot.CoreBase"), "启动层不算核心产物");
        assertTrue(CoreClassLoader.isCoreClass("com.litebrawl.bootfixture.Fixture"),
                "只有 com.litebrawl.boot. 开头的才是启动层");
        assertFalse(CoreClassLoader.isCoreClass("org.bukkit.Bukkit"));
        assertFalse(CoreClassLoader.isCoreClass(null));
    }
}
