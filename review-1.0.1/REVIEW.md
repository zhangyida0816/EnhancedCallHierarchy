# Enhanced Call Hierarchy 1.0.1 第二轮代码审查

2026-12-15 · Windows · IntelliJ IDEA Community 2024.2.1，IC-242.21829.142 · JBR 21.0.3 · Java 8

**建议优先修复作用域混用和匿名类构造参数归属。** 前者扩大用户选定的分析范围，后者既能截断有效路径，也能把无关实现加入调用链。其余四项已复现问题影响特定表达式、类型边界或预算耗尽时的准确性。接口默认方法另外列为语义歧义。

## 审查对象和证据

- 插件 ID 为 `local.enhanced.call.hierarchy`。安装包 SHA-256 为 `f7e200c98f07d3fd70473d4cfca0d495e5b138d55f44b82158b9570ed91a5e80`。源码包中核对的 24 个源码、资源、测试和构建文件均与当前工作区对应文件相同。ZIP、JAR 校验通过。运行测试时只加载安装包中的插件 JAR。
- [原有测试摘录](baseline.txt) 中无插件对照 1/1、带插件 31/31 均通过，含上次修复的回归及组件测试。另加 [19 项专项测试](AuditTest.java)，9 项符合预期，10 项未满足断言。其中 9 个失败断言归为 6 项问题，另 1 个依赖默认方法的解释。不要把失败用例数当成缺陷数。
- 对比 [1.0.1 结果](results-1.0.1.txt) 和 [1.0.0 结果](results-1.0.0.txt)，两版失败用例集合相同。未发现这些问题由 1.0.1 新引入的证据。1.0.0 对照仅运行新增用例。
- 使用 Corretto 1.8.0_514 将 19 组 Java 片段分包隔离编译，共 23 个文件，全部通过。另运行 [Java 8 对照程序](DispatchOracle.java) 核对方法派发和栈帧，见 [JDK 8 输出](jdk8.txt)。运行示例是正反例校验，不能替代对所有可能运行类型的分析。

## 一、优先修复

### 1. 旧树在自定义作用域变化后静默扩大或混用范围

