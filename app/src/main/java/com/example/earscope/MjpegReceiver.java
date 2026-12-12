package com.example.earscope;

import android.util.Log;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * JesHome / MZ 耳勺设备 MJPEG 流接收器。
 *
 * 协议(经真机抓包逆向确认, 端口 UDP 8031):
 *  设备 -> 手机: 每包 24 字节头 + JPEG 数据分片
 *    头: 66 [type] [?][?] [..] [seg_lo][seg_hi] [..]
 *    type: 0x01 = 帧开始, 0x03 = 帧中数据, 0x02 = 帧结束
 *    payload 从偏移 24 开始, 拼接后是一个完整 JPEG (FF D8 ... FF D9)
 *  手机 -> 设备: 24 字节心跳  99 99 01 00 + 20*00 (周期性发送保持流)
 */
public class MjpegReceiver {

    private static final String TAG = "MjpegReceiver";
    public static final int DEVICE_PORT = 8031;

    public interface FrameCallback {
        void onFrame(byte[] jpeg, int width, int height);
        void onStatus(String status);
    }

    private final FrameCallback callback;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private DatagramSocket socket;
    private Thread recvThread, heartThread;
    private String deviceIp;

    public MjpegReceiver(FrameCallback callback) {
        this.callback = callback;
    }

    public boolean isRunning() {
        return running.get();
    }

    /** 启动接收, localPort 用抓包确认的 56182, 若被占用系统会自动换端口 */
    public void start(String ip, int localPort) {
        if (running.get()) return;
        this.deviceIp = ip;
        try {
            socket = new DatagramSocket(localPort);
            socket.setSoTimeout(3000);
            socket.setReceiveBufferSize(1 << 20);
        } catch (Exception e) {
            callback.onStatus("端口绑定失败: " + e.getMessage());
            return;
        }
        running.set(true);
        callback.onStatus("正在接收 " + ip + ":" + DEVICE_PORT);

        recvThread = new Thread(new Runnable() {
            @Override public void run() { receiveLoop(); }
        }, "mjpeg-recv");
        recvThread.start();

        // 心跳线程: 每 2 秒发一次 24 字节保持包
        heartThread = new Thread(new Runnable() {
            @Override public void run() { heartbeatLoop(); }
        }, "mjpeg-heart");
        heartThread.start();
    }

    private void receiveLoop() {
        ByteArrayOutputStream frame = new ByteArrayOutputStream(256 * 1024);
        boolean inFrame = false;
        byte[] buf = new byte[65535];
        while (running.get()) {
            try {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                socket.receive(pkt);
                byte[] d = pkt.getData();
                int len = pkt.getLength();
                if (len < 25) continue;
                int type = d[1] & 0xff;
                int payloadLen = len - 24;

                if (type == 0x01) {
                    // 新帧
                    frame.reset();
                    inFrame = true;
                    frame.write(d, 24, payloadLen);
                } else if (type == 0x03 && inFrame) {
                    frame.write(d, 24, payloadLen);
                } else if (type == 0x02 && inFrame) {
                    frame.write(d, 24, payloadLen);
                    byte[] jpeg = frame.toByteArray();
                    inFrame = false;
                    if (jpeg.length > 1000 && jpeg[0] == (byte) 0xff && jpeg[1] == (byte) 0xd8) {
                        // 从 JPEG SOF0 标记解析宽高
                        int[] wh = parseJpegSize(jpeg);
                        callback.onFrame(jpeg, wh[0], wh[1]);
                    }
                }
            } catch (java.net.SocketTimeoutException e) {
                // 超时正常, 继续等待
            } catch (Exception e) {
                if (running.get()) Log.w(TAG, "recv: " + e.getMessage());
            }
        }
    }

    /** 心跳: 99 99 01 00 + 20*00 */
    private void heartbeatLoop() {
        byte[] beat = new byte[24];
        beat[0] = (byte) 0x99; beat[1] = (byte) 0x99; beat[2] = 0x01;
        try {
            InetAddress addr = InetAddress.getByName(deviceIp);
            while (running.get()) {
                try {
                    socket.send(new DatagramPacket(beat, beat.length, addr, DEVICE_PORT));
                    Thread.sleep(2000);
                } catch (InterruptedException ie) {
                    break;
                } catch (Exception e) {
                    if (running.get()) Log.w(TAG, "heart: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            callback.onStatus("心跳失败: " + e.getMessage());
        }
    }

    /**
     * 控制命令帧(逆向方向: 与心跳同魔数).
     * cmd 命令码, value 参数. 具体命令号需结合原生库 CMD_SET_* 推断,
     * 当前保留通用构造, 便于后续按设备型号适配.
     */
    public void sendCommand(int cmd, int value) {
        if (!running.get() || socket == null) return;
        byte[] p = new byte[24];
        p[0] = (byte) 0x99; p[1] = (byte) 0x99;
        p[2] = (byte) (cmd & 0xff);
        p[3] = (byte) ((cmd >> 8) & 0xff);
        p[4] = (byte) (value & 0xff);
        p[5] = (byte) ((value >> 8) & 0xff);
        try {
            socket.send(new DatagramPacket(p, p.length, InetAddress.getByName(deviceIp), DEVICE_PORT));
        } catch (Exception e) {
            Log.w(TAG, "cmd: " + e.getMessage());
        }
    }

    public void stop() {
        running.set(false);
        if (socket != null) {
            socket.close();
            socket = null;
        }
        if (heartThread != null) heartThread.interrupt();
        if (recvThread != null) recvThread.interrupt();
    }

    /** 从 JPEG 的 SOF0 (FF C0) 标记读宽高 */
    private static int[] parseJpegSize(byte[] j) {
        int i = 2;
        while (i + 9 < j.length) {
            if (j[i] == (byte) 0xff && j[i + 1] == (byte) 0xc0) {
                int h = ((j[i + 5] & 0xff) << 8) | (j[i + 6] & 0xff);
                int w = ((j[i + 7] & 0xff) << 8) | (j[i + 8] & 0xff);
                if (w > 0 && h > 0) return new int[]{w, h};
            }
            i++;
        }
        return new int[]{640, 480};
    }
}
