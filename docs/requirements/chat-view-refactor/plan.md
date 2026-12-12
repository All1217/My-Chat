# 主聊天前端布局重构 · 实施计划

- **状态**：已实施（2026-12-12）
- **分类**：BUG 修复（新组件遮挡既有控件）+ 前端业务调整（输入区/消息区布局重构）
- **范围**：整个 ChatView（左侧会话栏、顶部工具条、消息区、输入区）的布局重构；不改后端接口与聊天流逻辑
- **产出**：本计划 + `requirements.html` + `prototype.html`

## 1. 问题陈述

新增的上下文用量条、待发送文件浮层与原有输入区/消息操作按钮互相遮挡：用量条压住右下角浮动按钮与最后一条消息的复制按钮；文件浮层又盖住用量条。根因不是单个 z-index，而是 ChatBox 以 `position:absolute + padding-bottom` 模拟底栏、ChatView 以多层 absolute/100vh 拼布局，新增元素只能继续叠绝对定位，遮挡不可避免。

## 2. 范围声明

**覆盖**
- `ChatView.vue` 整体布局：flex 全高骨架、左侧栏、顶部工具条、消息滚动区、输入区；
- `ChatBox.vue` 拆分重构：消息列表区 + 输入卡片（用量行、文件 chips、textarea、底部工具栏）；
- `ContextUsageBar.vue` 改为输入卡片内的一行 + 行内展开明细（不再悬浮）；
- 文件待发送列表从浮层改为输入卡片内 chips；
- 自定义滚动条、跳转按钮、复制按钮、发送/上传/压缩/撤销等交互保持不变。

**不覆盖**
- 不改后端接口、NDJSON 协议、上下文压缩逻辑；
- 不改左侧会话列表的数据逻辑（仅调整布局与折叠）；
- 不做移动端专项适配（仅保证 1024px 以上不破版）。

## 3. 现状调查（根因）

| 位置 | 现状 | 问题 |
|---|---|---|
| `ChatView.vue` `.message-box` | `width: calc(100vw - 300px); height: 100vh`，多层 absolute | 视口变化时高度/宽度靠计算，易与新增元素错位 |
| `ChatView.vue` `.tool-box` | `position:absolute; top:15px; left:15px; z-index:5` | 与消息内容、标题重叠，靠 z-index 压制 |
| `ChatBox.vue` `.message` | `position:relative; height:100vh; padding-bottom:165px` | 用 padding 给绝对定位输入框让位，消息区高度是“猜”的 |
| `ChatBox.vue` `.chat-box` | `position:absolute; bottom:15px; height:150px; z-index:10` | 固定高度，textarea 无法自适应；遮挡消息操作按钮 |
| `ChatBox.vue` `.usage-slot` | `position:absolute; bottom:172px; z-index:11` | 仍悬浮，压住浮动按钮/最后一条消息的复制按钮 |
| `ChatBox.vue` `.file-panel` | `position:absolute; bottom:10px; z-index:15` | 盖住用量条，且与输入区不在同一层 |
| `ChatBox.vue` `.float-buttons` | 绝对定位在消息区右下 | 与输入区、用量条抢同一块底部空间 |
| `ChatView.vue` `.custom-scrollbar` | 绝对定位在 `.message-box` | 重构后需绑定新的消息滚动容器 |

## 4. 目标布局

