# Enhanced Call Hierarchy 1.0.3 验收记录

2026-12-21 · Windows · IntelliJ IDEA Community 2024.2.1（IC-242.21829.142）· JBR 21.0.3 · Java 8 合成工程

安装包 `EnhancedCallHierarchy-1.0.3.zip`，55,055 字节。SHA-256 为 `642b5cf20155400200b63921ddf9e38cf854c5f183a7cdd0bb13c6e50ea7054c`。以下结果限于本版及本次测试环境。文末保留早期版本的独立记录。

## 桌面复测

将该 ZIP 展开到独立插件目录，使用本地 242 SDK、JBR 和 runIde 测试配置启动真实 Windows IDEA。第四次启动使用 IDEA 安装器从交付 ZIP 解出的 JAR。日志确认启用时加载 1.0.3。工程使用合成 Java 8 代码，包含两个模块、生产根和测试根。四个进程均正常退出。

| 验收操作 | 观察到的结果 |
| --- | --- |
| 原生快捷键和菜单 | 在第 6 行 ServiceA.work 上按 Ctrl + Alt + H 打开 Hierarchy。菜单“导航 → 调用层次结构”显示同一按键，点击后在原工具窗口打开 work。模式框位于作用域旁。 |
| 标准、增强、完整 | 首次为标准模式。Production 下可见 DirectCaller.direct（两处）与 LoginAction.execute。切换增强后，沿 LoginAction 展开到 Dispatcher.dispatch，再到 Entry.login 和 Entry.other。完整模式增加 DirectCaller.sibling 和 OtherAction.execute 两个同族调用。多态及同族路径继续上溯时可见候选标记。 |
| 原生工具栏和导航 | 验证字母排序、刷新、折叠和展开。双击 direct 定位第 26 行并高亮两个位置，F4 定位第 14 行，Enter 定位第 20 行。切到被调用方后模式框禁用。切回调用方后恢复完整模式。 |
| 作用域 | ServiceA.work 完整模式下，Production 为 4 个调用者，Tests 只有 OnlyTest.check，All 合计 5 个。切回标准模式为 3 个。Probe.run 完整模式下，All、This Module、This Class、OnlyTest 分别为 4、3、1、0 个直接子节点。模块过滤掉 OtherModule.invoke，类范围仅留 Probe.local。保留 OnlyTest 再从 ServiceA.work 打开，仅见 OnlyTest.check。 |
| 混合调用与字段 | Uses.mixed 在增强模式聚合 3 处，完整模式聚合 4 处，后者为直接 2、多态 1、同族 1。展开后 Uses.outer 标注候选路径，Uses.delayed 显示延迟 1。字段 flag 使用原生页面，无模式框。 |
| 重设根、标签和重启 | 在 LoginAction.execute 节点按 Ctrl + Alt + H，以该方法为根并保留完整模式。固定 execute 后从菜单打开 work，新页继承完整模式。将 work 切回标准再切增强，execute 仍为完整模式。关闭后配置为 ENHANCED，重启后快捷键直接恢复增强模式，All 为 3 个调用者。 |
| 禁用后恢复 | 在独立配置副本的 disabled_plugins.txt 中禁用插件，保留同一份插件 JAR，重启后日志确认禁用。Ctrl + Alt + H 仍可用，模式框和分类消失。All 显示与标准模式一致的 3 行及两处 direct 引用。 |

## 1.0.2 审查问题回归

[原始审查用例](review-1.0.2/REVIEW.md)保留原样。现行套件位于 [integration](src/test/java/local/callhierarchy/integration)。以方法体、可达调用者、标识、引用数和实际编辑器偏移判定。

- 跨包独立同签名方法不再扩散到无关接口。同包中间类重写并提升可见性、合法的父类强制转换调用有正例。
- 匿名类创建正确命中目标构造器，覆盖重载和嵌套创建。两个模式均可从 Base.f 展开到 Item、create、entry。双层接口适配场景均可连续展开到 call、dispatch、entry。
- 非绑定实例方法引用考虑函数式接口的接收者参数，兄弟实现仅作同族候选。保留绑定对象引用、延迟标记、合法泛型、通配符和多维数组对照。
- 多行匿名类实参的分组锚点仍指向外层创建表达式。原审查脚本直接比较节点锚点或使用未持有该树的浏览器。现行测试使用持有这棵树的浏览器，分别核对节点导航、occurrence 的 PSI 和编辑器光标，确保指向真实调用行及正确的上游。未将旧脚本笼统计为全通过。
- 对整树仅余两个位置时的重入展开、取消回滚和重试执行断言。重入属于受控模拟，未证明原生调度一定发生这种交错。

