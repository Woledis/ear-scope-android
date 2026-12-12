# 保留 JS 桥接类与方法，避免混淆后失效
-keep class com.example.earscope.MainActivity$JsBridge { *; }
-keepclassmembers class com.example.earscope.MainActivity$JsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
