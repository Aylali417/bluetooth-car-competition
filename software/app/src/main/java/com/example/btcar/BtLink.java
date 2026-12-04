package com.example.btcar;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 全应用共享的一条蓝牙 SPP 连接。
 *
 * HC-05 属于蓝牙串口（SPP）设备，走标准的 RFCOMM 通道，
 * 所以安卓端不需要私有协议，拿到 socket 的 OutputStream 直接写字节即可。
 *
 * 设计要点：
 * 1. 连接/写操作都在单线程 executor 里，绝不阻塞 UI 线程
 *    （socket.connect() 在信号差的教室环境里可能阻塞好几秒）。
 * 2. 单独开一个读线程，只用来感知“对方断开/掉电”，不解析任何回传数据。
 * 3. 断线时用 socket 身份判断，避免旧连接的读线程误关掉刚建立的新连接。
 */
public final class BtLink {

    private static final String TAG = "BtLink";

    /** 蓝牙串口服务（SPP）的标准 UUID，所有 HC-05/06 都用这个。 */
    private static final UUID SPP_UUID =
            UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private static final BtLink INSTANCE = new BtLink();

    public static BtLink get() {
        return INSTANCE;
    }

    public interface ConnectCallback {
        void onResult(boolean ok, String message);
    }

    public interface LinkLostListener {
        void onLinkLost();
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private BluetoothSocket socket;
    private OutputStream output;
    private volatile boolean connected;
    private volatile String deviceName = "";
    private volatile LinkLostListener lostListener;

    private BtLink() {
    }

    public boolean isConnected() {
        return connected;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setLinkLostListener(LinkLostListener listener) {
        lostListener = listener;
    }

    @SuppressLint("MissingPermission")
    public void connect(BluetoothDevice device, ConnectCallback callback) {
        io.execute(() -> {
            disconnect();   // 先清掉旧连接（如果有）

            BluetoothSocket newSocket = null;
            try {
                newSocket = device.createRfcommSocketToServiceRecord(SPP_UUID);
                newSocket.connect();

                synchronized (this) {
                    socket = newSocket;
                    output = newSocket.getOutputStream();
                    connected = true;
                }
                deviceName = safeName(device);
                startReader(newSocket);
                post(callback, true, "已连接：" + deviceName);
            } catch (IOException | SecurityException e) {
                Log.w(TAG, "connect failed", e);
                if (newSocket != null) {
                    try {
                        newSocket.close();
                    } catch (IOException ignored) {
                    }
                }
                synchronized (this) {
                    connected = false;
                    output = null;
                }
                post(callback, false, "连接失败：" + e.getMessage());
            }
        });
    }

    /** 发一条 ASCII 指令；未连接时静默丢弃，调用方不需要判断。 */
    public void send(final String command) {
        if (!connected) {
            return;
        }
        io.execute(() -> {
            OutputStream out;
            BluetoothSocket current;
            synchronized (this) {
                out = output;
                current = socket;
            }
            if (!connected || out == null) {
                return;
            }
            try {
                out.write(command.getBytes(StandardCharsets.US_ASCII));
                out.flush();
            } catch (IOException e) {
                Log.w(TAG, "write failed", e);
                notifyLost(current);
            }
        });
    }

    public void disconnect() {
        BluetoothSocket old;
        synchronized (this) {
            connected = false;
            old = socket;
            socket = null;
            output = null;
        }
        if (old != null) {
            try {
                old.close();
            } catch (IOException ignored) {
            }
        }
    }

    // ------------------------------------------------------------------

    private void startReader(final BluetoothSocket s) {
        Thread readerThread = new Thread(() -> {
            byte[] buffer = new byte[64];
            try {
                InputStream in = s.getInputStream();
                // HC-05 平时不回传数据，read() 会一直阻塞；
                // 一旦返回 -1 或抛异常，说明手机/模块这一侧断了。
                while (connected && socket == s) {
                    if (in.read(buffer) < 0) {
                        break;
                    }
                }
            } catch (IOException | SecurityException ignored) {
            } finally {
                notifyLost(s);
            }
        }, "bt-reader");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    /**
     * 只有“当前 socket”出事才算掉线。
     * 否则重连时旧连接的读线程退出，会把新连接一起关掉。
     */
    private void notifyLost(BluetoothSocket source) {
        boolean wasConnected;
        synchronized (this) {
            if (socket != source) {
                return;
            }
            wasConnected = connected;
            connected = false;
            socket = null;
            output = null;
        }
        try {
            source.close();
        } catch (IOException ignored) {
        }
        if (wasConnected) {
            LinkLostListener listener = lostListener;
            if (listener != null) {
                main.post(listener::onLinkLost);
            }
        }
    }

    private void post(ConnectCallback callback, boolean ok, String message) {
        if (callback != null) {
            main.post(() -> callback.onResult(ok, message));
        }
    }

    @SuppressLint("MissingPermission")
    private static String safeName(BluetoothDevice device) {
        try {
            String name = device.getName();
            if (name != null && !name.isEmpty()) {
                return name;
            }
        } catch (SecurityException ignored) {
        }
        try {
            return device.getAddress();
        } catch (SecurityException e) {
            return "HC-05";
        }
    }
}
