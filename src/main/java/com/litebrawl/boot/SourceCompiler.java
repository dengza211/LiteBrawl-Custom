package com.litebrawl.boot;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * 用 {@code javax.tools} 在启动时把 {@code bin/} 里的 Java 源码编译成 class。
 *
 * <p>编译失败不会抛异常：返回带文件/行号的诊断，由启动器打日志并降级到
 * jar 内置 class。</p>
 */
final class SourceCompiler {

    private static final int MAX_REPORTED = 40;

    private SourceCompiler() {
    }

    record Result(boolean ok, boolean javacAvailable, int sourceCount, int classCount,
                  long millis, List<String> lines) {

        boolean compiled() {
            return ok && classCount > 0;
        }
    }

    static Result compile(Logger log, File binDir, File outDir, File serverRoot, File pluginJar,
                          String release) {
        long started = System.currentTimeMillis();
        List<String> lines = new ArrayList<>();

        if (!binDir.isDirectory()) {
            lines.add("bin/ 目录不存在: " + binDir.getAbsolutePath());
            return new Result(false, false, 0, 0, 0, lines);
        }
        List<File> sources = collectSources(binDir);
        if (sources.isEmpty()) {
            lines.add("bin/ 里没有 .java 源文件: " + binDir.getAbsolutePath());
            return new Result(false, false, 0, 0, 0, lines);
        }

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            lines.add("当前 JVM 没有 javac（是 JRE 或裁剪过的运行时）。"
                    + "bin/ 改代码需要 JDK 21：装一个 JDK，用它的 java 启动服务端，"
                    + "或者设置 JAVA_HOME 指向 JDK。本次启动将使用 jar 内置 class。");
            return new Result(false, false, sources.size(), 0, 0, lines);
        }

