package com.example.gtj_sd_dg240.utils;

import android.util.Log;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class OptimizedDataProcessor {
    private static final String TAG = "DataProcessor";

    private static final int MAX_DISPLACEMENT = 10000;
    //锁
    private final Object lock = new Object();
    //线程安全的阻塞队列
    private final LinkedBlockingQueue<byte[]> dataQueue = new LinkedBlockingQueue<>(2000);
    //处理线程的状态
    private volatile boolean isProcessing;

    private volatile boolean isShutdown;
    //正在被处理的数据
    private byte[] currentByte;
    //数据回调
    private final DataProcessor dataProcessor;

    public interface DataProcessor {
        //子线程
        void processData(int displacement, int signal, String frameData);
    }

    public OptimizedDataProcessor(DataProcessor dataProcessor) {
        this.dataProcessor = dataProcessor;
    }

    public void receiveDataOptimized(byte[] data) {
        if (isShutdown) {
            return;
        }

        boolean offered = dataQueue.offer(data);
        if (!offered) {
            Log.e(TAG, "数据队列已满，丢弃 " + data.length + " 字节");
            return;
        }

        synchronized (lock) {
            if (!isProcessing) {
                isProcessing = true;
                startProcessingThread();
            }
        }
    }

    private void startProcessingThread() {
        new Thread(() -> {
            try {
                while (true) {
                    //取数据
                    byte[] data = dataQueue.poll(10, TimeUnit.MILLISECONDS);
                    //
                    if (data == null) {
                        synchronized (lock) {
                            //空队列时跳出循环
                            if (dataQueue.isEmpty()) {
                                isProcessing = false;
                                break;
                            }
                        }
                    } else {
                        treatData(data);  //拼接及处理数据
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }).start();
    }

    private void treatData(byte[] data) {
        currentByte = ByteArrayUtils.concat(currentByte, data);
        int pos = 0;
        int len = currentByte.length;
        while (true) {

            int index = -1;
            for (int i = pos; i <= len - 2; i++) {
                if (currentByte[i] == (byte) 0xF1 && currentByte[i + 1] == (byte) 0x00) {
                    index = i;
                    break;
                }
            }
            if (index == -1) {

                if (len - pos > 1) {
                    pos = len - 1;
                }
                break;
            }
            if (index > pos) {

                pos = index;
            }
            if (len - pos < 7) {

                break;
            }
            if (currentByte[pos + 6] != (byte) 0xFF) {

                pos++;
                continue;
            }

            processData(ByteArrayUtils.subarrayLength(currentByte, pos, 7));
            pos += 7;
        }

        if (pos > 0) {
            currentByte = ByteArrayUtils.subarrayFrom(currentByte, pos);
        }
    }

    public void shutdown() {
        isShutdown = true;
        dataQueue.clear();
        synchronized (lock) {
            isProcessing = false;
        }
    }

    private static final char[] HEX_DIGITS = "0123456789ABCDEF".toCharArray();

    private void processData(byte[] data) {
        //位移（大端2字节）
        int displacement = ((data[4] & 0xFF) << 8) | (data[5] & 0xFF);
        //信号（大端3字节）
        int signal = ((data[1] & 0xFF) << 16) | ((data[2] & 0xFF) << 8) | (data[3] & 0xFF);
        //
        if (signal > 30000) {
            return;
        }
        if (displacement > MAX_DISPLACEMENT) {
            Log.e(TAG, "异常位移丢弃 frame=" + toFrameString(data));
            return;
        }
        dataProcessor.processData(displacement, signal, toFrameString(data));
    }

    private static String toFrameString(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 4 + 2).append('[');
        for (int i = 0; i < data.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(HEX_DIGITS[(data[i] >> 4) & 0xF]).append(HEX_DIGITS[data[i] & 0xF]);
        }
        return sb.append(']').toString();
    }
}
