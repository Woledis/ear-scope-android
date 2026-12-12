package com.example.earscope;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 耳镜助手 · 简洁版
 * 原生壳：WebView 加载 assets/index.html，负责摄像头权限、文件选择与照片保存。
 */
public class MainActivity extends Activity {

    private static final int REQ_CAMERA = 1001;
    private static final int REQ_FILE = 1002;

    private WebView web;
    private ValueCallback<Uri[]> filePathCallback;
    private MjpegReceiver mjpeg;

    /** 把设备实时帧推给网页: window.onDeviceFrame(dataUrl) */
    private void pushFrame(final byte[] jpeg, final int w, final int h) {
        web.post(new Runnable() {
            @Override
            public void run() {
                try {
                    String b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP);
                    web.evaluateJavascript("javascript:window.onDeviceFrame && window.onDeviceFrame('data:image/jpeg;base64," + b64 + "'," + w + "," + h + ")", null);
                } catch (Exception ignored) {}
            }
        });
    }

    private void pushStatus(final String msg) {
        web.post(new Runnable() {
            @Override
            public void run() {
                try {
                    String safe = msg.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ");
                    web.evaluateJavascript("javascript:window.onDeviceStatus && window.onDeviceStatus('" + safe + "')", null);
                } catch (Exception ignored) {}
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new ChromeClient());
        web.addJavascriptInterface(new JsBridge(), "AndroidBridge");

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }

        web.loadUrl("file:///android_asset/index.html");
    }

    private class ChromeClient extends WebChromeClient {
        @Override
        public void onPermissionRequest(final PermissionRequest request) {
            // WebView 内 navigator.mediaDevices.getUserMedia 触发；授予摄像头权限
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    request.grant(request.getResources());
                }
            });
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (filePathCallback != null) filePathCallback.onReceiveValue(null);
            filePathCallback = cb;
            Intent intent = params.createIntent();
            intent.setType("video/*");
            try {
                startActivityForResult(Intent.createChooser(intent, "选择视频"), REQ_FILE);
            } catch (Exception e) {
                filePathCallback = null;
                Toast.makeText(MainActivity.this, "无法打开文件选择器", Toast.LENGTH_SHORT).show();
                return false;
            }
            return true;
        }

        @Override
        public boolean onConsoleMessage(ConsoleMessage cm) {
            return true;
        }
    }

    /**
     * JS 桥：把页面里拍下的照片保存到系统相册。
     */
    private class JsBridge {
        @JavascriptInterface
        public void savePhoto(final String dataUrl, final String name) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        String base64 = dataUrl.substring(dataUrl.indexOf(",") + 1);
                        byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                        Bitmap bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bm == null) throw new IllegalArgumentException("图片数据无效");

                        String fileName = name + "_" + stamp() + ".jpg";
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
                        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                                    Environment.DIRECTORY_PICTURES + "/EarScope");
                            cv.put(MediaStore.Images.Media.IS_PENDING, 1);
                        }
                        Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                        if (uri == null) throw new IllegalStateException("无法写入相册");
                        OutputStream os = getContentResolver().openOutputStream(uri);
                        if (os == null) throw new IllegalStateException("无法打开输出流");
                        bm.compress(Bitmap.CompressFormat.JPEG, 92, os);
                        os.close();
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            cv.clear();
                            cv.put(MediaStore.Images.Media.IS_PENDING, 0);
                            getContentResolver().update(uri, cv, null, null);
                        }
                        Toast.makeText(MainActivity.this, "照片已保存到相册", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this, "保存失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }

        @JavascriptInterface
        public void toast(final String msg) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                }
            });
        }

        /** 启动设备 MJPEG 直连。ip 为设备热点网关(默认 192.168.0.123) */
        @JavascriptInterface
        public void startMjpeg(final String ip) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (mjpeg != null && mjpeg.isRunning()) mjpeg.stop();
                        mjpeg = new MjpegReceiver(new MjpegReceiver.FrameCallback() {
                            @Override public void onFrame(byte[] jpeg, int width, int height) {
                                pushFrame(jpeg, width, height);
                            }
                            @Override public void onStatus(String status) {
                                pushStatus(status);
                            }
                        });
                        String host = (ip == null || ip.trim().isEmpty()) ? "192.168.0.123" : ip.trim();
                        mjpeg.start(host, 56182);
                    } catch (Exception e) {
                        pushStatus("启动失败: " + e.getMessage());
                    }
                }
            });
        }

        @JavascriptInterface
        public void stopMjpeg() {
            if (mjpeg != null) { mjpeg.stop(); mjpeg = null; }
            pushStatus("已断开设备");
        }

        /** 发送设备控制命令(cmd/value 为命令码与参数) */
        @JavascriptInterface
        public void sendDeviceCmd(final int cmd, final int value) {
            if (mjpeg != null) mjpeg.sendCommand(cmd, value);
        }

        /** 探测设备（异步），结果回调 window.onProbeResult(json) */
        @JavascriptInterface
        public void probeDevice() {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final DeviceProbe.Result r = DeviceProbe.probe();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            String json = r == null
                                    ? "{\"ok\":false}"
                                    : "{\"ok\":true,\"host\":\"" + r.host + "\",\"url\":\""
                                            + (r.url == null ? "" : r.url) + "\",\"port\":" + r.port
                                            + ",\"detail\":\"" + r.detail + "\"}";
                            web.evaluateJavascript("javascript:window.onProbeResult && window.onProbeResult(" + json + ")", null);
                        }
                    });
                }
            }).start();
        }
    }

    private String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE && filePathCallback != null) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
            filePathCallback.onReceiveValue(result);
            filePathCallback = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA && grantResults.length > 0
                && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "未授予摄像头权限，可使用演示画面或本地视频", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && web.canGoBack()) {
            web.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (mjpeg != null) { mjpeg.stop(); mjpeg = null; }
        if (web != null) {
            ViewGroup parent = (ViewGroup) web.getParent();
            if (parent != null) parent.removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }
}
