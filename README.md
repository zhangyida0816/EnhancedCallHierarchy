# Enhanced Call Hierarchy 1.0.1

用于 IntelliJ IDEA 2024.2.1 的 Java 调用者分析插件。基线为 Windows 社区版 IC-242.21829.142，声明兼容 242 到 242.*。其他构建和 Ultimate 版的验证状态见 [测试记录](TEST_REPORT.md)。

[下载 1.0.1 安装包和 SHA-256 校验文件](https://github.com/zhangyida0816/EnhancedCallHierarchy/releases/tag/v1.0.1) · [已知问题和复现测试](review-1.0.1/REVIEW.md)

> 1.0.1 存在 6 项已复现问题。修改或删除自定义作用域后，请重新选择作用域并重建调用树。匿名类构造实参可能漏查上游，部分转型和泛型调用可能误报。整树达到上限时，完整模式可能遗漏直接调用。

## 安装和使用

1. 在 Settings → Plugins → 齿轮菜单 → **Install Plugin from Disk…** 中选择 [EnhancedCallHierarchy-1.0.1.zip](https://github.com/zhangyida0816/EnhancedCallHierarchy/releases/download/v1.0.1/EnhancedCallHierarchy-1.0.1.zip)，无需解压。与 1.0.0 使用相同插件 ID，可直接升级。保持内置 Java 插件启用，按 IDE 提示重启。
2. 打开 Java 项目并等待索引完成。在 Java 方法定义名上按原生 **Ctrl + Alt + H**，或选择 Navigate → Call Hierarchy。使用自定义 Keymap 时沿用其原生绑定。
3. 在原生 Hierarchy 页的 Scope 旁选模式。窗口过窄时请拉宽或查看工具栏的溢出菜单。首次默认标准模式。模式按项目记忆，每个已打开标签单独保存快照。
4. 展开调用者，双击或用原生导航查看调用位置。选中节点再按同一快捷键，可以该方法为新根。向下视图使用原生查询，禁用模式选择。字段仍走原生浏览器。
5. 设置入口为 Settings → Tools → Enhanced Call Hierarchy。关闭增强后重新打开调用层次即可使用原生浏览器。已有增强页面在关闭开关后刷新会切回标准模式。重新启用后可在该页重选模式，新建页沿用项目上次选择。修改上限后刷新。卸载时在 Plugins → Installed 中找到本插件，选择 Uninstall，重启 IDEA。

| 模式 | 适用场景和边界 |
| --- | --- |
| 标准模式 Standard | IDEA 原生查询，用于核对原有结果。 |
| 增强模式 Enhanced | 沿每一级的接口、抽象类、父类及可兼容实现查找真实引用。排除可确定属于其他实现的调用。 |
| 完整模式 Full | 先查增强结果，再补同族其他实现的调用点。用于影响面评估，路径可能完全不经过目标。 |

**如何读树**　直接绑定不加标签。可重写的开放方法即使静态解析到自身也可能标为“多态”。“同族”表示仅有契约关联。“候选路径”表示此前存在不确定派发、同族边或延迟执行。“延迟”包括方法引用和 Lambda。混合节点逐类计数。悬停查看静态来源。循环节点可以导航，但停止展开。

[Java 8 样例](src/test/testData/java8/src/demo/Scenario.java) 可复制到空项目的源码根下的 demo 包中。以 ServiceA.work 为根，增强模式应出现 LoginAction.execute 和 DirectCaller.direct，后者有两处调用。继续展开 LoginAction 可见 Dispatcher.dispatch 以及 Entry.login、Entry.other。由于没有跨方法实参跟踪，这两条路径都不能证明运行时会进入 ServiceA。完整模式额外显示 OtherAction.execute 和 DirectCaller.sibling。

**关于 this**　省略 this 和显式使用 this 按同一接收者分析。子类未重写时，调用可能进入父类实现。如果子类已重写，查询父类方法时该子类对自己的调用只能作为完整模式的同族候选。显式 super 调用到目标方法体时算直接调用。不要仅凭多态标识推断项目里存在几个实现。

## 大项目

先限定 Scope，再使用增强模式。根类与根模块在整个查询中保持不变。默认每条路径最多 50 层，每节点最多 1,000 个调用者、检查 20,000 个引用、处理 2,000 次方法族关系，单页 LRU 最多 256 项并受 30,000 个检查引用的权重限制。另有整树引用保留预算，默认 60,000。达到上限会插入提示行。整树预算耗尽时缩小范围并刷新。模式切换、刷新或关闭标签可终止旧查询。

平台在索引期间可能暂时隐藏调用树。索引完成后可以刷新。编辑或重导入后请刷新已有树；根方法删除后重新选取方法。一次搜索结果仅反映当前可解析的 Java PSI，动态代理、反射字符串、AOP、RPC、配置映射和跨语言调用不在分析范围内。

## 构建

开发机使用 Java 21，业务工程仍可使用 JDK 1.8。工程含 Gradle 8.10.2 Wrapper，IntelliJ Platform Gradle Plugin 2.2.1，Plugin Verifier 1.384。首次获取构建依赖需要联网。插件本身只使用本地 IDE 服务。

```powershell
# 在工程目录运行，JAVA_HOME 指向 JDK 21
.\gradlew.bat clean test
.\gradlew.bat verifyPluginProjectConfiguration buildPlugin verifyPlugin
.\gradlew.bat runIde
```

可把 JetBrains 发布的 IC 2024.2.1 SDK 解压到工程内的 `.sdk/idea`（该层应有 product-info.json），或给上述命令追加 `-PideaHome="D:\path\to\idea"`。本次按本地 SDK 方式构建，Verifier 使用同一 SDK。未提供本地 SDK 时构建脚本会尝试下载 IC 2024.2.1。已缓存完整依赖时可追加 `--offline`，Verifier 自身的文档检查可能仍会尝试访问 JetBrains 站点。可用 `-PdemoPath="D:\path\to\sample"` 让 runIde 打开指定合成工程。

安装包位于 `build/distributions/`，执行 clean 会清除旧产物。自动化测试报告位于 `build/reports/tests/test/index.html`。接入细节及限制见 [设计说明](DESIGN.md) 和 [验收记录](TEST_REPORT.md)。