        clearDirectory(outDir);
        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            lines.add("无法创建编译输出目录: " + outDir.getAbsolutePath());
            return new Result(false, true, sources.size(), 0, 0, lines);
        }

        String classpath = buildClasspath(serverRoot, pluginJar);
        List<String> options = List.of(
                "-encoding", "UTF-8",
                "-proc:none",
                "-g",
                "-nowarn",
                "-Xlint:none",
                "--release", release,
                "-classpath", classpath,
                "-sourcepath", binDir.getAbsolutePath(),
                "-d", outDir.getAbsolutePath());

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        boolean ok;
        try (StandardJavaFileManager fileManager =
                     compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            fileManager.setLocation(StandardLocation.CLASS_OUTPUT,
                    List.of(outDir));
            Iterable<? extends JavaFileObject> units =
                    fileManager.getJavaFileObjectsFromFiles(sources);
            StringWriter sink = new StringWriter();
            JavaCompiler.CompilationTask task =
                    compiler.getTask(sink, fileManager, diagnostics, options, null, units);
            ok = Boolean.TRUE.equals(task.call());
        } catch (IOException | RuntimeException ex) {
            lines.add("调用 javac 失败: " + ex);
            return new Result(false, true, sources.size(), 0,
                    System.currentTimeMillis() - started, lines);
        }

        int reported = 0;
        int total = 0;
        for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
            if (diagnostic.getKind() != Diagnostic.Kind.ERROR) {
                continue;
            }
            total++;
            if (reported++ >= MAX_REPORTED) {
                continue;
            }
            String file = diagnostic.getSource() == null
                    ? "<未知文件>"
                    : relativize(binDir, new File(diagnostic.getSource().getName()));
            lines.add(file + ":" + diagnostic.getLineNumber() + ":"
                    + diagnostic.getColumnNumber() + " 错误: "
                    + diagnostic.getMessage(Locale.ROOT));
        }
        if (total > reported) {
            lines.add("... 还有 " + (total - reported) + " 条错误未显示");
        }

        int classes = countClasses(outDir);
        long millis = System.currentTimeMillis() - started;
        if (ok && classes == 0) {
            lines.add("javac 返回成功但没产出 class 文件，检查 bin/ 是否只有空包声明");
            ok = false;
        }
        if (ok) {
            lines.add("javac 编译成功：" + sources.size() + " 个源文件 → " + classes
                    + " 个 class，用时 " + millis + " ms");
        } else if (total == 0) {
            lines.add("javac 编译失败，但没有拿到错误诊断（可能 classpath 不完整）");
        }
        return new Result(ok, true, sources.size(), classes, millis, lines);
    }

    // ------------------------------------------------------------------ 细节

    private static List<File> collectSources(File binDir) {
        List<File> sources = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(binDir.toPath())) {
            stream.filter(path -> path.toString().endsWith(".java"))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .forEach(path -> sources.add(path.toFile()));
        } catch (IOException ex) {
            return sources;
        }
        return sources;
    }

    private static int countClasses(File outDir) {
        if (!outDir.isDirectory()) {
            return 0;
        }
        try (Stream<Path> stream = Files.walk(outDir.toPath())) {
            return (int) stream.filter(path -> path.toString().endsWith(".class"))
                    .filter(Files::isRegularFile)
                    .count();
        } catch (IOException ex) {
            return 0;
        }
    }

    private static void clearDirectory(File dir) {
        if (!dir.isDirectory()) {
            return;
        }
        try (Stream<Path> stream = Files.walk(dir.toPath())) {
            stream.sorted(Comparator.reverseOrder())
                    .filter(path -> !path.equals(dir.toPath()))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // Windows 上偶发占用：留着也无所谓，javac 会覆盖
                        }
                    });
        } catch (IOException ignored) {
            // 清理失败继续编译，最坏情况是残留旧 class
        }
    }

    private static String relativize(File base, File file) {
        Path root = base.toPath().toAbsolutePath().normalize();
        Path target = file.toPath().toAbsolutePath().normalize();
        if (target.startsWith(root)) {
            return root.relativize(target).toString().replace('\\', '/');
        }
        return file.getName();
    }

    /**
     * 编译期 classpath。
     *
     * <p>核心代码编译依赖 Paper API 与随 jar 打进的服务端库；这些类在运行期分散在
     * 服务端 classpath、classloader 链和 {@code libraries/} 里。三处都收一遍，
     * 插件 jar 放在最后（它只提供 {@code CoreBase} 这类启动层类，以及降级用的旧 class）。</p>
     */
    private static String buildClasspath(File serverRoot, File pluginJar) {
        Set<String> entries = new LinkedHashSet<>();

        String javaClassPath = System.getProperty("java.class.path", "");
        for (String part : javaClassPath.split(File.pathSeparator)) {
            addJar(entries, new File(part));
        }

        ClassLoader loader = SourceCompiler.class.getClassLoader();
        while (loader != null) {
            if (loader instanceof URLClassLoader urlLoader) {
                for (URL url : urlLoader.getURLs()) {
                    try {
                        addJar(entries, new File(url.toURI()));
                    } catch (Exception ignored) {
                        // 非 file: URL 跳过
                    }
                }
            }
            loader = loader.getParent();
        }

        if (serverRoot != null) {
            collectJars(new File(serverRoot, "libraries"), entries);
            collectJars(new File(serverRoot, "versions"), entries);
        }
        addJar(entries, pluginJar);

        return String.join(File.pathSeparator, entries);
    }

    private static void collectJars(File dir, Set<String> entries) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        try (Stream<Path> stream = Files.walk(dir.toPath())) {
            stream.filter(path -> path.toString().endsWith(".jar"))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .forEach(path -> addJar(entries, path.toFile()));
        } catch (IOException ignored) {
            // 目录读不了就少几个依赖，javac 会给出明确缺包错误
        }
    }

    private static void addJar(Set<String> entries, File file) {
        if (file == null || !file.isFile()) {
            return;
        }
        entries.add(file.getAbsolutePath());
    }
}
