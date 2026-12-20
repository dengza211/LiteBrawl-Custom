# LiteBrawl 扩展示例

扩展 JAR 放入 `plugins/LiteBrawl-Custom/extensions/`，启动时自动加载；
使用 `/lbc extension list` 查看。

```powershell
javac -encoding UTF-8 -cp "LiteBrawl-Custom-1.1.6-Release.jar" -d build `
  src/com/example/litebrawl/ExampleExtension.java
jar --create --file LiteBrawl-Custom-Example-1.0.0.jar `
  -C build . -C . litebrawl-extension.yml
```

扩展代码拥有与普通 Bukkit 插件相同的 JVM 权限，只安装可信来源的 JAR。
