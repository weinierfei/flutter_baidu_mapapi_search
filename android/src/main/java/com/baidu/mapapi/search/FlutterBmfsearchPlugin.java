package com.baidu.mapapi.search;

import androidx.annotation.NonNull;

import com.baidu.mapapi.search.handlers.HandlersFactory;

import io.flutter.embedding.engine.plugins.FlutterPlugin;
import io.flutter.plugin.common.BinaryMessenger;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import io.flutter.plugin.common.MethodChannel.MethodCallHandler;
import io.flutter.plugin.common.MethodChannel.Result;

/** FlutterBmfsearchPlugin */
public class FlutterBmfsearchPlugin implements FlutterPlugin, MethodCallHandler {

    /**
     * 多引擎安全补丁（Flywear local patch，基线 flutter_baidu_mapapi_search 4.0.1+1）：
     * workmanager 后台任务会拉起第二个 FlutterEngine 并自动注册全部插件，
     * 原版 onAttachedToEngine 会无条件用新引擎的 messenger 覆盖 MethodChannelManager 单例；
     * 检索 handler（GeoCoderHandler 等）构造时缓存该单例 channel，后台引擎销毁后
     * 单例指向已 detach 的死 channel，联想/正逆地理编码结果永远回不到主引擎
     * （logcat 表现：Tried to send a platform message to Flutter, but FlutterJNI was
     * detached from native C++. Channel: flutter_bmfsearch）。
     * ownerMessenger 记录持有通道的引擎（首个 attach 的主引擎），
     * 后续引擎 attach/detach 均不得影响持有者通道。
     * 与 flutter_bmflocation fork（weinierfei/flutter_bmflocation@6d6ebed）同款补丁。
     */
    private static BinaryMessenger ownerMessenger = null;

    @Override
    public void onAttachedToEngine(@NonNull FlutterPluginBinding flutterPluginBinding) {
        if (null == flutterPluginBinding) {
            return;
        }
        initMethodChannel(flutterPluginBinding.getBinaryMessenger());
    }

    private void initMethodChannel(BinaryMessenger binaryMessenger) {
        if (null == binaryMessenger) {
            return;
        }

        // 多引擎安全：主引擎已持有通道时，后台/二级引擎不得覆盖单例
        if (MethodChannelManager.getInstance().getSearchChannel() != null
                && ownerMessenger != null
                && ownerMessenger != binaryMessenger) {
            return;
        }
        ownerMessenger = binaryMessenger;

        MethodChannel searchChannel = new MethodChannel(binaryMessenger, Constants.MethodChannelName.SEARCH_CHANNEL);
        searchChannel.setMethodCallHandler(this);
        MethodChannelManager.getInstance().putSearchChannel(searchChannel);
    }

    private static void initStaticMethodChannel(BinaryMessenger binaryMessenger) {
        if (null == binaryMessenger) {
            return;
        }

        FlutterBmfsearchPlugin flutterBmfsearchPlugin = new FlutterBmfsearchPlugin();


        MethodChannel searchChannel = new MethodChannel(binaryMessenger, Constants.MethodChannelName.SEARCH_CHANNEL);
        searchChannel.setMethodCallHandler(flutterBmfsearchPlugin);
        MethodChannelManager.getInstance().putSearchChannel(searchChannel);
    }

    @Override
    public void onMethodCall(@NonNull MethodCall call, @NonNull Result result) {
        HandlersFactory.getInstance().dispatchMethodHandler(call, result);
    }

    @Override
    public void onDetachedFromEngine(@NonNull FlutterPluginBinding binding) {
        // 多引擎安全：仅持有者引擎 detach 时才清理，后台引擎销毁不得破坏主引擎的 handler
        if (binding != null
                && ownerMessenger != null
                && binding.getBinaryMessenger() != ownerMessenger) {
            return;
        }
        ownerMessenger = null;
        HandlersFactory.getInstance().destroy();
    }
}