```
┌──────────────────────────────────────────────────────────┐
│ chat-view (display:flex; height:100dvh; overflow:hidden) │
│ ┌──────────┐ ┌─────────────────────────────────────────┐ │
│ │ sidebar  │ │ main (flex:1; min-width:0; flex-col)     │ │
│ │ 300px    │ │ ┌─────────────────────────────────────┐ │ │
│ │ 可折叠   │ │ │ header 56px：logo/新对话/目录/标题 │ │ │
│ │          │ │ ├─────────────────────────────────────┤ │ │
│ │          │ │ │ message-scroll (flex:1; min-height:0;│ │ │
│ │          │ │ │  overflow-y:auto; position:relative)│ │ │
│ │          │ │ │   消息列表 max-width:860px 居中      │ │ │
│ │          │ │ │   跳转按钮 absolute 在滚动区内       │ │ │
│ │          │ │ ├─────────────────────────────────────┤ │ │
│ │          │ │ │ composer-area (flex-shrink:0)        │ │ │
│ │          │ │ │  ┌────────────────────────────────┐  │ │ │
│ │          │ │ │  │ usage-row（点击行内展开）      │  │ │ │
│ │          │ │ │  │ file chips（有文件时）          │  │ │ │
│ │          │ │ │  │ textarea（自适应 56–180px）     │  │ │ │
│ │          │ │ │  │ toolbar：+ / 目录/知识库 / 发送 │  │ │ │
│ │          │ │ │  └────────────────────────────────┘  │ │ │
│ │          │ │ └─────────────────────────────────────┘ │ │
│ └──────────┘ └─────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────┘
```

**关键约束**
- 消息滚动区与输入区是 flex 兄弟，输入区**永远不覆盖**消息内容；
- 用量明细/文件 chips 在输入卡片内部展开，撑高输入区，滚动区自动收缩；
- 跳转按钮只属于消息滚动区，不再与输入区争空间；
- 底部固定高度改为由内容决定（auto），不再有 `padding-bottom:165px` 等魔法值。

## 5. 扩展性设计（本次重构必须落地）

页面后续会越来越复杂（模型选择、引用面板、重试/分支、附件预览、压缩历史、多场景切换等），所以这次不能只是“把遮挡修掉”，要顺手把扩展点留出来。原则：**预留插槽与设计 token，不引入插件框架/新依赖**。

### 5.1 组件分层

| 层 | 组件 | 职责 | 扩展方式 |
|---|---|---|---|
| 页面骨架 | `ChatView.vue` | 侧栏/header/消息区/输入区编排 | header 提供 `#header-extra`；消息区预留 side-panel 通道 |
| 消息列表 | `ChatMessageList.vue`（新） | 滚动容器、消息渲染 | 消息项独立组件 |
| 消息项 | `MessageItem.vue`（新） | 单条消息 + 复制等操作 | `#actions` 插槽 + action 配置数组 |
| 输入区 | `ChatComposer.vue`（新） | 输入卡片整体 | `#before-textarea` / `#toolbar-left` / `#toolbar-right` / `#after-textarea` |
| 用量 | `ComposerUsageRow.vue`（新）+ `UsageDetails.vue`（新） | 摘要行与明细分离 | 明细分组可追加（缓存、费用、模型切换） |
| 附件 | `ComposerAttachments.vue`（新） | chips 列表 | 支持图片/多类型时只改渲染分支 |

### 5.2 设计 token（集中一处，禁止再写魔法值）

在 `my-chat-vue3/src/styles/` 增加 `chat-layout.less`（或复用现有 variables）：

```less
@chat-sidebar-width: 280px;
@chat-header-height: 56px;
@chat-content-max-width: 860px;
@chat-composer-radius: 14px;
@chat-gap: 16px;
// 只有真正的浮层（下拉、弹窗）才用 z-index，布局不再靠 z-index 抢空间
@z-popover: 100;
@z-dialog: 1000;
```

所有布局尺寸、圆角、间距从变量取；后续改宽/改窄只改一处。

### 5.3 插槽与配置化

- 工具栏按钮不硬编码：`ComposerToolbar` 接收 `actions: ComposerAction[]`（含 id/icon/title/disabled/handler），新增“模型选择”“引用”只是加一项；
- 消息操作同理：`MessageItem` 接收 `actions: MessageAction[]`，复制/引用/重试/分支都走配置；
- 用量明细按 `sections` 渲染，未来加“缓存命中/费用”不改组件结构；
- 需要跨组件的新 UI（引用侧栏、文件预览）通过 `ChatView` 的消息区 `#side-panel` 插槽接入，不动 flex 骨架。

### 5.4 状态边界

- 聊天状态仍集中在 `ChatBox` + `useChatStream`，子组件只收 props / emit；
- 新增输入区能力优先写 `useComposerActions`、`useMessageActions` 组合式函数，不把业务塞进布局组件；
- 组件 props 用小对象/数组传递，避免为每个新按钮加一个 prop。

