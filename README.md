# FocusIndicator

Android TV / 机顶盒的焦点飞框库。焦点指示器从 item 里剥出来，作为独立浮层跟着焦点走；
跨行、跨列、跨容器时飞过去，不是原地闪现。

![preview](docs/preview.png)

## 特性

- 零依赖。`minSdk 17`，只用 Framework API，除 Kotlin 标准库外不引入任何库，可与 support library / AndroidX / Compose 项目共存。
- 老设备不掉帧。动画期间只重绘变化的脏区，API 17 的盒子也能跑。
- 真实变形。宽高与圆角逐帧重绘，不是 `scale` 拉伸：圆角不椭圆化、描边不随比例变粗；item 自己做放大动画时框也贴得住。
- 三种视觉可组合。圆角实心底色、描边、外发光，两层独立配置、同步动画；显示与隐藏走淡入淡出（默认 180 / 140ms）。
- 跨容器接力。同页多个容器绑同一个 `Group`，上下换行时飞框从上一行飞过来。
- 业务零侵入。item 只需 `focusable="true"`。自带焦点样式的 item 可用 `tag="fi:ignore"` 豁免，不配 `corner()` 时圆角自动跟随 item。
- 按 item 定制视觉。同一个容器里可以给个别 item 换底色、描边或渐变，飞框照样连续飞行；没设置过的属性沿用默认层。
- 整页一个框可选。`FocusIndicatorOverlay` 把绘制层挂在页面内容层上，业务容器只是普通 ViewGroup，页面根不用改结构；样式用 tag 声明，区域容器开 `clipChildren = true` 也裁不到它。焦点移动可选飞框、顺序淡入淡出、交叉淡化或无动画。

## 效果预览

真机录制（Android 4.4 盒子）：

1. 圆角实心底色平移 + 单个 item 豁免。最后一个 tab 自带焦点样式（`TransitionDrawable` 自己淡入淡出），色块对它淡出；换到示例 2 时底色淡出、白框淡入

![示例 1：底色平移与淡出淡入](docs/preview-01-fill.gif)

2. 描边飞框 + 变形。不同尺寸 item 之间移动，宽高与圆角逐帧重绘

![示例 2：描边飞框变形](docs/preview-02-stroke.gif)

3. 底色 + 描边组合。两层各自动画、同步变形

![示例 3：底色与描边组合](docs/preview-03-combo.gif)

4. 焦点放大 + 飞框贴合。item 放大 1.2 倍，框始终贴住放大后的边缘

![示例 4：放大贴合](docs/preview-04-scale.gif)

5. 列表 / 网格。RecyclerView 复用 item，焦点移动后依然正确跟踪

![示例 5：列表网格](docs/preview-05-grid.gif)

## 目录结构

```
FocusIndicator/
├── focusindicator/               # 功能库（零依赖）
├── focusindicator-follow/        # 可选伴生库：滚动列表跟随编排
├── app/                          # Demo：六个场景 + Tab 页 + Overlay 页
└── docs/                         # 预览图与 GIF
```

## 接入

### JitPack（远程依赖）

仓库：<https://github.com/learn-s-wood/FocusIndicator>

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

```kotlin
// 模块的 build.gradle.kts
dependencies {
    implementation("com.github.learn-s-wood:FocusIndicator:1.4.0-alpha5")
}
```

Groovy DSL 的写法：

```groovy
// settings.gradle
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url 'https://jitpack.io' }
    }
}
```

```groovy
// 模块的 build.gradle
dependencies {
    implementation 'com.github.learn-s-wood:FocusIndicator:1.4.0-alpha5'
}
```

Gradle 6.7 及更早没有 `dependencyResolutionManagement`，把 `maven { url 'https://jitpack.io' }` 写进根 `build.gradle` 的 `allprojects { repositories { } }` 即可。

版本号要与 GitHub 上的 tag 完全一致，当前最新 `1.4.0-alpha5`（预发布，最近的稳定版是 `1.3.0`），不带 `v` 前缀，可用版本见 [CHANGELOG.md](CHANGELOG.md)。

需要滚动列表「焦点不动、列表动」编排时，再加可选伴生库（多模块坐标，用法见第 8 节）：

```kotlin
implementation("com.github.learn-s-wood.FocusIndicator:focusindicator-follow:1.4.0-alpha5")
```

混淆零配置：保留规则随 AAR 的 consumer rules 自动生效，使用方无需手动 keep。

## 快速开始

### 1. 界面里套一层容器

```xml
<io.github.learnswood.focusindicator.FocusIndicatorLayout
    android:id="@+id/fiTabs"
    android:layout_width="wrap_content"
    android:layout_height="wrap_content"
    android:clipChildren="false"
    android:clipToPadding="false">

    <LinearLayout
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:clipChildren="false"
        android:orientation="horizontal">

        <TextView
            android:layout_width="88dp"
            android:layout_height="44dp"
            android:focusable="true"
            android:gravity="center"
            android:text="推荐" />

        <!-- 其余 item，同样只需 focusable="true" -->
    </LinearLayout>
</io.github.learnswood.focusindicator.FocusIndicatorLayout>
```

