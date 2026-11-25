package com.example.gtj_sd_dg240.bluetooth;

public interface BleDataCallback {

    void onDataReceived(byte[] data);

    default void onNotifyRegisterFailed(int errorCode) {}
}
