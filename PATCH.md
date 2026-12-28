# 本地补丁说明

**基线版本：** flutter_baidu_mapapi_search 4.0.1+1（pub.flutter-io.cn）

## 补丁原因

`flutter_baidu_mapapi_search` 用单例 `MethodChannelManager` 持有检索通道，`onAttachedToEngine`
无条件用当前引擎的 BinaryMessenger 覆盖单例；检索 handler（`GeoCoderHandler` 等）构造时
缓存该单例 channel，检索结果通过它 `invokeMethod` 回传。

Flywear 的 `workmanager` 后台任务会通过 `FlutterEngine(context)` 默认构造
拉起第二个无头引擎（workmanager ≥ 0.9.0 无 PluginRegistrantCallback 钩子），
`GeneratedPluginRegistrant` 会把全部插件注册进去，包括本插件。
后台引擎销毁后，单例仍指向已 detach 的死 channel → 主引擎联想/正逆地理编码回调
永远收不到（logcat：`Tried to send a platform message to Flutter, but FlutterJNI was
detached from native C++. Channel: flutter_bmfsearch`），且 `onDetachedFromEngine`
无条件 `HandlersFactory.destroy()` 会破坏主引擎的 handler 状态。

另外，Flywear Google 渠道不打包百度 SDK。原版 `onDetachedFromEngine` 会通过
`HandlersFactory.getInstance()` 新建全部 handler 再销毁，从未使用检索时也会触碰
SDK 类，引擎销毁即抛 `NoClassDefFoundError` 导致主进程崩溃。

## 改动文件

- `android/src/main/java/com/baidu/mapapi/search/FlutterBmfsearchPlugin.java`
- `android/src/main/java/com/baidu/mapapi/search/handlers/HandlersFactory.java`

核心改动（与 weinierfei/flutter_bmflocation@6d6ebed 同款）：

1. 新增 `ownerMessenger` 静态字段，让"首个 attach 的引擎（主引擎）"成为通道持有者；
2. `initMethodChannel`：持有者已存在且 messenger 不同则跳过，后台引擎不得覆盖单例；
3. `onDetachedFromEngine`：非持有者引擎 detach 时跳过清理，仅持有者 detach 才
   清空 `ownerMessenger` 并清理 handler；
4. 新增 `HandlersFactory.destroyIfInitialized()`：仅在 handler 已创建时才销毁，
   未使用检索的引擎销毁时不触碰百度 SDK。

已知取舍：后台引擎自身无法使用检索通道（Flywear 后台任务不使用检索能力，不受影响）。

## iOS 固定使用百度 6.6.0

Flywear 的 iOS 导航固定使用百度 6.6.0：6.6.1 起，没有单独开通「诱导信息」权限的 Key
收不到转向和引导文字，手表无法显示方向。检索须与导航使用同一版本的底层组件：

- `pubspec.yaml`：base 插件改为依赖同名 fork 的固定提交，避免与官方版本混用；
- `ios/flutter_baidu_mapapi_search.podspec`：`BaiduMapKit/Search` 由 7.1.0 改为 6.6.0；
- `ios/Classes/FlutterModels/route/BMFRouteSearch.m`：不再传 `roadPrefer`；
- `ios/Classes/FlutterModels/bus/BMFBusLineSearch.m`：不再传 `startUid`、`endUid`、`languageType`。

6.6.0 没有这些参数，在 iOS 设置后不生效。Dart 接口和 Android 代码未改动。
base、map、search 三个插件与 App 的导航组件必须一起升级。

## 升级指引

升级 `flutter_baidu_mapapi_search` 时：
1. 用新版源码覆盖本仓库（保留 PATCH.md）
2. 将本补丁重新应用到新版上述两个文件（变更点见上）
3. 重新运行 `fvm flutter pub get` 和 `fvm flutter analyze` 验证