### 2. 配置视觉样式

```kotlin
val container = findViewById<FocusIndicatorLayout>(R.id.fiTabs)

// 底层：圆角实心底色（会画在 item 之下）
container.behind()
    .fill(0xFFFF5000.toInt())
    .corner(dp(22))     // 不写这行就自动跟随 item 的圆角
    .padding(0f)

// 顶层：白色描边（画在 item 之上，不遮挡内容）
container.front()
    .stroke(Color.WHITE, dp(3))
    .corner(dp(12))
    .padding(dp(6))
```

Java 写法一样：

```java
FocusIndicatorLayout container = (FocusIndicatorLayout) findViewById(R.id.fiTabs);
container.behind().fill(0xFFFF5000).corner(px(22)).padding(0);
container.front().stroke(Color.WHITE, px(3)).corner(px(12)).padding(px(6));
```

### 3. 多行 / 多栏共享接力组（可选）

```kotlin
val group = FocusIndicatorLayout.Group()
row1.setGroup(group)
row2.setGroup(group)
```

```java
FocusIndicatorLayout.Group group = new FocusIndicatorLayout.Group();
row1.setGroup(group);
row2.setGroup(group);
```

### 4. 让某个 item 不显示统一飞框（可选）

有些 item 自己就有焦点样式（描边动效、异形高亮、整卡换图），硬套统一飞框反而别扭。
带标记的 View 整棵子树都不再参与统一飞框：  android:tag="fi:ignore"

```xml
<!-- 推荐：写在 item 布局里，RecyclerView 复用时自动生效，不用维护调用 -->
<FrameLayout
    android:tag="fi:ignore"
    android:background="@drawable/bg_item_own_focus"
    android:focusable="true" ... />
```

```kotlin
// 需要按数据动态决定时的等价 API（弱引用，不阻止列表回收）
container.ignoreFocus(holder.itemView)
container.isFocusIgnored(holder.itemView)   // 查询
container.unignoreFocus(holder.itemView)     // 取消
```

豁免只是让容器闭嘴，item 自己的焦点态还得自己出。飞框朝豁免项滑过去时会一路淡尽，
所以从豁免项离开时不会从更早那个 item 的坐标起飞。

豁免项的焦点态最好也有过渡（`TransitionDrawable` 或 `ValueAnimator`），否则这边淡了
130ms、那边直接跳亮，对比很明显。

### 5. 淡入淡出（可选）

默认淡入 180ms、淡出 140ms，一般不用动。开关是时长而不是布尔值：传 `0` 即瞬时。

| 需求 | 写法 | 效果 |
| --- | --- | --- |
| 用默认值 | 不调用 | 淡入 180ms / 淡出 140ms |
| 改快慢 | `setFadeDuration(300, 200)` | 时长自定义 |
| 只关淡出 | `setFadeDuration(180, 0)` | 显示有渐变、隐藏瞬时 |
| 只关淡入 | `setFadeDuration(0, 140)` | 显示瞬时、隐藏有渐变 |
| 整体关闭 | `setFadeDuration(0, 0)` | 跳变，隐藏时立即清空绘制层 |

配置是实例级的，运行时随时改，不用重建容器：

```kotlin
// 确定要退出页面时：省掉无意义的淡出，也不和窗口退场动画叠影
container.setFadeDuration(0, 0)
finish()
```

底色块和描边层各管各的。焦点从 A 容器移到 B 容器时，A 的底色淡出、B 的描边淡入，同时发生。

没有 XML 属性、布尔开关和 `getFadeDuration()`：配置只在代码里，关闭用 `0` 表达，多个容器要逐个设。

### 6. 框与 item 的间隔 / 圆角自动跟随（可选）

两者都挂在 `Layer` 上，默认贴紧 item、跟随 item 圆角。

`padding()` 是相对 item 的外扩距离，默认 `0`：

```kotlin
container.behind().fill(accent).padding(0f)                    // 底色铺满 item
container.front().stroke(Color.WHITE, dp(3)).padding(dp(10))   // 描边推到 item 外 10dp
```

描边整条线宽都朝内画，所以描边内侧与 item 的空隙 = `padding − 描边宽度`：

| stroke | padding | 空隙 | 观感 |
| --- | --- | --- | --- |
| 3 | 3 | 0 | 描边内沿压在 item 边上 |
| 3 | 6 | 3 | 能看出细缝 |
| 3 | 8 | 5 | 框像浮在 item 外面 |
| 3 | 2 | −1 | 描边压进 item 内部 1 |

三个坑：

