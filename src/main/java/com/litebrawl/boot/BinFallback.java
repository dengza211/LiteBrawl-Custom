package com.litebrawl.boot;

/**
 * bin 版核心的降级说明。
 *
 * <p>bin 产物缺类时必须「整份回退」：不能一部分类来自 bin 编译产物、一部分来自 jar 内置旧核心，
 * 否则一次运行里会同时存在两版 {@code com.litebrawl.*}，行为诡异且极难排查。
 * 所以缺类要写清楚是哪个类缺、已经整体回退，不能静默混版。</p>
 */
final class BinFallback {

    private BinFallback() {
    }

    /**
     * 从异常链里找出「缺哪个类」。
     *
     * <p>{@link ClassNotFoundException} 的消息就是类名；类加载失败往外抛时通常包成
     * {@link NoClassDefFoundError}，它的 cause 链里仍然是它。</p>
     */
    static String missingClass(Throwable error) {
        for (Throwable cur = error; cur != null; cur = cur.getCause()) {
            if (cur instanceof ClassNotFoundException cnfe && cnfe.getMessage() != null) {
                return cnfe.getMessage();
            }
            if (cur.getCause() == cur) {
                break;
            }
        }
        return null;
    }

    /**
     * 缺类时的降级文案。
     *
     * @param missingClass 类加载器记下的缺失类名，可以为 {@code null}
     * @param error        触发降级的异常，可以为 {@code null}
     * @return 文案；不是缺类问题（拿不到类名）返回 {@code null}，调用方按普通失败处理
     */
    static String missingClassMessage(String missingClass, Throwable error) {
        String name = missingClass != null ? missingClass : missingClass(error);
        if (name == null) {
            return null;
        }
        return "bin 产物缺类 " + name + " → 已整体回退到 jar 内置 class（不混用两版核心）";
    }
}
