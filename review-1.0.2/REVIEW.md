# Enhanced Call Hierarchy 1.0.2 稳定版审查

2026-12-16 · Windows · IC-242.21829.142 · JBR 21.0.3 · Java 8

**结论为暂缓稳定版发布。** 按需求第 9.3 节，核心算法测试应全部通过，P0 功能应有验证记录。已确认 5 类查询或导航问题，还有 1 项预算交错风险。前两项能直接污染一条调用链或隐藏真实入口，足以阻止稳定版发布。

## 主要问题

### 1. 高优先级，跨包无重写关系的方法被并入同一方法族

[MethodFamily.java 第 78、85–97、126–127 行](../src/main/java/local/callhierarchy/engine/MethodFamily.java#L85) · [最小用例](StabilityTest.java#L64) · [接口扩散用例](StabilityTest.java#L291) · FR-04、FR-05、TC-08

包 a 的 Base 声明包可见 f()，包 b 的 Sub extends a.Base 声明 public f()。两者没有重写关系，PSI 返回的父方法数为 0。查询 Base.f 时，1.0.1 完整模式仅返回 base，1.0.2 还返回 sub。如果 Sub 同时实现另一个接口 I，完整模式还会加入 via(I) 及另一实现的 extra()。把 Base.f 换成包可见抽象方法后，两版增强模式均误收 sub。

完整模式检查继承类时，按签名找出的 actual 可直接进入 addWithParents。需要先验证真实 Java 覆盖关系，保留“继承的公开实现满足新接口”这一独立规则，且不能让不合法的候选继续向其他接口扩展。建议对公开、受保护、包可见、跨包再继承和新接口组合补测。

### 2. 高优先级，匿名子类实例化遗漏真实构造器调用

[CallerSearch.java 第 88–105 行](../src/main/java/local/callhierarchy/engine/CallerSearch.java#L88) · [构造器对照](StabilityTest.java#L46) · FR-04、FR-09、TC-13、TC-19

查询 Item(int) 时，普通 new Item(1) 和匿名子类 new Item(2){} 均被平台引用搜索命中。原生层次给出两行。第二个类引用的父节点是 PsiAnonymousClass，插件在 accept 中直接返回，增强和完整模式均只留下 normal，没有截断或解析失败提示。即使允许把匿名类当作上游边界，仍然少了一处真实引用。两版均复现。

建议从匿名类基类引用回到对应的 PsiNewExpression，解析真实构造器、校验重载，保留导航和所属方法。已有针对 new Item(f()){} 中参数 f() 的修复不能覆盖此问题。

### 3. 中优先级，非绑定方法引用误报兄弟实现

[CallerSearch.java 第 155–176 行](../src/main/java/local/callhierarchy/engine/CallerSearch.java#L155) · [显式类型和目标函数签名用例](StabilityTest.java#L164) · TC-07、TC-19

Left 与 Right 是兄弟类，只有 Left 重写 Base.f。查询 Left.f 时，Right::f 和赋给 Action<Right> 的 Base::f 都被两种模式标为多态。合法的 Action<Base> 对照应保留。平台实测 Right::f 的限定表达式类型和 getQualifierType() 均为空，功能接口类型为 Action<Right>。当前逻辑在类型为空时放行。

建议先区分类名限定与对象绑定，再解析类引用和泛型替换后的函数式接口首参数。仅非绑定实例方法引用有接收者参数。已确定互斥的调用在完整模式仅作同族。

### 4. 中优先级，泛型槽位忽略类型变量边界和数组形状

[MethodFamily.java 第 242–289 行](../src/main/java/local/callhierarchy/engine/MethodFamily.java#L242) · [上下界用例](StabilityTest.java#L78) · [数组用例](StabilityTest.java#L184) · TC-11

- Impl<K extends Item> implements Api<K> 误收 Api<Other>。Other 是无关的 final 类。
- Impl implements Api<Item> 误收来自 <T extends Other> 的 Api<T>。
- ArrayImpl<T> implements Api<T[]> 误收 Api<String> 和 Api<int[]>，Api<String[]> 对照正确。

这些调用在两版增强与完整模式中均为多态。接收者本身的上界检查没有覆盖泛型槽位的约束。建议在绑定变量前后验证对应上界，递归处理数组维度、基本类型和引用成分。对确实未知的原始类型继续保守处理。

### 5. 中优先级，匿名类实参的两条导航路径位置不一致

[CallerSearch.callerAnchor](../src/main/java/local/callhierarchy/engine/CallerSearch.java#L139) · [CallerTree.java 第 155 行](../src/main/java/local/callhierarchy/integration/CallerTree.java#L155) · [编辑器复现](BrowserTest.java#L15) · FR-06、TC-16、TC-19

new Item( 位于第 3 行，调用 f() 位于第 4 行。1.0.2 的节点归属已正确改为外围 caller，代价是节点定位锚点移到 new 表达式。测试编辑器中直接调用 node.navigate(true) 到第 4 行，按 IDEA 242 原生 occurrence 的 getOpenFileElementFromDescriptor 加 PsiElementNavigatable 路径到第 3 行。1.0.1 的定位锚点在第 4 行，但归属为匿名类。此次测试调用了平台导航 API，未模拟桌面按键。

建议单独保存首个真实引用的智能指针，浏览器覆盖 occurrence 定位方法，归组和环检测沿用外围调用者。回归测试需同时断言调用者、上游以及两条导航路径。

## 需要在并发环境确认的风险

[CallerTree.java 第 142–190 行](../src/main/java/local/callhierarchy/integration/CallerTree.java#L142) · [交错用例](StabilityTest.java#L251) · TC-27、TC-28

用反射将整树额度调至剩 2 个，利用标记表写入钩子嵌套展开另一分支，使它先消耗 1 个。增强模式留下 mix 的直接调用，完整模式只显示上限提示，此时尚余 1 个额度。首次筛选后到最终提交间，剩余额度可能改变，提交失败时整批丢弃。1.0.1 在相同注入下剩余额度为 -1，旧版也有问题。建议原子预留预算或在冲突后按最新额度有界重试，保留取消回滚。

这是人为构造的重入测试。没有证明 IDEA 242 原生树的正常调度会产生同样交错，不计入上面的 5 类已确认用户功能问题。

## 验证记录

- 核对 1.0.2 源码 ZIP 内 46 个文件与工作区一致。用 Temurin 21.0.12 和本地 SDK 重新编译全部生产 Java 文件，23 个 class 与构建目录及安装包 JAR 逐字节相同。两份 ZIP 和内部 JAR 通过 CRC，SHA-256 与校验文件一致。安装包摘要为 7ce232a4f9695649d68d8a7afcdb2d7ae5d77aa8152590874f9f60d65d17b96a。
- [原有套件](baseline.txt)重新加载安装包，无插件对照 1/1，带插件 56/56。复核同一安装包已有 Plugin Verifier 1.384 记录，IC-242.21829.142 为 Compatible。本轮未重跑 Verifier。
- [新增专项用例](StabilityTest.java)在 [1.0.2](results-1.0.2.txt) 两次各 14/25 通过，[第二次](repeat.txt)失败集合相同。11 个失败断言中有 10 个对应上面 5 类问题，另 1 个为模拟交错。25 组测试片段按包隔离后，30 个文件用 Corretto javac 1.8.0_514 编译通过。
- [1.0.1 对照](results-1.0.1.txt)通过 11/25。两版共同失败 7 项。1.0.2 新失败的 4 项为跨包完整模式 2 项、定位锚点 1 项、模拟交错 1 项。1.0.2 已改善作用域删除、默认方法和转型派发等 7 项。
- [模块测试](modules.txt)通过 1/1，两个无依赖模块含同名全限定类，两个模式均只命中目标模块的调用者。[浏览器组件测试](browser.txt)通过 1/2。两个浏览器中连续切换 301 次后，一个为完整模式，另一个为增强模式，项目偏好为完整模式。导航失败与第 5 项重复，不另计缺陷。
- 标记发布时注入取消后保留数、标记数和缓存均清零。首次展开前删除范围已被拦截。双模块 1,000 个调用类的本轮增强首层、下一级、完整首层分别为 433.1、120.5、95.5 ms，顺序执行且有预热，不包含首轮索引与桌面绘制。
- 检查 Provider、快捷键、设置、作用域、缓存、资源释放、运行时依赖和本地数据处理。源码中未发现插件主动联网、修改业务源码、启动外部进程或替换快捷键的逻辑。未做网络抓包。现有局限仍包括依赖平台内部 API、超大方法族开销以及索引不完整时的保守分析。

## 发布前复验

建议先处理第 1、2 项，再修复其余已复现问题并确认预算交错可达性。保留跨包负例、匿名构造器及多行导航作为固定回归。在同一候选 ZIP 上重新验证需求第 9.3 节的桌面操作，特别是 Ctrl + Alt + H、原生导航、切换作用域、固定标签、重启记忆和卸载恢复。本轮没有在 Windows 桌面安装、卸载或重启 1.0.2，未测真实业务工程、长期堆占用、EDT 延迟或 Ultimate。其他版本历史 GUI 记录不替代本版验收。

## 复现方式

在原工程根目录运行，沿用已有 .sdk/idea、.sdk/jbr、.sdk/gradle/gradle-8.10.2 和 build/distributions。审查材料解压至工程根目录即可。以下各命令独立运行，命中失败断言的脚本会返回错误。

~~~powershell
$env:Path = "$pwd/.sdk/jbr/bin;$env:Path"
./tools/Test-Distribution.ps1
./review-1.0.2/Run-Stability.ps1
./review-1.0.2/Run-Stability.ps1 -Zip build/distributions/EnhancedCallHierarchy-1.0.1.zip
./review-1.0.2/Run-Modules.ps1
./review-1.0.2/Run-Browser.ps1
python ./review-1.0.2/Check-Java8.py "$HOME/.jdks/corretto-1.8.0_514"
~~~