[CallerTree.java 第 30–46、91–106 行](../src/main/java/local/callhierarchy/integration/CallerTree.java#L30) · [删除用例](AuditTest.java#L112) · [同名修改用例](AuditTest.java#L174) · FR-07、FR-12、TC-21

1. 仅允许 Probe.java 的作用域下，先展开 Root.f，取到同文件的 inside。
2. 用平台的 NamedScopeManager 删除该范围，或同名替换成仅允许 Elsewhere.java 的规则。
3. 在原树上继续展开 inside。两种情形都得到外部文件的 outside，且 stale=false。

树只保留范围名称。每次未命中缓存时重新调用原生 getSearchScope，242 平台找不到该名称时保留初始的 All。规则同名变化也不会触发当前的 PSI 或项目根版本检查。这是旧树查询范围问题，不涉及上传代码。复现直接使用了平台作用域管理器，未实测每个 GUI 入口。

**建议**　让会话绑定作用域定义和版本。命名范围删除、改名或内容变化时清空该会话缓存并要求重新选取或刷新，不能把查不到的名称解释成 All。内置范围保持原生行为。验证多个固定页同时打开和修改同名范围的情形。

### 2. 匿名类的构造实参被当成匿名类内部代码

[CallerSearch.java 第 120、155–164 行](../src/main/java/local/callhierarchy/engine/CallerSearch.java#L120) · [CallerTree.java 第 85–87、127 行](../src/main/java/local/callhierarchy/integration/CallerTree.java#L85) · [调用者归组](AuditTest.java#L163) · [隐式接收者](AuditTest.java#L102) · FR-04、FR-09、TC-19

在 Worker.call 中执行 `new Item(f()) {}`，真实栈为 `up → call → f`。插件把 f 的调用者归为 PsiAnonymousClass，继续展开时提示字段或初始化块，漏掉 up。另一个用例在 Right 内执行 `new Left(f()) {}`。隐式 f 和显式 this.f 在 Java 8 下都调用外部实例的方法。插件只把隐式写法加入 Left.f 的增强结果。

原因是原生 getEnclosingElement 取最近的成员，implicitReceiver 也从最近的类开始。实参在外围上下文求值。匿名类方法体和初始化块才属于新实例。

**建议**　沿 PSI 父链识别匿名类构造实参，在恢复隐式 this、归组、循环判断和下一层展开时统一使用逻辑调用者，同时保留原始引用用于跳转。仅调整搜索分组仍会在下一层从原生描述符重新取到匿名类。补测嵌套匿名类和 Lambda。

## 二、其他已复现问题

### 3. 向上转型掩盖了已知的实际接收者

[CallerSearch.java 第 133–150 行](../src/main/java/local/callhierarchy/engine/CallerSearch.java#L133) · [用例](AuditTest.java#L240) · FR-04、FR-11

final Child 重写 Base.f。查询 Base.f 时，`((Base)this).f()` 和 `((Base)new Child()).f()` 均被列为多态，完整模式同样如此。Java 8 对照两处都进入 Child.f，显式 super.f 才进 Base.f。普通 Base 参数的调用仍应保留为候选。

**建议**　保留静态解析选中的方法签名，另从安全的向上转型中提取实际接收者约束，核对覆盖关系。不能直接删除所有强转再解析，这会改变重载选择。明确无法进入目标体时，增强排除，完整仅标同族。

### 4. 链式上界和交叉类型未完整参与过滤

[MethodFamily.java 第 165–181 行](../src/main/java/local/callhierarchy/engine/MethodFamily.java#L165) · [CallerSearch.java 第 145–147 行](../src/main/java/local/callhierarchy/engine/CallerSearch.java#L145) · [链式上界](AuditTest.java#L78) · [交叉类型](AuditTest.java#L90) · TC-07、TC-11

Left 与 Right 是兄弟类，只有 Left 重写 Base.f。查询 Left.f 时，单层 T extends Right 能被排除。改为 `S extends Right, T extends S` 或 `((Right & Flag)b).f()` 就误报为多态。前者显式跳过类型参数上界，后者单个 PsiClass 不能完整表达交叉约束。

**建议**　用有访问集合、预算和取消检查的遍历处理类型参数、交叉类型及捕获边界。任一必需类约束与目标矛盾即可排除。对无法证明的接口交集仍保守处理。

### 5. 泛型中一个未知实参会跳过其他固定实参的检查

[MethodFamily.java 第 192–210 行](../src/main/java/local/callhierarchy/engine/MethodFamily.java#L192) · [用例](AuditTest.java#L67) · TC-11

`final class Impl<K> implements Api<K,One>`。通过 `Api<One,Other>` 调用 f 被列入增强结果，完整模式也标多态。合法的 `Api<Other,One>` 对照正常。1.0.1 修复的单参数冲突用例仍通过，但第 198–199 行发现任意类型变量即放行整个类型。

**建议**　投影后逐个检查已固定的实参和通配符边界，保留未知位置，不能让未知 K 抹掉 One 与 Other 的冲突。增加重复变量和嵌套参数化类型用例。

### 6. 整树剩余额度不足时，同族引用挤掉直接调用

[CallerTree.java 第 109–119 行](../src/main/java/local/callhierarchy/integration/CallerTree.java#L109) · [用例](AuditTest.java#L128) · FR-05、TC-28

同一 mix 方法包含目标的直接调用和兄弟实现调用各一次。反射将 retainedSites 设置为仅剩 1 个额度，其他条件相同。增强模式返回 mix。完整模式把两处引用合成一组后整体拒绝，只返回树上限提示。按节点的普通引用预算对照通过。

**建议**　整树预算也按增强优先分配，再把剩余额度分给同族引用并合并展示。截断时保留已接受的位置、计数及明确提示。本例模拟边界，未构造真实耗尽内存的项目。

## 三、需要区分的默认方法语义

[MethodFamily.java 第 86–98 行](../src/main/java/local/callhierarchy/engine/MethodFamily.java#L86) · [默认方法用例](AuditTest.java#L43) · TC-06、TC-14

以具有 default 方法体的 Api.f 为根，已覆盖它的 final Actual 调用自身 f 和 `new Actual().f()` 都标多态。对照中二者都只执行 Actual.f。显式 Api.super.f 正确显示为直接调用，未重写的实例也能命中默认实现。

按接口契约查找，保留实现引用符合 TC-06。按具体默认方法体分析，这两处不能进入该方法体。专项断言采用后一种解释。建议保留契约检索能力并标明“实现已覆盖默认方法”，避免直接把这项当成漏报或删除合法的契约调用。

## 四、性能与生命周期风险，未实测故障

- [MethodFamily.extras](../src/main/java/local/callhierarchy/engine/MethodFamily.java#L62) 对不同声明重复深搜覆盖方法和继承类。已见过的声明可能重复遍历且未计入 spend。已有规模测试集中在 1,000 个调用类，没有覆盖深层重写网。建议按实际处理的关系计量，补深链和多接口压力测试。没有测出卡死或 OOM。
- [CallerTree 的提交与清理](../src/main/java/local/callhierarchy/integration/CallerTree.java#L140) 在同一把锁上逐项写标记、执行取消检查或回滚。工具栏失效检查、模式切换和销毁也可能等待该锁。之前复测表明取消后标记数正确，尚未量化高并发下 EDT 等待时长。
- [EnhancedBrowser.doRefresh](../src/main/java/local/callhierarchy/integration/EnhancedBrowser.java#L75) 在异步根为空时每 50 ms 重排一次，没有超时。销毁分支会停止计时器。尚未验证模型长期无根时的实际行为。

## 五、通过项和验证边界

新增通过项为继承后再次覆盖、根删除后控件禁用、未覆盖默认方法、super 方法引用、构造器引用、枚举构造、静态导入、类作用域内双向环终止、普通引用预算提示。既有 1,000 调用类双模块测试本轮耗时依次为增强首层 753.7 ms、下一级 236.6 ms、完整首层 309.3 ms。顺序执行有预热差异，时间不含窗口绘制和首次索引。

核查入口、Provider、模式切换、设置存储、作用域与失效、缓存、导航描述符、运行时依赖、构建及测试。未在插件运行代码中发现主动联网、执行外部程序、写业务源码或覆盖快捷键的逻辑。此为源码检查，未抓包。未重新做桌面安装、卸载、重启、第三方插件共存、真实业务项目或长时间堆与响应性测试。未修改正式代码和 ZIP。

## 复现

工程根目录使用本机的 .sdk/idea、.sdk/jbr、.sdk/gradle/gradle-8.10.2 和 build/distributions。原套件要求 javac 21 在 PATH 中。专项脚本只编译独立的 AuditTest.java。断言失败时脚本返回非零，日志中的 AUDIT 行记录实际值。

```powershell
$env:Path = "$pwd/.sdk/jbr/bin;$env:Path"
./tools/Test-Distribution.ps1
./review-1.0.1/Run-Audit.ps1
./review-1.0.1/Run-Audit.ps1 -Zip build/distributions/EnhancedCallHierarchy-1.0.0.zip
```