旧脚本对本版 ZIP 的结果分别为 Audit 19/19、Modules 1/1、Stability 24/25、Browser 1/2。两条未通过的断言为 testOccurrenceAnchor 和 testEditorOffsets，都要求第 4 行，却从分组节点或另一浏览器读到第 3 行。原生节点需要外层 new 才能识别上游方法，直接读取内部锚点的其他插件仍可能看到第 3 行。对用户操作另做了验证，当前浏览器通过 getOpenFileElementFromDescriptor 返回实参中的调用点。BrowserTest.testNativeOccurrenceRoundTrip 使用实际挂载的异步树，依次执行下一处、下一处、上一处，经过 caller、entry 回到 caller，往返时编辑器均定位在偏移 128。旧断言未计入现行套件通过数。

## 构建和安装包验证

| 检查 | 结果 |
| --- | --- |
| Gradle 8.10.2、JDK 21、目标 SDK | 离线 test、verifyPluginProjectConfiguration、buildPlugin 成功。最终套件 94 项，失败、错误、跳过均为 0。增加最后一项往返测试后重新执行了 test。 |
| 安装器和无插件对照 | 独立进程 2/2。IDEA 读取描述、识别根目录并解包 57,967 字节的 JAR。无插件和启用后标准模式均显示 Sample.caller 的两处引用，偏移 48、53。插件注册 JAVA 层次结构提供器，沿用原快捷键。 |
| 交付 ZIP | 从安装器解出的 JAR 运行现行套件 94/94。与源码测试存在重合，不相加。检查 ZIP、JAR 的 CRC、描述及资源，24 个类与 Gradle 输出及独立 javac 编译字节一致。 |
| Plugin Verifier 1.384 | 本地 IC-242.21829.142 返回 Compatible，下载量 0 B。 |
| Corretto 1.8.0_514 | 编译 5 个场景文件和运行时对照，另编译 25 组共 30 个审查样例文件。执行方法引用、this/super、匿名实参和两条多级调用栈对照。 |

## 压力测试和适用范围

同一安装包的 JAR 在 1 GiB 堆、两个模块、1,000 个调用者的合成场景交替运行增强与完整模式 30,000 轮，每轮检查 900 或 1,000 行，累计约 2,850 万行。3,000 次取消均被处理，未观察到内存溢出。耗时 1,482.3 秒，查询中位数 44.5 ms、P95 为 78.7 ms、最长 1,528.8 ms。首末轮回收后堆占用 86 和 87 MiB，采样峰值 249 MiB。测试定期请求垃圾回收，采样值不能代表瞬时最高值。该轮运行时有 93 项测试，后加的导航测试另在交付 JAR 上通过。

详见 [测试摘要](review-1.0.3/results.txt)、[采样数据](review-1.0.3/soak.csv)及 [Java 8 样例](src/test/testData/java8)。运行方法见 [README](README.md)。

建议在本次实际验证的 Windows IDEA Community 2024.2.1 环境使用，日常上溯优先增强模式。完整模式会展示可能绕过目标的同族调用。静态分析不能确定运行时注入和反射。性能数据衡量查询，未测真实业务仓库或桌面事件线程的最长停顿，不能据此保证任意工程无卡顿、无泄漏。

本次未在设置界面逐步点击从磁盘安装及卸载，未验证热卸载。未覆盖 242.* 的每个构建、Ultimate、其他系统、第三方插件组合和全部语言环境。插件分析使用本地索引，未对 IDEA 整体抓包。未改动正式 IDE、业务代码或公开发布版本。

---

# Enhanced Call Hierarchy 1.0.2 修复与验收记录