- `padding ≤ strokeWidth` 时空隙 ≤ 0，描边会盖住 item 边缘。想要浮起来的观感，两者差建议 ≥ 3。
- 参数都是 px，必须同单位。`stroke(..., dp(3))` 配 `.padding(4f)` 实际是 6px 描边配 4px 外扩，空隙是负的。
- 四角空隙比侧边大：外扩矩形的圆角是 `目标圆角 + padding`，直角 item 的角是尖的。

圆角不写就自动跟随，读目标 View 背景或 Outline 的圆角：

```kotlin
grid.front()
    .stroke(accent, dp(3))
    .padding(dp(2))        // 不写 corner，圆角跟着卡片走
```

卡片圆角不同、或设计改了圆角，框都不用重配。固定圆角用 `.corner(px)`，改回自动用 `.cornerAuto()`；取不到圆角时按直角画，不报错。

### 7. 手动校正与接管（可选）

焦点一变框就自己飞，平时不用管。内置的贴合窗口只跟着一次飞行跑 700ms；窗口结束后焦点项自己重新 layout（尺寸或相对父级的位置变了）会自动贴上，不用管。

焦点没变、父级移动把 item 带走（列表滚动、转屏重排等 item 自身没有重新 layout）时，框停在旧位置，需要在变化后调一次 `snapTo()`：

```kotlin
recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
    override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
        rv.findFocus()?.let { container.snapTo(it) }
    }
})
```

用 `snapTo()` 而不是 `requestSnap()`：后者会重跑一次跟随动画，放在滚动回调里每帧起一段新动画，看起来是框一直在后面追。

列表要把焦点项滚到中间时，想让框和列表同时到位（可选）。先算出焦点项居中后会平移多少，再让框飞到那个位置：

```kotlin
container.followToOffset(focused, dx.toFloat(), dy.toFloat())
```

`dx` / `dy` 是焦点项居中后相对当前位置的平移量，单位 px。位置就此固定：框停在落点上，飞行途中和动画结束后的贴合阶段都只更新宽高，不动中心。偏移量按内容范围钳制，列表到头时焦点项居中不了，偏移量就是 0，框落在焦点项当前位置。

完全手动接管：`setAutoFollow(false)` 后焦点在容器内变化不再自动跟随，由你决定何时、飞不飞；焦点离开容器时仍会正常退场。

| 方法 | 行为 |
| --- | --- |
| `followTo(view)` | 飞过去，走完整动画 |
| `followToOffset(view, dx, dy)` | 飞到 view 平移 (dx, dy) 之后的位置，位置固定，途中只改尺寸 |
| `snapTo(view)` | 直接落位，无动画 |
| `requestSnap()` | 找到当前焦点后跟一次（带动画，仅 autoFollow 开启时有效），适合“焦点没动、但想让框重新飞到位” |

### 8. 滚动列表「焦点不动、列表动」（可选伴生库）

电视上常见的观感：焦点换一个，列表把选中项滚到中间，而飞框看起来停在原地。这套编排放在可选伴生库 `focusindicator-follow`，核心库保持零依赖。

**属性化接入（推荐）**：布局里声明属性，页面代码里不出现控制器：

```xml
<io.github.learnswood.focusindicator.follow.FollowRecyclerView
    android:id="@+id/shelf"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    app:fiFollowAxis="horizontal"
    app:fiFollowGravity="center"
    app:fiFollowMargin="24dp" />
```

```kotlin
overlay.attach(this)   // 列表上屏后自己找到这套框并登记，摘下来自动注销
```

| 属性 | 取值 | 说明 |
| --- | --- | --- |
| `fiFollowAxis` | `auto` / `vertical` / `horizontal` / `none` | 轴向；`auto` 从 LayoutManager 推断，`none` 表示这条列表不参与跟随 |
| `fiFollowGravity` | `start` / `center` / `end` | 对齐重力 |
| `fiFollowMargin` | dimension | 距重力边的边距，`center` 时是相对中心的有符号偏移 |

嵌套直接写在各自的列表上（竖向列表里一格格横向货架，内外都声明）：焦点落在哪条链上，链上每层就各管自己那条轴，位移相加后框只飞一次，不会先冲过头再被拉回。属性可以抽成 `<style>` 复用，几条货架用同一份。

轴向写成 `auto` 但 LayoutManager 是自定义的、推不出方向时，会按纵向处理并打一条 warning，这时显式写 `fiFollowAxis` 即可。

按位置选中用 `setSelectedPosition(position)`：目标 item 没上屏会先 `smoothScrollToPosition` 滚到它，拿到焦点后仍由 `ListAligner` 安置到 keyline，和按键移焦点走同一条路。只想滚到对齐位、不抢焦点用 `scrollToAlignedPosition(position)`：它只调 `ListAligner` 安置目标 item；焦点留在这条列表里时，停稳后控制器可能按旧焦点项补安置把它拉回去。`getSelectedPosition()` 返回当前选中位置，待选中的滚动没停稳时先返回目标位置，列表里没有焦点时返回 `RecyclerView.NO_POSITION`。

