package com.litebrawl.boot;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * 加载 {@code bin/} 编译产物的类加载器：{@code com.litebrawl.*}（启动层除外）自己定义，
 * 其余全部交给父加载器。
 *
 * <p>必须「子优先」：jar 里同时带着一份编译好的 {@code com.litebrawl.*} 作为降级备份，
 * 如果按默认的父优先，加载到的永远是 jar 里那份，服主改的 bin 就不生效了。</p>
 *
 * <p>但「子优先」不等于「bin 里找不到就去找父加载器」：{@code com.litebrawl.*} 在 bin 产物里
 * 找不到时<b>直接抛 {@link ClassNotFoundException}</b>，不回落 jar 里那份旧核心。回落会让同一次
 * 运行里同时存在两版核心（一部分类来自 bin 产物、一部分来自 jar 内置旧 class），行为诡异且
 * 极难排查；宁可整份回退到 jar 内置核心（由 {@code BootPlugin} 统一处理），也不要半新半旧。</p>
 */
final class CoreClassLoader extends URLClassLoader {

    private static final String BOOT_PACKAGE = "com.litebrawl.boot.";
    private static final String CORE_PACKAGE = "com.litebrawl.";

    /** 第一个「bin 产物里没有」的核心类名，降级时用它写日志。 */
    private volatile String missingCoreClass;

    static {
        registerAsParallelCapable();
    }

    CoreClassLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    /** 是否属于「bin 产物必须自带」的核心类（启动层 {@code com.litebrawl.boot.*} 除外）。 */
    static boolean isCoreClass(String name) {
        return name != null && name.startsWith(CORE_PACKAGE) && !name.startsWith(BOOT_PACKAGE);
    }

    /** bin 产物里缺的那个核心类名；没缺过就是 {@code null}。 */
    String missingCoreClass() {
        return missingCoreClass;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                if (isCoreClass(name)) {
                    try {
                        loaded = findClass(name);
                    } catch (ClassNotFoundException ex) {
                        // 禁止回退父加载器（jar 内置旧核心）：混版比整体降级更糟。
                        // 这里抛出，由 BootPlugin 整份降级回 jar 内置核心。
                        if (missingCoreClass == null) {
                            missingCoreClass = name;
                        }
                        throw ex;
                    }
                } else {
                    loaded = super.loadClass(name, false);
                }
            }
            if (resolve) {
                resolveClass(loaded);
            }
            return loaded;
        }
    }
}