### 5.5 主题与未来场景

- 浅色/深色、字号、紧凑模式都通过 CSS 变量扩展；
- 侧栏宽度、消息最大宽度、输入卡片高度全部可配置，不做 `calc(100vw - 300px)` 这类写死计算；
- 消息区用 `flex:1; min-height:0` 的滚动容器，未来加“左右分栏（引用/预览）”只需在消息区内部加 grid 列，不影响输入区。

### 5.6 扩展性验收（写进实施步骤）

新增一个“示例扩展”验证：通过 `actions` 配置给工具栏加一个无副作用的按钮（如“模型”标签）、通过 `#actions` 插槽给消息加一个“引用”按钮，**不修改 ChatView/ChatComposer 骨架**即可生效。

## 6. 实施步骤（按顺序，每步有完成判据）

1. **ChatView 骨架重构**
   - `.chat-view` 改 `display:flex; height:100dvh; overflow:hidden`；侧栏固定 300px，折叠为 0 宽过渡；
   - `main` 改 flex 纵向；`.tool-box` 从 absolute 移入 56px 静态 header；
   - 删除 `.message-box` 的 `width:calc(100vw - 300px)`、`height:100vh`。
   - 判据：1280×800 与 1920×1080 下无横向滚动、无内容溢出；侧栏折叠/展开动画正常。

2. **消息区与滚动条**
   - `ChatBox` 消息部分改为 `flex:1; min-height:0; overflow-y:auto` 的独立滚动容器；
   - 复制按钮、message tool 保持在消息流内；
   - 跳转/文件浮动按钮移入滚动容器右下角（`position:sticky` 或 absolute 于滚动容器）；
   - `ChatView` 自定义滚动条改为绑定新滚动容器，同步逻辑沿用 `useChatScroll`。
   - 判据：最后一条消息完整可见，复制按钮不被任何元素覆盖；自定义拖拽滚动仍可用。

3. **输入卡片重构（ChatComposer）**
   - 新增 `ChatComposer.vue`，承载：用量行、文件 chips、textarea、底部工具栏；
   - textarea 自适应高度（56–180px），发送/enter 行为不变；
   - 工具栏左：上传按钮、目录/知识库标签；右：发送/停止按钮；
   - 判据：输入多行文本不撑破布局；发送、停止、上传入口均可点。

4. **用量披露行内化**
   - `ContextUsageBar` 改为输入卡片第一行：`图标 + 上下文 x/y · z% + 进度条 + 展开箭头`；
   - 点击后**在卡片内部向下展开**明细（四类拆分、压缩/撤销），展开时卡片变高、滚动区收缩；
   - 不再使用 `position:absolute`；面板不覆盖任何按钮。
   - 判据：展开/收起无遮挡；四类数字与压缩按钮可交互；窄屏下明细可换行。

5. **文件列表 chips**
   - 删除 `.file-panel` 浮层与 `showFilePanel` 开关；
   - 已选文件在输入卡片内以 chips 展示（文件名、大小、删除），支持横向换行；
   - 判据：选 1/3/5 个文件时 chips 换行不溢出、不遮挡用量行；发送后清空。

6. **头部与侧栏整理**
   - header 放 logo、新对话、打开目录、侧栏开关、会话标题；标题过长省略；
   - 左侧会话列表沿用现有数据/操作，仅视觉与新骨架对齐；
   - 判据：标题超长不挤压按钮；侧栏折叠后主区自适应。

7. **扩展性自检与示例扩展**
   - 抽 `ComposerAction` / `MessageAction` 配置与插槽；
   - 用配置加一个工具栏“模型”标签、用 `#actions` 插槽加一个“引用”按钮，验证不改骨架即可扩展；
   - 把尺寸/z-index 魔法值收敛到 `chat-layout.less`。
   - 判据：新增动作只改配置/插槽，不改 ChatView/ChatComposer 的布局代码；窄屏/宽屏表现一致。

