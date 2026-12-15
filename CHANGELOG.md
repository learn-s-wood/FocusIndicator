# 变更记录

版本号与 GitHub 上的 tag 一一对应，不带 `v` 前缀。JitPack 坐标：

```kotlin
implementation("com.github.learn-s-wood:FocusIndicator:<tag>")
```

## 1.4.0-alpha5 — 2026-12-15

### 新增

- `FocusIndicatorOverlay.setTransition(mode)`：焦点移动可选四种动效，常量在 `FocusIndicatorOverlay` 上，参数用 `@IntDef` 的 `TransitionMode` 限定。
- `TRANSITION_FLY` 飞框滑行（默认）、`TRANSITION_FADE` 旧框原地淡出后在新位置淡入、`TRANSITION_CROSS_FADE` 旧框淡出与新框淡入同时进行、`TRANSITION_NONE` 无动画直接落位。
- 焦点项自身尺寸或相对父级的位置变化后，空闲时框自动跟上，不用再手动 `snapTo()`。

## 1.4.0-alpha4 — 2026-12-15

### 新增

- `FollowRecyclerView.scrollToAlignedPosition(position)`：只把指定位置滚到 `ListAligner` 的对齐位，不发焦点。

## 1.4.0-alpha3 — 2026-12-15

### 新增

- `FollowRecyclerView.setSelectedPosition(position)`：按位置选中 item，不在屏上先滚过去，拿到焦点后由 `ListAligner` 安置到位。
- `FollowRecyclerView.getSelectedPosition()`：返回当前选中位置，待选中滚动没停稳时返回目标位置，无焦点返回 `NO_POSITION`。

## 1.4.0-alpha2 — 2026-12-07

### 新增

- 开放 `FollowRecyclerView.aligner()` 与 `horizontalOf()` 重写，子类可替换属性拼出的安置策略。
- `GravityAligner` 改为可继承，`anchor` / `keyline` / `alignDelta` / `scrollOffset` / `scrollRange` / `scrollExtent` 均为 `protected open`。
- `GravityAligner.anchor` 增加列表参数，重写时能取到列表和当前焦点；列表滚动度量不可信（自定义 LayoutManager）时重写三个度量方法。

### 升级说明

- 原有调用不用改。

## 1.4.0-alpha1 — 2026-12-02

### 新增

- `FocusIndicatorOverlay`：整页一套焦点框。绘制层挂在页面内容层上，业务容器保持普通 ViewGroup，框不再受容器层级和 `clipChildren` 限制；跨区域移动是一段连续轨迹，不需要绑 `Group`。
- 样式用 tag 声明：`android:tag="fi:style=tab"`。从焦点 View 往上找最近的 tag，item 自己的 tag 优先于祖先，整条链没有 tag 或 tag 指向未注册的 key 时用 `defaultStyle()`；连 `defaultStyle()` 都没注册就不画。手动 `followTo()` / `followToOffset()` 走同一套解析，跨区域跟随会换样式。常量 `FocusIndicatorOverlay.TAG_STYLE_PREFIX`。
- 豁免可以和样式写在同一个 tag 里，用 `|` 分隔：`fi:ignore|fi:style=card`。
- `attach(activity)` 直接挂到 Activity 的内容层（`android.R.id.content`），页面根不用为它改结构，也不再要求是 `FrameLayout`。需要固定宿主时改传自己的 `ViewGroup`。
- `attach(root)` 分体挂载：底层插到页面根的第一个子 View 之前垫在内容下，顶层留在绘制层里压在最上面。
- `setAutoFollow(boolean)`：关掉自动跟随，改由外部驱动 `followTo()` / `snapTo()` / `followToOffset()`；关掉时收起当前框。
- `OverlayFollowController`：整页框版的滚动列表跟随控制器，接 `FocusIndicatorOverlay`，与容器版 `FollowController` 不共享代码。安置策略仍用 `ListAligner` / `AlignerProvider` / `GravityAligner`。嵌套列表（竖向货架里的横向列表）沿焦点所在的列表链逐层安置，每层管自己那条轴，位移相加后框只飞一次。
- `FollowRecyclerView`：属性化接入。布局里写 `app:fiFollowAxis`（`auto` / `vertical` / `horizontal` / `none`）、`app:fiFollowGravity`（`start` / `center` / `end`）、`app:fiFollowMargin` 即可参与跟随，页面代码不用再建控制器。上屏时沿视图树找到最近的 `FocusIndicatorOverlay` 自注册，摘下来自注销，Adapter 里临时 new 的列表也能接上。
- `OverlayFollowController.addList(list)` / `removeList(list)`：列表可随页面动态增删，`attach()` 改为幂等。

### 升级说明

- 预发布版本：正式 `1.4.0` 之前 API 仍可能调整。

## 1.3.0 — 2026-11-25

### 新增

