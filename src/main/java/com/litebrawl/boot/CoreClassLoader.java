package com.litebrawl.boot;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * 加载 {@code bin/} 编译产物的类加载器：{@code com.litebrawl.*}（启动层除外）自己定义，
 * 其余全部交给父加载器。
 *
 * <p>必须「子优先」：jar 里同时带着一份编译好的 {@code com.litebrawl.*} 作为降级备份，
 * 如果按默认的父优先，加载到的永远是 jar 里那份，服主改的 bin 就不生效了。</p>
 */
final class CoreClassLoader extends URLClassLoader {

    private static final String BOOT_PACKAGE = "com.litebrawl.boot.";
    private static final String CORE_PACKAGE = "com.litebrawl.";

    static {
        registerAsParallelCapable();
    }

    CoreClassLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                boolean coreClass = name.startsWith(CORE_PACKAGE) && !name.startsWith(BOOT_PACKAGE);
                if (coreClass) {
                    try {
                        loaded = findClass(name);
                    } catch (ClassNotFoundException ignored) {
                        // bin 里没有（例如服主删了这个类）→ 再按常规父优先找一次
                    }
                }
                if (loaded == null) {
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