```kotlin
shelf.setSelectedPosition(12)
shelf.scrollToAlignedPosition(12)
val current = shelf.getSelectedPosition()
```

需要自定义 `ListAligner`、多个 overlay 或运行时换策略时，仍可用控制器手动接线（同一套编排，属性化只是它的自动入口）：

```kotlin
val aligner = GravityAligner.center(horizontal = false)   // 普通 RecyclerView，纵向居中
val controller = FollowController(container, listOf(recyclerView), AlignerProvider { aligner })
controller.attach()    // 内部 setAutoFollow(false)，焦点一变框和列表同时动
// 不用时 controller.detach()
```

第一个参数换成整页框，就是同一套编排的 overlay 版本：

```kotlin
val controller = OverlayFollowController(overlay, listOf(recyclerView), AlignerProvider { aligner })
controller.attach()
// 列表动态增删：controller.addList(rv) / controller.removeList(rv)
```

两者的差别只在“哪些焦点归自己管”：容器版看子树，整页版看同一个窗口（弹窗是独立窗口，不掺和）。安置策略、预测落点、补安置这些完全一样，`ListAligner` 两边通用。

居边的用法：

```kotlin
// 焦点项对应边停在距视口边 marginPx 处（px）
GravityAligner.left(48)      // 横向居左
GravityAligner.right(48)     // 横向居右
GravityAligner.top(32)       // 纵向居上
GravityAligner.bottom(32)    // 纵向居下
```

- `GravityAligner(horizontal, gravity, marginPx)`：普通 RecyclerView / GridLayoutManager 的重力安置。`Gravity.START/CENTER/END` 配合边距实现居左/居中/居右/居上/居下；工厂 `GravityAligner.left/right/top/bottom(marginPx)` 与 `center(horizontal, marginPx)` 可直接用。位移按内容范围钳制，列表到头不强行安置。不需要自定义 LayoutManager。
- 自带对齐的列表（如 Leanback）自行实现 `ListAligner`：只预测落点、不驱动滚动（`align` 返回 false）。
- 停稳后控制器核对预测落点，对不上把框放回焦点项；普通列表偏离安置目标且还能滚会补一次（封顶 3 次防绕圈）。

别的对齐策略（自定义列表）实现 `ListAligner` 即可接入。Demo 的 Tab 页是活样例。

### 9. 按 item 定制焦点样式（可选）

容器一套默认样式之外，单个 item 可以换一套视觉，比如“会员”条目用金色渐变：

```kotlin
val vip = findViewById<View>(R.id.itemVip)

// 只换底色，描边和外发光沿用 behind() 上的默认配置
container.behind(vip).fillGradient(intArrayOf(0xFFE7AD29.toInt(), 0xFFFFDB8D.toInt()))

// 关掉默认底色，只留金色渐变描边
container.behind(vip)
    .fill(Color.TRANSPARENT)
    .strokeGradient(goldColors, dp(3))
```

规则只有一条：**没调用过的方法沿用该层默认值**。渐变角度 0° 从左到右、90° 从上到下；端点跟着每一帧的外形走，飞行途中不会拉伸失真。

样式在起飞那一刻切到新的一套——飞行轨迹连续，颜色是瞬时换的。要颜色本身也渐变过渡，得两层叠加交叉淡化，目前不做。