2026-12-16，Windows，IntelliJ IDEA Community 2024.2.1（IC-242.21829.142），JBR 21.0.3。安装文件为 `EnhancedCallHierarchy-1.0.2.zip`，50,467 字节。SHA-256 为 `7ce232a4f9695649d68d8a7afcdb2d7ae5d77aa8152590874f9f60d65d17b96a`。

## 第二轮审查复测

[原始审查报告](review-1.0.1/REVIEW.md)记录了 1.0.1 的行为。1.0.2 保留原始脚本，并将加强后的 [25 项用例](src/test/java/local/callhierarchy/integration/AuditTest.java) 加入常规回归。

| 审查问题 | 1.0.2 验证结果 |
| --- | --- |
| 命名作用域变更 | 删除或同名替换作用域后，旧树提示变化且不出现范围外调用。使用已删除的名字新建树也不会自动查询 All。测试通过平台管理器执行。命名作用域之间可相互引用，任意命名规则变化都会使自定义范围的旧树要求刷新。 |
| 匿名类构造实参 | 原生节点显示 call，能继续展开 up，节点可导航。隐式和显式 this 对兄弟实现的分类一致。双层匿名类实参中的 Lambda 保留延迟标记，循环路径终止。 |
| 向上转型 | 对已覆盖目标的 final 子类，转型后的 this 和 new 调用只在完整模式标为同族。直接 super 和普通父类变量分别保留直接和多态分类。不同重载不混入。 |
| 链式上界和交叉类型 | 链式上界、单层上界和交叉类型的兄弟类调用均从增强模式排除。 |
| 泛型固定位置 | 固定参数冲突被排除，未知参数、重复变量、嵌套类型和双向通配符有正反例覆盖。 |
| 整树额度 | 用反射将整树额度调至只剩 1 个，同一调用者两处引用保留目标直接调用，完整模式另显示截断提示。 |
| 接口默认方法 | 采用方法体语义。显式接口 super 直达目标，继承默认实现的确切实例可命中，已覆盖目标的实现仅在完整模式显示同族。抽象接口按契约分析。 |
| 深层重写性能 | 40 层重写链在 240 次关系预算下查到两端，预算 50 时提示截断且保留目标的直接调用。 |
| 界面锁竞争 | 在标记写入钩子中断言未持有缓存锁。连续 3 次中途取消均回滚，重试成功。未测量高并发下的界面延迟。 |
| 无根刷新 | Swing 组件测试模拟超过 5 秒，确认计时器停止、允许重新发起等待、销毁后不再重试。未模拟真实机器长时间失去响应。 |

## 执行记录

- Gradle 8.10.2 使用本地 SDK 离线运行 `test verifyPluginProjectConfiguration buildPlugin --continue`，构建成功。JUnit XML 合计 56 项，0 失败、0 错误、0 跳过。初次试跑受 Windows 注册表权限限制，改为在独立目录运行 IDEA 测试。中间版本曾误放行一个泛型接口上界，已修复并重跑。
- 运行 `./tools/Test-Distribution.ps1`，仅加载解包后的 JAR。原生对照 1/1，带插件 56/56。再执行 `./review-1.0.1/Run-Audit.ps1 -Zip build/distributions/EnhancedCallHierarchy-1.0.2.zip`，原始审查用例 19/19。测试有重叠，未累加。ZIP 和 JAR 的 CRC 正常，23 个 class 均与编译输出逐字节一致。
- Plugin Verifier 1.384 离线执行 check-plugin，明确指定本地 JBR 21.0.3 和 IC-242.21829.142，结果为 **Compatible**。声明安装范围仍是 242 到 242.*。
- Corretto 1.8.0_514 编译了 Java 8 示例及 [派发对照程序](review-1.0.1/DispatchOracle.java)。对照程序全部断言通过，匿名类实参栈为 f ← call ← up。
- 安装包双模块 1,000 个调用类的合成测试中，增强首层 576.7 ms、展开下一级 196.4 ms、完整首层 140.8 ms。顺序运行有预热差异，耗时不含窗口绘制和首次索引。

本轮没有重新执行桌面安装、卸载、快捷键输入等人工 GUI 全流程，未测试 Ultimate、真实业务工程或长时间堆压力。历史版本的实测记录仅供对照。

---

## Enhanced Call Hierarchy 1.0.1 历史验收记录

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