8. **回归与验收**
   - `npm run build`（vue-tsc + vite）通过；
   - 浏览器实测 1280×800、1920×1080：三处遮挡（图1 右下按钮、图2 文件浮层、图3 消息复制按钮）全部消失；
   - 发送消息、上传附件、滚动、复制、跳转、压缩/撤销逐项点击验证；
   - 更新本目录文档状态。
   - 判据：验收清单全勾，控制台无报错。

## 7. 明确不做

- 不改后端/NDJSON/上下文压缩逻辑；
- 不重写 `useChatStream` 的业务逻辑（只接新布局 ref）；
- 不做移动端/H5 布局；
- 不调整左侧列表的数据加载与路由；
- 不引入新 UI 组件库或新依赖。

## 8. 验收标准

1. 用量条、文件 chips、消息复制按钮、跳转按钮、发送按钮之间在 1024/1280/1920 宽度下均无重叠；
2. 输入卡片高度随内容/明细展开自适应，消息区可正常滚动到最后一条；
3. 文件 chips 支持删除、发送后清空，不再出现浮层；
4. 用量明细行内展开，压缩/撤销可点击且状态正确；
5. 聊天主流程（发送、流式渲染、附件、停止、复制、跳转）无回归；
6. `npm run build` 通过，浏览器控制台无报错；
7. 扩展性：通过 `actions` 配置新增一个工具栏动作、通过插槽新增一个消息动作，均不需要改 ChatView/ChatComposer 骨架；
8. 布局尺寸全部来自 `chat-layout.less` token，无新增 `calc(100vw - Npx)` 或魔法 `padding-bottom`。

## 9. 风险与依赖

| 风险 | 应对 |
|---|---|
| ChatBox 同时负责滚动、输入、文件、流状态，拆分易回归 | 状态仍集中在 ChatBox/`useChatStream`，子组件只收 props/emit；先拆模板再动逻辑 |
| 自定义滚动条依赖 `chatBoxulRef` | 保留 expose 名称或同步改 ChatView；逐步验证拖拽 |
| 侧栏 fixed 改 flex 后其他页面路由样式受影响 | ChatView 样式 scoped；检查 Home/Lobby 是否复用 ChatList |
| 输入卡片变高导致消息区跳动 | 展开动画用 max-height/transform，滚动保持底部锚定 |
| 现有测试不覆盖 UI 遮挡 | 以浏览器截图 + 手动清单作为验收证据 |
| 过度抽象，重构变成“搭框架” | 只做插槽/配置/token 三件事，不引入插件系统；新增动作仍走普通 Vue 组件 |

## 10. 待确认假设

- 消息内容最大宽度采用 860px 居中（已实现）；
- 侧栏保持 300px，折叠按钮在侧栏头部/主区 header（已实现）；
- 输入卡片最大宽度与消息一致（已实现）。

## 11. 实施与验收记录（2026-12-12）

**已落地**
- `ChatView` 改 flex 全高：侧栏 300px + 主区（header 56px + 消息滚动区 + 输入区），删除 `calc(100vw-300px)` 与 `padding-bottom:165px`；
- 新增 `ChatMessageList` / `MessageItem` / `ChatComposer` / `ComposerUsageRow` / `UsageDetails` / `ComposerAttachments`；
- 用量明细在输入卡片内行内展开，文件改 chips，删除旧 `ContextUsageBar` 绝对定位；
- 消息操作走 `MessageAction[]` 配置、输入区工具栏支持 `actions` 与 4 个插槽；
- 尺寸/层级集中到 `src/styles/chat-layout.less`；
- `useChatScroll` 改为绑定子组件滚动容器，自定义滚动条随消息区。

**验收证据**
- `npm run build`（vue-tsc + vite）通过；
- 独立 Vite（5174）浏览器实测：1280×800、1920×1080 两档布局正常，用量行内展开时输入卡片变高、消息区收缩，复制按钮/跳转按钮/发送按钮均无遮挡；
- 侧栏折叠、会话切换、消息加载正常。

**注意**
- 旧的长驻 Vite dev server 在结构性改动后 HMR 会残留坏状态，需要重启 dev server 或硬刷新；本次用独立 5174 实例验收通过。
- 后端无改动。