和[豁免](#4-让某个-item-不显示统一飞框可选)的分界：豁免是让容器对这一项完全不画，item 自己出焦点态；这里是容器继续画，只把样式换成这个 item 专用的，连续飞行、接力、淡入淡出都保留。

`padding` 和圆角不参与覆盖。它们是整层的绘制参数，仍由 `behind()` / `front()` 决定。

覆盖跟着 View 走。`RecyclerView` 把同一个 View 复用到不同条目时：

```kotlin
container.behind(vip).reset()      // 清空覆盖，注册保留，可以接着配新的一套
container.releaseItemStyle(vip)    // 连注册一起移除
```

### 10. 控制焦点移出容器（可选）

容器内找不到下一个焦点时，搜索会继续往上冒泡到窗口，由系统在整个页面做几何搜索。结果是：一行最后一个 item 按右键，可能落到下一行——右向没有候选时，搜索会把右下方最近的 View 当成“右边”。

容器上给了两个开关：

```kotlin
// 最后一个 item 按右键停住，不放行
container.setFocusOut(View.FOCUS_RIGHT, false)

// 移出时强制落到指定 View（比如下方的操作栏）
container.setFocusTarget(View.FOCUS_DOWN, actionBar)

// 四个方向可以单独配，也可以同时用
container.setFocusOut(View.FOCUS_UP, false)
```

同样可以写在布局里，八个属性一一对应 [`fiFocusOutUp/Down/Left/Right`、`fiFocusTargetUp/Down/Left/Right`]：

```xml
<io.github.learnswood.focusindicator.FocusIndicatorLayout
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:id="@+id/fiTabs"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    app:fiFocusOutRight="false"
    app:fiFocusTargetDown="@id/actionBar" />
```

代码调用优先于 XML；`setFocusTarget(direction, null)` 会把 XML 里那一项也一起清掉。目标 id 在按键时才从根视图解析，页面重建后不会指着旧实例。

优先级是**强制目标 > 方向锁死 > 交还系统**。只有“容器内已经无处可去”时才生效：容器内部的移动（tab 之间、网格的行列之间、tab 跳到下面的列表）原样放行，不会被切断。

**这套开关只覆盖祖先滚动容器没有接管的方向。** `ScrollView` 在 `dispatchKeyEvent` 里先让子视图处理，子视图不消费就自己接管上下键：它用 `FocusFinder` 在整个 ScrollView 里算出下方目标，直接 `requestFocus`，全程不经过 `focusSearch`。所以包在 `ScrollView` 里的容器，上下两个开关不生效（`HorizontalScrollView` 同理接管左右）。此时上下键本来也是“滚到下一个区块”，通常正是想要的效果；确实要拦，只能在页面层拦 `dispatchKeyEvent`。

三个需要注意的地方：

1. 目标可以直接指向容器：自身接不了焦点时（比如 `focusable="false"` 的 RecyclerView），自动取它第一个可聚焦后代，等于“默认选中第一个 item”；目标整体不可见时才退回方向锁死/放行。
2. 能横滚的列表，“锁死”会先触发一次滚动兜底再被拦下，可能有轻微回弹；网格的右向没有可滚内容，不受影响。
3. 强制目标如果落在另一个 `FocusIndicatorLayout` 里，想让飞框跟过去，两边要绑同一个 `Group`，否则是旧框淡出、新框淡入。

## 另一个入口：整页一个框（FocusIndicatorOverlay）

`FocusIndicatorLayout` 要求一个容器包一组 item，页面里有几块区域就是几个容器。区域一多、层级一深，或者某个容器必须 `clipChildren="true"`，这套写法就有点别扭。`FocusIndicatorOverlay` 换个思路：绘制层挂在页面内容层上，整页只有一套框。

差别只在绘制层的位置。容器方案里框住在容器内部，跨容器要靠 `Group` 接力；overlay 的框不进任何业务容器，从页面左上角飞到右下角也是同一段轨迹，中间容器怎么裁都裁不到。

### 接入方式

页面根保持原样，区域容器照旧，只是多一个 tag：

```xml
<LinearLayout
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical">

    <LinearLayout
        android:tag="fi:style=tab"
        android:layout_width="match_parent"
        android:layout_height="wrap_content" />

    <androidx.recyclerview.widget.RecyclerView
        android:tag="fi:style=card"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1" />
</LinearLayout>
```

区域容器本身是普通 ViewGroup，不用换控件，也不用管 `clipChildren`。样式在代码里按 key 注册，再挂到 Activity 上：

```kotlin
val overlay = FocusIndicatorOverlay(this)

overlay.style("tab").behind()
    .fill(0xFFFF5000.toInt())
    .cornerAuto()

overlay.style("card").front()
    .stroke(Color.WHITE, dp(2))
    .padding(dp(4))

overlay.defaultStyle().behind()
    .fill(0xFF33C08A.toInt())

overlay.attach(this)                         // 挂到 android.R.id.content
```

`attach(activity)` 用的是 Activity 的内容层，铺满窗口、不参与业务布局，页面根用什么容器都行，不用为了它多包一层。

页面根上不要放不透明背景。底层是内容层的第一个子 View，垫在页面根下面，页面根一带背景就把它盖住了；底色交给窗口的 `windowBackground`。

想自己指定宿主，比如要让贴边的外扩描边不被内容层裁掉，在布局里放一个 `clipChildren="false"` 的 FrameLayout 交给 `attach(root)`：

```xml
<FrameLayout
    android:id="@+id/fiHost"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:clipChildren="false" />
```

```kotlin
overlay.attach(findViewById(R.id.fiHost))
```

宿主得是能叠子 View 的容器，线性容器不行，原因见注意事项第 12 条。

`behind()` / `front()` 的分工和链式方法跟容器方案一样，见下文 Layer 表。

### tag 怎么找

从焦点 View 往上走，遇到的第一个 `fi:style=key` 生效：

1. item 自己带 tag 就用它，祖先写什么都不管
2. item 没带就看父级，一层层往上直到页面根
3. 整条链都没有 tag，用 `defaultStyle()`
4. tag 指向没注册的 key，也回落到 `defaultStyle()`

豁免还是 `fi:ignore`，可以和样式写在同一个 tag 里，用 `|` 隔开：

```xml
<TextView android:tag="fi:ignore|fi:style=card" />
```

### 焦点移动动效

`FocusIndicatorOverlay` 默认是飞框滑行。`setTransition()` 可换观感，常量都在 `FocusIndicatorOverlay` 上：

| 常量 | 效果 |
| --- | --- |
| `TRANSITION_FLY` | 框从旧位置滑到新位置（默认） |
| `TRANSITION_FADE` | 旧框原地淡出，淡完在新位置淡入 |
| `TRANSITION_CROSS_FADE` | 旧框淡出与新框淡入同时进行 |
| `TRANSITION_NONE` | 无动画，直接落到新位置 |

```kotlin
overlay.setTransition(FocusIndicatorOverlay.TRANSITION_CROSS_FADE)
```

淡入淡出时长由 `setFadeDuration(inMs, outMs)` 控制，默认 180 / 140ms。`TRANSITION_NONE` 下显示、隐藏和移动都按瞬时处理，不受这两个时长影响。参数用 `@IntDef` 的 `TransitionMode` 限定。

### 两个方案怎么选

| | `FocusIndicatorLayout` | `FocusIndicatorOverlay` |
| --- | --- | --- |
| 绘制层 | 每个容器一套，住在容器内部 | 整页一套，住在页面内容层里 |
| 接入 | 控件直接写在布局里 | `attach(activity)`，页面根保持原样 |
| 跨区域移动 | 绑同一个 `Group` 才连续，否则旧框淡出新框淡入 | 天生连续，不需要 `Group` |
| 容器 `clipChildren` | 必须 `false`，否则外扩描边被裁 | 区域容器随意 |
| 样式声明 | 代码注册，`behind(view)` / `front(view)` 按 item 覆盖 | 代码注册，tag 就近解析，item 自己写 tag 等于这一项单独一套 |
| 焦点移出控制 | `setFocusOut` / `setFocusTarget` | 不提供 |
| 焦点移动动效 | 飞框 | 飞框 / 顺序淡入淡出 / 交叉淡化 / 无动画 |
| 渐变、放大贴合、淡入淡出 | 都有 | 都有 |

一句话：区域多、层级深、跨区域要连续飞行，用 overlay；只有一两块区域，或者要用焦点边界那套开关，用容器。

## API

### FocusIndicatorLayout

| 方法 | 说明 |
| --- | --- |
| `behind()` | 底层视觉（在 item 之下）：圆角实心底色等会遮挡内容的视觉只能放这层 |
| `front()` | 顶层视觉（在 item 之上）：描边、外发光等不遮挡内容的视觉放这层 |
| `behind(view)` | 该 item 专用的底层样式覆盖，返回 `ItemLayer`，只覆盖显式设置过的属性 |
| `front(view)` | 该 item 专用的顶层样式覆盖，返回 `ItemLayer` |
| `releaseItemStyle(view)` | 移除某个 item 的全部样式覆盖 |
| `setGroup(group)` | 绑定跨容器接力组，同页多个容器共用一个 `Group` 即可跨行飞行 |
| `setDuration(ms)` | 飞框动画时长，默认 220ms |
| `setFadeDuration(fadeInMs, fadeOutMs)` | 显示/隐藏的淡入淡出时长，默认 180 / 140ms，传 `0` 关闭（可单独关一侧），详见 [第 5 节](#5-淡入淡出可选) |
| `ignoreFocus(view)` | 让某个子 View（及其子树）不显示统一飞框 |
| `unignoreFocus(view)` | 取消豁免 |
| `isFocusIgnored(view)` | 查询该 View 是否被豁免（含 `TAG_IGNORE` tag 方式） |
| `setFocusOut(direction, allow)` | 某个方向的焦点是否允许移出容器，默认允许，详见 [第 10 节](#10-控制焦点移出容器可选) |
| `setFocusTarget(direction, target)` | 某个方向移出时的强制目标，传 `null` 清除 |
| `setAutoFollow(boolean)` | 关闭自动跟随，改为自行调用 `followTo()` / `snapTo()` |
| `setTrackTargetLayout(boolean)` | 是否逐帧重采目标外形，默认 `true`；item 焦点态不改尺寸时可关掉省测量 |
| `followTo(view)` | 飞到指定 View，走完整动画；起点优先接力组，其次上次位置 |
| `followToOffset(view, dx, dy)` | 飞到 view 平移 (dx, dy) 之后的位置，位置固定、尺寸跟随，途中只改宽高；列表滚动时让框和列表同时动 |
| `snapTo(view)` | 直接对齐到指定 View，无动画；列表滚动、尺寸变化后校正用 |
| `requestSnap()` | 按当前焦点重新跟随一次（带动画，仅 autoFollow 开启时有效），省掉自己 `findFocus()`；要瞬时贴合用 `snapTo(focused)` |

### Layer（`behind()` / `front()` 返回，可链式调用）

| 方法 | 说明 |
| --- | --- |
| `fill(color)` | 圆角实心底色，传 `Color.TRANSPARENT` 关闭 |
| `fillGradient(colors, angle = 0f)` | 线性渐变填充，颜色数组长度 ≥ 2；角度语义同第 9 节 |
| `stroke(color, widthPx)` | 描边，颜色 alpha 为 0 或宽度为 0 即关闭 |
| `strokeGradient(colors, widthPx, angle = 0f)` | 线性渐变描边 |
| `glow(color, widthPx, layers = 6)` | 外发光，用同心环近似径向衰减；`layers` 是环数，越多越平滑也越吃 GPU |
| `padding(px)` | 相对 item 的外扩距离，默认 `0`；描边内侧与 item 的空隙 = `padding - 描边宽度`，负值表示内缩 |
| `corner(px)` | 圆角半径；不调用时自动跟随目标 View 的圆角，传负值恢复自动 |
| `cornerAuto()` | 恢复自动模式，圆角跟随目标 View |
| `enable(boolean)` | 整体开关某一层 |

所有尺寸单位都是 px。设计稿是 dp 的话自己换算，Demo 里的 `dp()` 就是 `value * density`。

### ItemLayer（`behind(view)` / `front(view)` 返回，可链式调用）

只覆盖调用过的方法，其余沿用对应 `Layer` 的配置。

| 方法 | 说明 |
| --- | --- |
| `fill(color)` | 覆盖底色，传 `Color.TRANSPARENT` 表示这一项不画底色 |
| `fillGradient(colors, angle = 0f)` | 覆盖成线性渐变底色 |
| `stroke(color, widthPx)` | 覆盖描边，宽度也一起覆盖 |
| `strokeGradient(colors, widthPx, angle = 0f)` | 覆盖成线性渐变描边 |
| `glow(color, widthPx, layers = 6)` | 覆盖外发光 |
| `reset()` | 清空全部覆盖，回到该层默认样式 |
| `remove()` | 从容器移除这条覆盖，等价于 `releaseItemStyle(view)` |

### FocusIndicatorView

不想用容器时，这个类可以单独当绘制层：

```kotlin
val view = FocusIndicatorView(context)
view.setStyle(
    hasFill = true, fillColor = 0xFFFF5000.toInt(),
    hasStroke = true, strokeColor = Color.WHITE, strokeWidthPx = 3f,
    hasGlow = true, glowColor = 0x66FF5000, glowWidthPx = 4f
)
view.update(RectF(100f, 100f, 500f, 300f), radius = 20f)   // 每帧传当前外形
view.setContentAlpha(0.5f)                                // 淡入淡出
view.clear()                                              // 收起
```

`setStyle()` 只在样式变化时调。`update()` 的宽高是真实重绘，圆角传 px。`hasIndicator()` 返回当前有没有画东西。

### FocusIndicatorOverlay

绘制层挂在页面根上，整页一个框，用法见上一章。

| 方法 | 说明 |
| --- | --- |
| `attach(activity)` | 挂到 Activity 的内容层（`android.R.id.content`），页面根保持原样 |
| `attach(root)` | 挂到指定宿主：底层插到第一个子 View 之前，顶层压到最后，宿主得能叠子 View |
| `style(key)` | 注册一套命名样式，对应布局里的 `fi:style=key`，返回 `StyleGroup` |
| `defaultStyle()` | 没写 tag 的区域用这套 |
| `setDuration(ms)` | 飞框动画时长，默认 220ms |
| `setFadeDuration(fadeInMs, fadeOutMs)` | 显示/隐藏淡入淡出，默认 180 / 140ms，传 `0` 关闭 |
| `setTransition(mode)` | 焦点移动动效，取值见 [焦点移动动效](#焦点移动动效)，默认 `TRANSITION_FLY` |
| `setAutoFollow(boolean)` | 关闭自动跟随，改为自行调用 `followTo()` / `snapTo()` / `followToOffset()`；关掉时会把当前框收起 |
| `setTrackTargetLayout(boolean)` | 是否逐帧重采目标外形，默认 `true` |
| `followTo(view)` | 飞到指定 View，走完整动画 |
| `followToOffset(view, dx, dy)` | 飞到 view 平移 (dx, dy) 之后的位置 |
| `snapTo(view)` | 直接对齐到指定 View，无动画 |
| `requestSnap()` | 按当前焦点重新跟随一次 |
| `ignoreFocus(view)` | 让某个子 View 不显示飞框 |
| `unignoreFocus(view)` | 取消豁免 |
| `isFocusIgnored(view)` | 查询该 View 是否被豁免，含 tag 方式 |

`StyleGroup.behind()` / `front()` 返回 `StyleLayer`，方法名与上面的 Layer 一一对应（`fill` / `fillGradient` / `stroke` / `strokeGradient` / `glow` / `padding` / `corner` / `cornerAuto` / `enable`），返回自身，可以一直链下去。

tag 常量：`FocusIndicatorOverlay.TAG_STYLE_PREFIX`（`fi:style=`）、`TAG_IGNORE`（`fi:ignore`）。

## 注意事项

1. item 不要设置不透明背景。底层实心底色画在 item 之下，item 有背景就会盖住色块。需要卡片底色的话，改用 `front()` 的描边 + 外发光，Demo 的网格场景就是这么做的。
2. 容器与所有祖先都要 `clipChildren="false"`。描边和外发光会画到 item 边界之外，跨容器飞行时起始位置甚至落在容器外。
3. 容器用 `wrap_content` 就行。库内部处理了“绘制层铺满容器但不撑开容器”的测量问题，不用写死高度。
4. item 焦点态做放大动画时别关掉 `setTrackTargetLayout`，否则飞框按拿到焦点那一刻的尺寸画，最后比 item 小一圈。
5. 列表滚动（尤其是 fling）时要持续校正。内置的贴合窗口只在焦点切换后跑 700ms，之后不再重采位置；`RecyclerView` / `ListView` 请在滚动回调里调 `snapTo(focusedView)`，细节见第 7 节。
6. 一个容器包一组 item，别给每个 item 套一个容器。每个容器固定多出 2 个绘制层 View。
7. 容器及其祖先不要做 `scale` 缩放。外形换算按“父级链不缩放”算，给容器或更上层加 `scaleX/scaleY` 会让飞框偏位。
8. 光晕在 API 19 的盒子上别开太大：半径 ≤ 8px、颜色 alpha ≤ 0x40，调大 `layers` 会更吃 GPU。
9. 豁免的 item 必须自己画焦点态。`fi:ignore` 只让容器闭嘴，item 没有 selector 或背景变化的话用户看不出焦点在哪。最好带点过渡，见第 4 节。
10. 自动圆角只在背景引用变化时重读。同一个 `StateListDrawable` 在不同 state 下换 shape 不会被感知，这类 item 请显式 `corner()`，或保证各状态圆角一致。
11. overlay 的底层同样垫在内容之下，任何祖先有不透明背景都会把它盖住。实心底色只适合直接铺在窗口背景上的区域，自带卡片背景的容器改用 `front()` 的描边。
12. 自己指定宿主时，容器得是 `FrameLayout` 这类能叠子 View 的。底层靠插在第一个子 View 之前实现，挂到 `LinearLayout` 上会顶出一个等高的空位，打乱原本排布。默认的 `attach(activity)` 用内容层，没这个问题。
13. overlay 只管画，不带焦点移出控制，`setFocusOut` / `setFocusTarget` 属于容器方案。需要这类开关的页面，区域容器仍用 `FocusIndicatorLayout` 兜住焦点边界、不配样式，框交给 overlay 画，两套可以同页共存。

## Demo

`app` 模块有六个场景（效果见上方预览），另有 Tab + 网格 / 横向列表页、整页 Overlay 页和 Overlay + 滚动列表页（主页入口按钮），装到电视 / 盒子 / 模拟器上用遥控器操作：

```bash
./gradlew :app:installDebug
```

每个 item 都画了一圈 1dp 细线框（`bg_item_bounds`）标出自身边界，用来对照飞框与 item 的空隙：示例 2 留 3dp、示例 3 留 5dp。示例 5 是反例，`padding 2dp` 小于 `stroke 3dp`，描边内沿压进卡片 1dp。

Overlay 页的三块区域都套在 `clipChildren="true"` 的紧凑容器里，用来对照外扩描边不被裁。卡片区第二项自己在 tag 里改成 tab 样式，第三项写 `fi:ignore` 豁免，网格区整块不写 tag 走默认样式。

两个 Overlay 页顶部按钮可切换动效、慢速淡入淡出和快捷跳转。

Overlay + 列表页同时验证两种接入：上半段是属性声明的竖向网格（`fiFollowAxis=auto`），下半段是竖向货架 × 横向列表的嵌套（内外两层各自声明轴向），焦点落到哪条货架就由那条负责安置，外层不被牵连。

## 环境

- 库：`minSdk 17` / `compileSdk 33` / Kotlin 1.8.10 / AGP 8.0.2，仅依赖 Kotlin 标准库（构建期 `compileOnly` 引用 `androidx.annotation` 的 `@IntDef`，不随包发布）
- 伴生库：同核心库配置，另依赖 `androidx.recyclerview:recyclerview:1.2.1`（api 传递）
- Demo 额外引入了 `androidx.core:core:1.5.0`、`androidx.recyclerview:1.2.1`、`androidx.fragment:fragment-ktx:1.3.6`（`minSdk` 均与 17 匹配），库本体不依赖 AndroidX

## 版本记录

最新版本：`1.4.0-alpha5`（预发布），核心库与伴生库同号。变更历史见 [CHANGELOG.md](CHANGELOG.md)。

## License

[Apache License 2.0](LICENSE)
