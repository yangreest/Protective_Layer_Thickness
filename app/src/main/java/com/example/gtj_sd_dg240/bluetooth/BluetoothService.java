package com.example.gtj_sd_dg240.bluetooth;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.blankj.utilcode.util.SPUtils;
import com.blankj.utilcode.util.ToastUtils;
import com.inuker.bluetooth.library.Constants;
import com.inuker.bluetooth.library.connect.listener.BleConnectStatusListener;
import com.inuker.bluetooth.library.connect.response.BleNotifyResponse;

import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public class BluetoothService {

    private static volatile BluetoothService instance;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // 连接状态
    private volatile boolean isConnected = false;
    private volatile String connectedMac = null;

    // 监听器列表（线程安全）
    private final CopyOnWriteArrayList<BleConnectStateListener> connectListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<BleDataCallback> dataCallbacks = new CopyOnWriteArrayList<>();

    // 内部监听器
    private BleConnectStatusListener internalConnectListener;

    // 重连配置
    private static final long RECONNECT_INTERVAL_MS = 2000;
    private boolean autoReconnectEnabled = true;
    private Runnable reconnectRunnable;

    private BluetoothService() {}

    public static BluetoothService getInstance() {
        if (instance == null) {
            synchronized (BluetoothService.class) {
                if (instance == null) {
                    instance = new BluetoothService();
                }
            }
        }
        return instance;
    }

    public String getSavedMac() {
        return SPUtils.getInstance().getString("bluetooth-mac");
    }

    public boolean isConnected() {
        return isConnected;
    }

    public boolean isConnected(String mac) {
        if (TextUtils.isEmpty(mac)) return false;
        return com.inuker.bluetooth.library.BluetoothManager.getConnectStatus(mac);
    }

    public void startAutoReconnect() {
        startAutoReconnect(true);
    }

    public void startAutoReconnect(boolean enableAutoConnect) {
        this.autoReconnectEnabled = enableAutoConnect;

        String mac = getSavedMac();
        if (TextUtils.isEmpty(mac)) {
            return;
        }

        // 注册内部连接状态监听器
        registerInternalListener(mac);

        // 如果已连接，设置状态并注册数据通知
        if (isConnected(mac)) {
            isConnected = true;
            connectedMac = mac;
            registerDataNotify(mac);
        }

        // 启动重连定时器
        if (enableAutoConnect) {
            startReconnectTimer(mac);
        }
    }

    public void stopAutoReconnect() {
        autoReconnectEnabled = false;
        stopReconnectTimer();

        String mac = getSavedMac();
        if (!TextUtils.isEmpty(mac)) {
            unregisterInternalListener(mac);
        }
    }

    private void registerInternalListener(String mac) {
        if (internalConnectListener != null) {
            // 先注销旧的
            com.inuker.bluetooth.library.BluetoothManager.unregisterConnectStatusListener(
                mac, internalConnectListener);
        }

        internalConnectListener = new BleConnectStatusListener() {
            @Override
            public void onConnectStatusChanged(String deviceMac, int status) {
                mainHandler.post(() -> {
                    if (status == Constants.STATUS_CONNECTED) {
                        isConnected = true;
                        connectedMac = deviceMac;
                        // 连接成功后注册数据通知
                        registerDataNotify(deviceMac);
                        // 通知所有监听器
                        notifyConnectStateChanged(true);
                        ToastUtils.showLong("连接成功，请检测");
                    } else if (status == Constants.STATUS_DISCONNECTED) {
                        isConnected = false;
                        // 断开时取消数据通知
                        com.inuker.bluetooth.library.BluetoothManager.unNotifyBluetoothDevice(deviceMac);
                        // 通知所有监听器
                        notifyConnectStateChanged(false);
                    }
                });
            }
        };

        com.inuker.bluetooth.library.BluetoothManager.registerConnectStatusListener(
            mac, internalConnectListener);
    }

    private void unregisterInternalListener(String mac) {
        if (internalConnectListener != null && !TextUtils.isEmpty(mac)) {
            com.inuker.bluetooth.library.BluetoothManager.unregisterConnectStatusListener(
                mac, internalConnectListener);
            internalConnectListener = null;
        }
    }

    private void registerDataNotify(String mac) {
        if (TextUtils.isEmpty(mac)) return;

        com.inuker.bluetooth.library.BluetoothManager.notifyBluetoothDevice(
            mac, new BleNotifyResponse() {
                @Override
                public void onNotify(UUID service, UUID character, byte[] value) {
                    // 分发数据给所有回调
                    for (BleDataCallback callback : dataCallbacks) {
                        mainHandler.post(() -> callback.onDataReceived(value));
                    }
                }

                @Override
                public void onResponse(int code) {
                    if (code != 0) {
                        // 通知注册失败
                        for (BleDataCallback callback : dataCallbacks) {
                            callback.onNotifyRegisterFailed(code);
                        }
                    }
                }
            });
    }

    private void startReconnectTimer(String mac) {
        stopReconnectTimer();

        reconnectRunnable = () -> {
            if (!autoReconnectEnabled) return;

            if (!isConnected(mac)) {
                // 尝试连接
                com.inuker.bluetooth.library.BluetoothManager.connectBluetoothDevice(
                    mac, connected -> {
                        // 连接回调处理
                    });
            }

            // 继续下一次检查
            if (autoReconnectEnabled) {
                mainHandler.postDelayed(reconnectRunnable, RECONNECT_INTERVAL_MS);
            }
        };

        mainHandler.post(reconnectRunnable);
    }

    private void stopReconnectTimer() {
        if (reconnectRunnable != null) {
            mainHandler.removeCallbacks(reconnectRunnable);
            reconnectRunnable = null;
        }
    }

    public void registerConnectListener(BleConnectStateListener listener) {
        if (!connectListeners.contains(listener)) {
            connectListeners.add(listener);
            // 立即通知当前状态
            listener.onConnectStateChanged(isConnected);
        }
    }

    public void unregisterConnectListener(BleConnectStateListener listener) {
        connectListeners.remove(listener);
    }

    public void registerDataCallback(BleDataCallback callback) {
        if (!dataCallbacks.contains(callback)) {
            dataCallbacks.add(callback);
        }
    }

    public void unregisterDataCallback(BleDataCallback callback) {
        dataCallbacks.remove(callback);
    }

    private void notifyConnectStateChanged(boolean connected) {
        for (BleConnectStateListener listener : connectListeners) {
            listener.onConnectStateChanged(connected);
        }
    }

    public void writeData(byte[] data) {
        String mac = getSavedMac();
        if (TextUtils.isEmpty(mac)) return;

        com.inuker.bluetooth.library.BluetoothManager.writeBluetooth(mac, data);
    }

    public void disconnect() {
        String mac = getSavedMac();
        if (!TextUtils.isEmpty(mac)) {
            com.inuker.bluetooth.library.BluetoothManager.unConnect(mac);
        }
        isConnected = false;
        connectedMac = null;
    }

    public void cleanup() {
        stopAutoReconnect();
        connectListeners.clear();
        dataCallbacks.clear();
        isConnected = false;
        connectedMac = null;
    }
}
