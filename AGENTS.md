# AGENTS.md

落弦律 Android 客户端的 AI 协作约定。贡献规范见 [CONTRIBUTING.md](CONTRIBUTING.md)，目录与模块见 [docs/project-structure.md](docs/project-structure.md)。

## 代码

- 业务代码用 Kotlin + Jetpack Compose（Material 3），放在 `app/src/main/java/app/luoxianlv/` 对应功能目录；不新增 XML 布局或 View 页面。
- `modules/app-host/`、`modules/hot-core/` 以及 `app/` 根目录、`service/`、`ui/practice/` 下的系统桥是纯 Java，不能引入 Kotlin 或 Compose（见 [docs/hot-update.md](docs/hot-update.md)）。
- 新依赖先在 `gradle/libs.versions.toml` 声明；系统组件类名、`AppBusinessFactory` 和 `hot-contract` 接口需跨版本兼容。

## 界面

- 相关信息放进一张圆角卡片，卡片之间留白露出渐变底；卡片用主题 `surface`，不加描边或阴影。
- 复用 `SettingsCard`、`GroupCardCornerRadius`、`containerElevation()`、`ActionPill`、`PageTitle`；颜色取 `MaterialTheme.colorScheme`、`LocalBackdropPalette`，渐变底上的文字用 `OnBackdropContent`。
- 不加重复标题或装饰性的说明文字；深浅主题都要可读；页面内不放横向滚动控件（顶级页面在 `HorizontalPager` 中）。

## 提交

- 英文约定式提交：`<type>(<scope>): <subject>`，scope 用功能目录或模块名，subject 用小写开头的祈使句。
- 每个提交只做一件事；未经要求不推送、强推或改写历史。
- 不提交或打印密钥、令牌、签名文件和个人数据；签名用本地 Gradle 属性或 CI Secrets。

## 验证

```bash
bash ./gradlew :app:testDebugUnitTest :hot-core:testDebugUnitTest :buildSrc:test
python tools/format_kotlin.py --check
bash ./gradlew :app-host:assembleDebug   # 包名 app.luoxianlv.debug
```

- 设备测试（`app/src/androidTest/`、`modules/app-host/src/androidTest/`）按 `搜索谱子`、`演练场`、`导入谱子` 等文案定位页面，改文案或页面结构时同步检查。
- 冷启动开屏只在桌面启动（`-a android.intent.action.MAIN -c android.intent.category.LAUNCHER`）时出现。
