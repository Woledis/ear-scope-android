package com.example.earscope;

import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 设备探测模块。
 *
 * 从 base.apk（JesHome Smart Ear Scope）静态分析得到的线索：
 *  - 设备热点网关默认 IP：192.168.10.123（其次 192.168.0.123）
 *  - 原生库内置 ffmpeg，支持 RTSP / H.264 / MJPEG
 *  - 库内默认拉流示例：rtsp://10.10.10.254:554/live
 *  - 命令魔数：0x9999；命令常量：CMD_SET_LAMP / CMD_SET_RESOLUTION / ...
 *  - 原生命令函数中使用数值 50000（超时或端口）
 *
 * 私有流的完整字节格式需要真机抓包才能确定，这里用标准协议探测，
 * 命中后用 WebView 可播放的 MJPEG 地址返回给界面。
 */
public final class DeviceProbe {

    public static final String TAG = "EarScopeProbe";
    public static final String DEFAULT_GATEWAY = "192.168.10.123";

    /** 常见的设备热点网关候选 */
    private static final String[] HOSTS = {
            "192.168.10.123",
            "192.168.0.123",
            "192.168.1.1",
            "192.168.4.1",
            "10.10.10.254"
    };

    /** 常见 MJPEG / HTTP 视频路径 */
    private static final String[] MJPEG_PATHS = {
            "/?action=stream",
            "/videostream.cgi",
            "/video/mjpeg",
            "/mjpeg",
            "/stream",
            "/live"
    };

    /** 常见命令/视频端口 */
    private static final int[] PORTS = {80, 8080, 554, 8888, 50000};

    public static class Result {
        public final String host;
        public final String url;      // 可用于 <img> 播放的 MJPEG 地址
        public final int port;
        public final String detail;

        Result(String host, String url, int port, String detail) {
            this.host = host;
            this.url = url;
            this.port = port;
            this.detail = detail;
        }
    }

    /** 在主线程之外调用；返回第一个可用结果，否则返回 null */
    public static Result probe() {
        for (String host : HOSTS) {
            if (!reachable(host, 80, 400) && !reachable(host, 8080, 400)) {
                continue;
            }
            for (int port : new int[]{80, 8080}) {
                for (String path : MJPEG_PATHS) {
                    String url = "http://" + host + ":" + port + path;
                    if (isMjpeg(url)) {
                        return new Result(host, url, port, "MJPEG 视频流");
                    }
                }
            }
            // 记录开放的私有命令端口
            List<Integer> open = new ArrayList<>();
            for (int port : PORTS) {
                if (reachable(host, port, 300)) open.add(port);
            }
            if (!open.isEmpty()) {
                return new Result(host, null, open.get(0),
                        "开放端口 " + open + "；未发现标准 MJPEG 流");
            }
        }
        return null;
    }

    private static boolean reachable(String host, int port, int timeout) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), timeout);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    /** 判断一个 HTTP 地址是否返回 multipart/x-mixed-replace（MJPEG） */
    private static boolean isMjpeg(String url) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(url.split(":")[1].substring(2),
                    Integer.parseInt(url.split(":")[2].split("/")[0])), 500);
            s.setSoTimeout(800);
            String path = url.substring(url.indexOf('.') + 1);
            path = url.substring(url.indexOf('/', url.indexOf("//") + 2));
            String req = "GET " + path + " HTTP/1.0\r\nHost: " + s.getInetAddress().getHostAddress() + "\r\n\r\n";
            OutputStream os = s.getOutputStream();
            os.write(req.getBytes(StandardCharsets.US_ASCII));
            os.flush();
            InputStream in = s.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.ISO_8859_1));
            String line;
            int n = 0;
            while ((line = br.readLine()) != null && n++ < 30) {
                if (line.toLowerCase().contains("multipart/x-mixed-replace")) return true;
                if (line.trim().isEmpty()) break;
            }
        } catch (Exception e) {
            Log.d(TAG, "probe " + url + " -> " + e.getMessage());
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
        return false;
    }

    /**
     * 私有命令帧构造（基于 0x9999 魔数线索，供真机抓包校验后启用）。
     * cmd 常量见 README 的 CMD_* 列表。
     */
    public static byte[] buildCommand(int cmd, byte[] payload) {
        int len = payload == null ? 0 : payload.length;
        byte[] frame = new byte[8 + len];
        frame[0] = (byte) 0x99;
        frame[1] = (byte) 0x99;
        frame[2] = (byte) (cmd & 0xff);
        frame[3] = (byte) ((cmd >> 8) & 0xff);
        frame[4] = (byte) (len & 0xff);
        frame[5] = (byte) ((len >> 8) & 0xff);
        frame[6] = 0x00;
        frame[7] = 0x00;
        if (payload != null) System.arraycopy(payload, 0, frame, 8, len);
        return frame;
    }
}
