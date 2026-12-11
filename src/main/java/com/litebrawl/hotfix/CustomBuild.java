package com.litebrawl.hotfix;

import java.util.ArrayList;
import java.util.List;

/**
 * 判定「当前跑的是不是 LiteBrawl-Custom（bin 分发版）」。
 *
 * <p>这个判定决定两件必须强制、不给服主留口子的事：</p>
 * <ol>
 *   <li>L2 代码补丁（包内含 {@code .class}）<b>强制禁用</b>；</li>
 *   <li>{@code cmd-as:} 动作<b>强制禁用</b>。</li>
 * </ol>
 *
 * <h2>为什么不能靠 config.yml 的 custom-bin.enabled</h2>
 *
 * <p>因为那是服主可改的配置项，而且它<b>不能代表当前跑的是哪个版本</b>：</p>
 * <ul>
 *   <li>从 Custom 升到标准版的服主，磁盘上的 config.yml 里仍然留着
 *       {@code custom-bin.enabled: true}（老配置不会自己消失）。按配置判 → 把标准版
 *       误判成 Custom 版，L2 被误关；</li>
 *   <li>反过来，Custom 版的服主如果按文档把 {@code custom-bin.enabled} 关掉
 *       （只跑 jar 内置 class），按配置判 → 把 Custom 版误判成标准版，L2 被误开。</li>
 * </ul>
 *
 * <p>结论：<b>判定依据必须是「代码是从哪儿加载进来的」这种运行时事实</b>，
 * 而不是「服主写了什么配置」。</p>
 *
 * <h2>判定依据（两条独立证据，任一成立即为 Custom 版）</h2>
 *
 * <p><b>证据一：类加载器链上有 {@code com.litebrawl.boot.CoreClassLoader}。</b>
 * Custom 版的核心类由 {@code CoreClassLoader}（URLClassLoader 子类）装载 —— 它子优先加载
 * {@code com.litebrawl.*}（{@code boot/} 除外），让 bin/ 编译产物覆盖 jar 内置的旧核心。
 * 标准版的核心类由 Bukkit 的 {@code PluginClassLoader} 装载，链上没有这个类。
 * 这条对应 Custom 版的「bin/ 编译产物在跑」这条主路径。</p>
 *
 * <p><b>证据二：核心类的父类链上有 {@code com.litebrawl.boot.CoreBase}。</b>
 * Custom 版的 {@code LiteBrawlPlugin extends CoreBase}（启动层的全量委托基类），
 * 标准版是 {@code LiteBrawlPlugin extends JavaPlugin}。父类链是类的静态结构，
 * 不随「这次用 bin/ 还是用 jar 内置 class」而变。
 * 这条覆盖 Custom 版的<b>降级路径</b>：bin/ 编译失败时 Custom 版会回退到 jar 内置 class，
 * 此时核心类由 Bukkit 的 PluginClassLoader 装载（证据一不成立），
 * 但它仍然是 Custom 版、仍然是 CoreBase 的子类（证据二成立）。
 * <b>没有证据二，Custom 版在 bin/ 编译失败时会突然允许 L2 代码补丁</b> —— 那正是最危险的时刻
 * （服主刚改坏代码、正在排查）。</p>
 *
 * <p>两条证据都只依赖类结构，不依赖任何配置、也不依赖 jar 里有没有载荷。
 * 判定失败时按「不是 Custom 版」处理（即标准版行为），这在 Custom 仓里不会出现，
 * 因为 Custom 仓的 {@code LiteBrawlPlugin} 永远继承 {@code CoreBase}。</p>
 *
 * <p>实现上全部用类名字符串比较，不直接引用 boot 层的类：boot 层只存在于 Custom 仓，
 * 而本类要同时能在标准版仓（没有 boot 包）里编译通过。</p>
 */
public final class CustomBuild {

    /** Custom 版的子优先核心类加载器。 */
    public static final String CORE_CLASS_LOADER = "com.litebrawl.boot.CoreClassLoader";

