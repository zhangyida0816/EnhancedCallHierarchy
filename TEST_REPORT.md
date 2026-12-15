# Enhanced Call Hierarchy 1.0.1 验收记录

2026-12-15。Windows，IntelliJ IDEA Community 2024.2.1（IC-242.21829.142），Java 8 PSI 测试项目，插件运行环境 JBR 21.0.3。安装包为 [EnhancedCallHierarchy-1.0.1.zip](https://github.com/zhangyida0816/EnhancedCallHierarchy/releases/download/v1.0.1/EnhancedCallHierarchy-1.0.1.zip)，44,988 字节。SHA-256 为 `F7E200C98F07D3FD70473D4CFCA0D495E5B138D55F44B82158B9570ED91A5E80`。

## 审查问题复测

| 审查项 | 验证结果 |
|---|---|
| 01 接口反查继承实现 | 通过。Contract.run 的增强结果包含 Base 变量和 Member 变量的调用，排除无关的 Outside。另测泛型父类跨两层继承。 |
| 02 省略 this | 通过。兄弟类中 run() 与 this.run() 均在增强模式排除，在完整模式为同族。另测内部类外层调用、Lambda、显式 super。 |
| 03 泛型冲突 | 通过。Box&lt;Integer&gt; 不再被当作 Box&lt;String&gt; 实现的可达调用。通配符、具体上界和原始类型补充用例通过。 |
| 04 中途取消 | 通过。每轮在首个子节点标记写入后触发取消，连续三轮均只剩根标记，根未缓存半成品。重试得到两个子节点和三条标记。 |
| 05 修改后的已展开节点 | 通过。删除调用者后原生缓存仍可能保留一行，版本检查已立即返回过期，工具栏更新时提示刷新。刷新重建后为零行。 |
| 06 开关及标签模式 | 通过。关闭开关时重建旧页得到原生调用树，重新开启后显示标准模式，能再次选择完整模式并建立相应树。项目偏好保留。 |
| 07 界面测试编译 | 通过。修正基类导入和 getCharSequence 的参数。两项 Swing 组件测试已加入常规测试和安装包验证。 |

## 1.0.1 构建与核验

- Gradle 8.10.2 离线执行 verifyPluginProjectConfiguration、buildPlugin 和 test 成功。[31 项测试](review-1.0.1/baseline.txt)全部通过，无跳过。初轮泛型断言失败，修正后重新完成全套验证。
- [安装包测试脚本](tools/Test-Distribution.ps1) 直接从 ZIP 提取 JAR。无插件的 JVM 对照 1/1，加载 JAR 的 JVM 31/31。原审查脚本用 -Zip 指向新包，7/7 通过，旧版为 1/7。这些测试存在重叠，不能累加为独立覆盖项。
- 双模块合成规模用例生成 1,000 个调用类。安装包实测增强首层 900 个调用者，786.4 ms，下一层 1 个，144.4 ms，完整首层 1,000 个，118.8 ms，限定根模块为 0。单次顺序执行，含缓存预热差异，不含界面绘制和建索引时间。
- Plugin Verifier 1.384 离线验证。第一次未指定目标运行时，本机 JAVA_HOME 为 Java 17，报告缺少 Java 21 的 List.getFirst 和 LinkedHashMap.pollFirstEntry。指定 -runtime-dir 为目标 JBR 21.0.3 后，同一 ZIP 的兼容性结论为 Compatible。业务项目可以使用 JDK 8，插件本身需由 IDEA 的 Java 21 运行时加载。
- 本轮没有在用户正式 IDEA 安装插件、操作真实业务项目、执行桌面 GUI 全流程或做长时内存压力测试。开关、工具栏与导航均按测试框架的断言范围计。源码修改后需要手动刷新，不自动重新查询整棵树。原始类型和无法确定实参的泛型仍按候选处理。

---

# 1.0.0 历史验收记录

2026-12-15，Windows 11 x64。只用合成样例，未打开业务项目。范围是 Windows 社区版，不能据此推断其他 IDE 或真实业务工程已通过验收。

## 环境和复现

- IntelliJ IDEA Community Edition 2024.2.1，product-info.json、build.txt、runIde 启动日志均为 IC-242.21829.142。SDK 来自 JetBrains Maven 仓库的 ideaIC-2024.2.1.zip。
- Gradle 8.10.2，Wrapper 8.10.2，IntelliJ Platform Gradle Plugin 2.2.1，Temurin 21.0.12，沙箱运行时 JBR 21.0.3+13-b509.11，Plugin Verifier 1.384。Gradle 任务使用工程内独立缓存。
- 轻量测试使用 LightJavaCodeInsightFixtureTestCase.JAVA_8，双模块测试使用 JavaModuleTestCase 和 JDK_1_8 语言级别。样例另用本机 Corretto 1.8.0_514 的 javac 编译成功。GUI 先在未指定 SDK 的 Java 8 空工程测试，再在合成项目中选择该本地 Corretto 并完成索引，重新触发原生快捷键。未更改用户业务工程 JDK。
- 已准备相同 SDK 和缓存的本工作目录可用以下 PowerShell 命令。首次在其他机器构建时请按 README 配置并去掉 --offline。

```powershell
$env:JAVA_HOME = "$HOME\.jdks\temurin-21.0.12"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$env:GRADLE_USER_HOME = "$pwd\.sdk\gradle-home"
.\gradlew.bat test verifyPluginProjectConfiguration buildPlugin verifyPlugin --continue --offline
.\gradlew.bat runIde --offline "-PdemoPath=$pwd\.sdk\demo"
```

1.0.0 Verifier 结论

## 发布包实测

Gradle 最终运行结果为 **BUILD SUCCESSFUL**。verifyPluginProjectConfiguration 通过，buildPlugin 完成，Plugin Verifier 1.384 针对本次 ZIP 和 **IC-242.21829.142** 的判定为 **Compatible**。最终报告没有列出兼容性错误或已弃用 API 用法。声明区间 242～242.* 仅表示安装版本边界；实测仅覆盖上述社区版构建，未测 Ultimate。

- 产物为 `build/distributions/EnhancedCallHierarchy-1.0.0.zip`，41,562 字节。SHA-256 为 `942A295E665954C27F0CD6E729EA76C8F2DD92E78D218D59EA901E4904627934`。ZIP 和内部 JAR 均通过 CRC 检查，JAR 与 Gradle 生成文件逐字节一致。ZIP 结构为 EnhancedCallHierarchy/lib/EnhancedCallHierarchy-1.0.0.jar，内有 21 个 class、plugin.xml 和中英文资源。
- Gradle 自动化共 20 项通过，0 失败、0 错误、0 跳过。SearchTest 9 项，TreeTest 6 项，NativeTest 3 项，ScaleTest 和 BaselineTest 各 1 项。最终一次 Gradle 运行的双模块首层、次层和完整查询分别为 500.2、173.1 和 179.1 毫秒。
- 另执行 `.\tools\Test-Distribution.ps1`。脚本将 ZIP 解到新的 build 子目录，仅编译测试源码。先以原生 SDK 类路径运行 1 项基准，再将解包所得 JAR 加入独立 JVM 的测试类路径，不使用插件 main classes 或源码资源目录。基准通过，JAR 的 20 项全部通过，双模块耗时分别为 562.3、176.6 和 149.1 毫秒。此方法检验 ZIP 内的代码和资源，不模拟安装对话框。
- 复测脚本接受 -IdeaHome、-JbrHome、-GradleHome 和 -Zip 参数，对应官方 IC 2024.2.1 SDK、Windows x64 JBR 21.0.3-b509.11、Gradle 8.10.2 发行版和安装包。工作区本机默认路径已准备；另一个环境需要先准备这些依赖。测试进程使用 JDK 21，Windows 需允许 Java Preferences 正常初始化。

## 测试矩阵

| 项目 | 实测证据与边界 |
| --- | --- |
| TC-01 入口 | Windows runIde 编辑器实按 Ctrl + Alt + H，原生“层次结构”页出现 Scope 和三项中文模式菜单。NativeTest 断言原动作类型、Keymap、HierarchyGroup 注册和真实 Provider 顺序。SDK 的 LangActions.xml 将该组置于 GoToMenu。未逐项点击 Navigate 菜单。 |
| TC-02 标准 | 单独 JVM 从类路径排除插件，输出只含 JavaCallHierarchyProvider，Sample.caller 的引用偏移为 48、53，原生计数 2。加载插件后 NativeTest 对同一根与 All 范围比较原生 CallerMethodsTreeStructure 和标准模式的实际引用、文本和导航能力。字段返回原生浏览器。未对全部作用域做卸载前后逐项比对。 |
| TC-03～08 | SearchTest 核验 ServiceA、MidService、RootService、LoginAction、Dispatcher、Entry、兄弟实现与重载。GUI 从 work 向上展开 LoginAction 后可见 Dispatcher、Entry.login 和 Entry.other，完整新增 OtherAction.execute 与 DirectCaller.sibling，标为“同族”，增强排除。这个样例原生标准模式也能找到 LoginAction。 |
| TC-09～15 | SearchTest 覆盖抽象类、多级重写、继承实现和真正覆盖、泛型、上界、协变、菱形、静态隐藏、private、final、显式构造、super、Interface.super 及同一类的两个接口。 |
| TC-16～20 | 实测原生计数 2，双击 DirectCaller.direct 定位 Scenario.java 第 26 行。TreeTest 调用 navigate 并校验文件打开，断言自递归、环与汇聚分支。SearchTest 覆盖方法引用、Lambda、匿名类、字段和初始化块、注释、Javadoc 及字符串。未单独实按 Enter、F4、上一处或下一处，静态 import 未单列测试。 |
| TC-21 Scope | 已断言 All、This Class、This Module、Production、Test 和文件型 Named Scope；Test 对纯生产文件返回 0。双模块验证依赖模块调用者在 All 内、根模块外。未测专有 Scope 提供器、真实测试源目录中的正例及 Maven、Gradle 重导入。 |
| TC-22～25 交互 | GUI 标准→增强→完整，原页保持展开路径。向下禁用，切回向上恢复。树上选择 LoginAction 再按 Ctrl + Alt + H，根变为 execute，模式保留。固定 execute 页，第二页 work 切回增强后第一页仍为完整。自动化另测快速连续切换、标签独立、传递、开关及 XML 往返。未单独实点排序、折叠、手动刷新或跨 IDE 重启验证。 |
| TC-26～27 生命周期 | 自动化删除调用类、旧树展开提示和新树重建；取消时不缓存空结果；索引状态提示与退出后新树重试。GUI 选择 JDK 时原生视图出现索引等待提示，索引后恢复。未做根删除、重命名、导入、频繁修改、活动搜索中关闭项目和泄漏分析的完整组合。 |
| TC-28 规模与上限 | 双模块合成工程与下文记录。另测深度、引用、调用者和关系预算及截断提示。未做长时稳定性、极端内存、峰值堆、UI 事件延迟或 OOM 证明。 |
| TC-29 证据 | 断言同节点直接 2、多态 1、同族 1 及祖先候选路径，GUI 看到多态、同族、候选路径标识。未逐项验证悬停文案、浅色主题、Classic UI、HiDPI 和英文 UI。 |
| TC-30 恢复 | 断言关闭插件功能后新建原生浏览器，另测不含插件的独立 JVM。未在 Windows 用户安装中点选 Install Plugin from Disk，也未执行真实卸载重启。 |

## 规模与时延

ScaleTest 在临时目录生成两个 Java 模块。核心模块含接口、目标实现和兄弟实现。调用模块 50 个文件，共 1,000 个调用类，每类还有一层 entry。索引完成后，以实现方法为根，增强模式查出 900 个调用者，单个子节点再展开为 1 个，完整模式查出 1,000 个，限定根模块为 0。独立运行一次分别耗时 1926.4、536.8、313.8 毫秒。前后顺序会预热 JVM 和 PSI，不能比较模式绝对快慢。这是构造查询结果与描述符的时间，不包含项目索引和窗口绘制时间。

## 已处理的问题及剩余范围

- Gradle 的基础测试框架缺少 Java fixture，改用目标 SDK 的 testFramework.jar。导航测试原先读取尚未配置的 fixture 文件，已改为检查 FileEditorManager 打开的实际文件。双模块样例最初包路径和源根不一致，修正后增加类型解析前置断言。
- 原型 Verifier 报旧 ComboBoxAction 重载已弃用，已改为双参数重载。连续切换复现原生异步根未加载导致 storePaths 空指针，随后为刷新增加根就绪检查与延迟合并。早期失败记录不视为通过。
- runIde 的交互结果来自集成构建。此后修复快速切换、补充完整模式精确接收者和 super 的同族候选、修改失效提示，并把试验版工作区持久化迁到 IDE 本地非漫游设置。最终包以自动化和 Verifier 结果为准，未对每一项改动重新执行 GUI。初次启动沙箱的 SDK 检测和 WSL 探测有平台警告，未在交互日志中发现本插件的错误栈。
- 不含 P2 专项解析、导出或包名过滤。完整模式包含可能不经过根方法的分支。其他边界与未覆盖场景见 [设计说明](DESIGN.md)。