- 按 item 覆盖焦点样式：`behind(view)` / `front(view)` 返回该 item 的 `ItemLayer`，只覆盖显式调用过的属性，其余沿用该层默认配置。支持 `fill` / `fillGradient` / `stroke` / `strokeGradient` / `glow`。
- 两层都支持线性渐变：`fillGradient(colors, angle)` / `strokeGradient(colors, width, angle)`，角度 0° 从左到右、90° 从上到下。渐变端点跟随每一帧的外形，飞行动画期间不额外分配。
- `releaseItemStyle(view)` 移除某个 item 的全部覆盖；`ItemLayer.reset()` 只清空覆盖、保留注册，方便同一实例换一套配置。
- 容器级焦点边界：`setFocusOut(direction, allow)` 控制各方向是否允许焦点移出，`setFocusTarget(direction, view)` 指定移出时的强制目标。只在容器内无处可去时生效，内部移动照常。解决“最后一个 item 按方向键跑到下一行”这类问题。目标也可以直接指向列表这类容器，容器自身接不了焦点时落到它第一个可聚焦 item。
- 两个开关都能写在布局 XML 里：`app:fiFocusOutRight="false"`、`app:fiFocusTargetDown="@id/xxx"`，四个方向各一套，代码调用优先于 XML。

### 升级说明

- 原有调用不用改；`setFocusOut` / `setFocusTarget` 不调用时行为与之前一致。
- per-item 覆盖只作用于视觉（填充 / 描边 / 外发光）。外扩 `padding` 和圆角仍是层级参数，由 `behind()` / `front()` 决定，不支持按 item 覆盖。
- 覆盖跟着 View 走：`RecyclerView` 复用同一个 View 展示不同条目时，需要重新配置或调 `releaseItemStyle(view)`。
- 想关掉某一项对某个 item 的视觉，用 `fill(Color.TRANSPARENT)` / `stroke(Color.TRANSPARENT, w)` 置空，不需要额外开关。

## 1.2.0 — 2026-11-20

### 新增

- `followToOffset(view, dx, dy)`：飞到 view 平移 (dx, dy) 后的位置；位置固定，宽高仍跟随目标实时外形。
- 可选伴生模块 `focusindicator-follow`：滚动列表「焦点不动、列表动」。`FollowController` 编排 + `ListAligner` 安置策略接口 + `GravityAligner`（居中/居左/居右/居上/居下 + 边距）+ `AlignerProvider` + `AlignShift`。坐标 `com.github.learn-s-wood.FocusIndicator:focusindicator-follow:<tag>`。

## 1.1.0 — 2026-11-18

### 新增

- 单个 item 可以退出飞框：XML 用 `android:tag="fi:ignore"`（常量 `FocusIndicatorLayout.TAG_IGNORE`），代码用 `ignoreFocus(view)` / `unignoreFocus(view)`，查询用 `isFocusIgnored(view)`。带 tag 的整棵子树一起豁免。
- `setFadeDuration(fadeInMs, fadeOutMs)`，默认 180 / 140ms，传 `0` 关掉。
- 圆角自动跟随 item：不调 `corner()` 时读 item 自身的圆角，再叠上外扩量。`cornerAuto()` 切回自动。

### 修复

- 外发光染进 item 内部。两层半透明实心矩形改成 `STROKE` 环。
- 光晕只有两档色带、外缘一刀切。改成 `glow()` 的 `layers` 个互不重叠的同心环，默认 6 环。
- 容器移出窗口后残留飞框。`onDetachedFromWindow` 取消动画并清空绘制层与当前目标。
- 焦点项塌陷成 0 尺寸时飞框不消失。0 宽或 0 高直接收起。
- `GONE` 子 View 撑大容器。`onMeasure` 跳过它们，和原生 `FrameLayout` 一致。
- `android:foreground` 与 `minWidth` / `minHeight` 被忽略。`onMeasure` 补齐。

### 改进

- `setStyle()` 的 `glowLayers` 带默认值并加 `@JvmOverloads`，1.0.0 的 8 参调用不会断。
- `setDuration()` / `setFadeDuration()` 对负数按 0 处理。
- `clear()` 只标脏自身外形所在矩形，不再整块重绘。
- `padding()` 的语义：描边内侧与 item 的空隙 = `padding - 描边宽度`，负值内缩，默认 `0` 贴紧 item。

### 升级说明

- 原有调用不用改。
- 默认带了淡入淡出，要硬切调 `setFadeDuration(0, 0)`。
- 没调 `corner()` 的层圆角从直角变成跟随 item，要恢复调 `corner(0f)`。
- 光晕只画在边框外圈，开光晕又没开填充的 item 内部不再染色。
- `glow()` 的两参写法照常生效。默认 6 环比原来 2 圈开销大，API 19 的盒子传小一点。

## 1.0.0 — 2026-11-17

首个发布版本。

- `FocusIndicatorLayout` + `FocusIndicatorView`：焦点指示器作为独立浮层跟随焦点，支持跨行、跨列、跨容器飞行。
- 底色、描边、外发光三种视觉可任意组合，两层同步动画。
- 宽高与圆角逐帧重绘，不做 `scale` 拉伸。
- 逐帧贴合 item 的焦点态放大动画，结束后保留一段收尾贴合。
- 跨容器接力 `Group`。
- 脏区重绘，`minSdk 17`，除 Kotlin 标准库外零依赖。