    /** Custom 版启动层的核心基类（{@code LiteBrawlPlugin} 的父类）。 */
    public static final String CORE_BASE = "com.litebrawl.boot.CoreBase";

    private CustomBuild() {
    }

    /**
     * 当前运行时是不是 Custom 版。
     *
     * @param loader 核心类的类加载器（通常取 {@code plugin.getClass().getClassLoader()}）
     * @param coreClass 核心类本身（通常取 {@code plugin.getClass()}）
     */
    public static boolean isCustomBuild(ClassLoader loader, Class<?> coreClass) {
        return loaderChainHasCustomLoader(loader) || superChainHasCoreBase(coreClass);
    }

    /**
     * 按名字判定（纯逻辑，便于测试）。
     *
     * <p>判定只看两件事：类加载器链上有没有 {@link #CORE_CLASS_LOADER}、
     * 父类链上有没有 {@link #CORE_BASE}。两者都不涉及任何配置项。</p>
     *
     * @param loaderNames 类加载器链上的类名（自己 + 各级父加载器，顺序不限）
     * @param superNames  父类链上的类名（自己 + 各级父类，顺序不限）
     */
    static boolean isCustomBuildByName(List<String> loaderNames, List<String> superNames) {
        if (loaderNames != null) {
            for (String name : loaderNames) {
                if (CORE_CLASS_LOADER.equals(name)) {
                    return true;
                }
            }
        }
        if (superNames != null) {
            for (String name : superNames) {
                if (CORE_BASE.equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 取一个类的父类链上的类名（自己 + 各级父类）。 */
    static List<String> superChainNames(Class<?> coreClass) {
        List<String> names = new ArrayList<>();
        for (Class<?> current = coreClass; current != null; current = current.getSuperclass()) {
            names.add(current.getName());
        }
        return names;
    }

    /** 取一个类加载器链上的类名（自己 + 各级父加载器）。 */
    static List<String> loaderChainNames(ClassLoader loader) {
        List<String> names = new ArrayList<>();
        for (ClassLoader current = loader; current != null; current = current.getParent()) {
            names.add(current.getClass().getName());
        }
        return names;
    }

    /**
     * 证据一：类加载器链（自己 + 各级父加载器）里有没有 {@link #CORE_CLASS_LOADER}。
     *
     * <p>往上找父加载器是必要的：Custom 版的核心类由 {@code CoreClassLoader} 装载，
     * 而 {@code CoreClassLoader} 的父是 Bukkit 的插件加载器；但反过来，
     * 如果这段代码本身被别的加载器包了一层，只看自己这一环会漏判。</p>
     */
    static boolean loaderChainHasCustomLoader(ClassLoader loader) {
        for (ClassLoader current = loader; current != null; current = current.getParent()) {
            if (CORE_CLASS_LOADER.equals(current.getClass().getName())) {
                return true;
            }
        }
        return false;
    }

    /** 证据二：类（或它的任一父类）的名字是不是 {@link #CORE_BASE}。 */
    static boolean superChainHasCoreBase(Class<?> coreClass) {
        for (Class<?> current = coreClass; current != null; current = current.getSuperclass()) {
            if (CORE_BASE.equals(current.getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判定依据的可读说明，给日志和 {@code /lbc hotfix policy} 用。
     *
     * @return 判定为 Custom 版时给出依据；不是 Custom 版时返回 null
     */
    public static String customReason(ClassLoader loader, Class<?> coreClass) {
        List<String> reasons = new ArrayList<>();
        if (loaderChainHasCustomLoader(loader)) {
            reasons.add("核心类由 " + CORE_CLASS_LOADER + " 装载（bin/ 编译产物在跑）");
        }
        if (superChainHasCoreBase(coreClass)) {
            reasons.add("核心类继承 " + CORE_BASE + "（LiteBrawl-Custom 启动层）");
        }
        if (reasons.isEmpty()) {
            return null;
        }
        return String.join("；", reasons);
    }
}
