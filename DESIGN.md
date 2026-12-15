# 242 平台接入与查询实现

## 原生接入

目标 SDK 为 IC-242.21829.142。对照 [目标版本 BrowseHierarchyActionBase](https://github.com/JetBrains/intellij-community/blob/idea/242.21829.142/platform/lang-impl/src/com/intellij/ide/hierarchy/actions/BrowseHierarchyActionBase.java)、[Java CallHierarchyBrowser](https://github.com/JetBrains/intellij-community/blob/idea/242.21829.142/java/java-impl/src/com/intellij/ide/hierarchy/call/CallHierarchyBrowser.java)、[原生刷新和重建](https://github.com/JetBrains/intellij-community/blob/idea/242.21829.142/platform/lang-impl/src/com/intellij/ide/hierarchy/HierarchyBrowserBaseEx.java) 及本地 SDK 的 idea/LangActions.xml 核实。开发规格原文保留在工作区上级目录。

- plugin.xml 仅注册 JAVA 的 callHierarchyProvider 和项目设置页。order="first" 在本次测试环境排在 JavaCallHierarchyProvider 前。没有注册快捷键、替换动作、注销扩展、修改全局状态或添加工具窗口。其他插件若同样抢占优先级仍有冲突风险。
- EnhancedProvider 继承原生目标解析与激活逻辑。对有效 Java PsiMethod 创建 EnhancedBrowser，其他情况、总开关关闭时调用原生创建方法。原生重建动作在同一 EDT 事件内先从上下文查 Provider，再创建页面。只暂存模式枚举，消费后或下一轮事件清除。
- EnhancedBrowser 继承原生浏览器。父构造函数可能调用 prependActions 与 configureTree，因此状态推迟到更新或查询时读取。保留两个原生 JTree、比较器、菜单、导航与原生动作。工具栏追加 ComboBoxAction。标准模式及向下视图交给父实现。原生刷新保存路径并根据 PSI 等价性恢复；首次异步模型还没有根时，以单次 Swing Timer 推迟刷新，连续选择共用最后的模式。跨视图时允许重建两个视图。原生恢复以调用点定位，首引用变化后可能无法恢复选择。
- CallerTree 直接继承 HierarchyTreeStructure。使用真实引用创建 final 类型的 CallHierarchyNodeDescriptor，父子关系按路径建立。原生计数从 1 开始，后续位置逐一增量并 addReference。渲染时先调用原生 renderer，再在其返回组件上附加文字、悬停说明。信息行继承 HierarchyNodeDescriptor，锚定父节点但不实现 Navigatable，避免原生路径恢复强转失败。
- 框架类位于平台 lang-impl 和 Java 实现模块，升级平台时需要重新核查 EP、构造顺序、刷新、渲染、导航与生命周期。仅在 242 系列声明兼容性。未复制平台实现代码。

## 每一级的查询

原生异步树请求子节点时，从当前节点取实际 enclosing member。若是方法，为该方法重新计算一个方法族。根类仅用于 Scope。字段和初始化块是带真实调用点的边界。路径深度从 0 计，祖先比较使用 PsiManager 等价判断。汇聚到同一方法的不同路径保留不同节点。

1. MethodFamily 用显式栈沿 findSuperMethods 查到每级父契约。静态、私有方法和构造器只查自身。对可继承的公开实现、接口或抽象方法使用 ClassInheritorsSearch 查找继承实现；用 findMethodBySuperMethod、子类上下文中的类型替换和 isSubsignature 验证契约。具体方法若已被子类覆盖，不把该子类新增的接口直接视为当前方法的实现契约。
2. CallerSearch 逐个消费 MethodReferencesSearch，在根 Scope 内再次检查 PSI。仅纳入可解析的实际 Java 调用或方法引用，按文件和引用绝对范围去重，同一调用者保留所有不同位置。每个位置保存引用、静态目标、命中声明、分类和延迟执行标志。多个等价声明重复命中同一点只保存首份来源。开放派发结合接收者、已知继承类、类型上界、显式 super、直接 new、final 等分类。不能辨别的运行时实参不作确定判断。
3. Full 先执行与 Enhanced 一样的步骤，再通过 OverridingMethodsSearch 和新发现的父契约闭合方法族。第一阶段发现的不可派发位置暂存到第二阶段再核实。两个阶段共享预算；超限标出阶段。每层都独立执行。任何不确定边向所有祖先调用者传播候选路径标志。
4. 收集器按一次查询持有原始 PSI，完成结果按树缓存。树对象身份即查询代号，模式、Scope 和限制不可变，刷新或关闭即取消并清空。缓存有数量和引用权重两种限制，淘汰最久未用结果，不缓存部分、失败或取消的查询。原生已展开节点自带缓存，另设整树引用预算 max(50000, 3 × 引用上限)。过期的已展开行需刷新重建。

## 1.0.1 审查修复

- 由接口向下识别实现时，SDK 可能只返回抽象声明。此时沿子类的类继承链按 Java 的方法签名规则核对公开实例方法，在同一个子类上下文替换两边的泛型参数。优先采纳最近的有效类声明，保留接口默认方法回退。用见证子类判断父类变量能否指向该实现。
- 对无显式限定符的实例调用，从内向外查找能提供该成员的外围实例，越过 Lambda，处理内部类外层接收者。静态方法、构造方法及 super 调用仍单独分类。以 PsiType 区分接收者缓存项。将具体实现投影到相应参数化父类型后比较可赋值性。对通配符恢复声明边界，保留原始类型及不能确定的类型变量。
- 构建期暂存本批节点和标记。提交时检查会话、源码版本和整树剩余预算。取消时回滚这批标记，仅在提交成功后累计已接受的引用数。清理和提交使用同一把锁，索引查询与描述符构造在锁外。
- 原生节点缓存命中时平台会跳过 buildChildren。工具栏读取 stale 时也比较首次构建时的 PSI 和项目结构版本，发现变化后提示刷新。用户刷新时才重建原生树。关闭增强后重建旧标签时仅重置该页的模式，保留项目上次选择。

## 线程、离线和边界

由原生 StructureTreeModel 和 AsyncTreeModel 调度查询。正式模式在 EDT 收到查询时只给出重试提示。对引用、关系遍历与节点生成检查 ProgressManager 和树取消标志。取消异常交回平台。索引、源码失效、上限和搜索错误分别给出提示。检查 PSI、项目根和索引修改计数；旧树碰到源码或项目结构修改时停止追加，并提示刷新。删除根方法由平台指针和模式框处理。不会在源码变更时主动全树重算。

项目配置使用 IDE 本机非漫游的 options/enhancedCallHierarchy.xml，按项目位置哈希的 UUID 分组，保存枚举、开关、数值，不保存路径或源码。插件没有网络、遥测、业务代码执行、外部进程、Java Agent 或文件扫描功能。Gradle、Verifier、IDE 本身的更新和索引服务独立于插件。

下列边界应结合真实程序人工判断。

- 本地静态证据不能约束实参流、注入关系、反射和跨进程调用。复杂泛型、原始类型、交叉上界、桥接、编译库、匿名类和不完整索引下可能发生漏报或保守误报。已解析但无法识别为调用的 PSI 会被忽略。未进入索引的未解析文本不能精确计数。
- 对超大方法族，逐声明的索引检索仍可能昂贵。关系预算计算继承类和接口遍历工作量，可能先于唯一方法数触顶。上限控制插件收集的数据，无法约束 IDE 自身的索引或所有同时打开的标签。没有承诺任意工程零卡顿、零内存溢出。
- 索引就绪后可以手动刷新。原生视图支持的取消和平台写操作抢占由 IDE 处理，没有单独的停止按钮。运行时错误不记录源码和异常文本。
