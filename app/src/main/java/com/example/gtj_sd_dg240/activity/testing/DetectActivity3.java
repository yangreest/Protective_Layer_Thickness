package com.example.gtj_sd_dg240.activity.testing;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.blankj.utilcode.util.SPUtils;
import com.blankj.utilcode.util.SizeUtils;
import com.blankj.utilcode.util.ToastUtils;
import com.example.gtj_sd_dg240.R;
import com.example.gtj_sd_dg240.activity.start.BaseActivity;
import com.example.gtj_sd_dg240.databinding.ActDetect3Binding;
import com.example.gtj_sd_dg240.model.ProtectRecordBean;
import com.example.gtj_sd_dg240.model.ScanPointBean;
import com.example.gtj_sd_dg240.utils.Aa55FrameDataProcessor;
import com.example.gtj_sd_dg240.utils.AbnormalPointFilter;
import com.example.gtj_sd_dg240.utils.CustomMediaPlayer;
import com.example.gtj_sd_dg240.utils.InversionModel;
import com.example.gtj_sd_dg240.utils.Optimized10ElementTrimmedMeanUtils;
import com.example.gtj_sd_dg240.utils.ProtectRecordExporter;
import com.example.gtj_sd_dg240.utils.ProtectRecordStore;
import com.example.gtj_sd_dg240.utils.ScanPointFinder;
import com.example.gtj_sd_dg240.utils.StringUtils;
import com.example.gtj_sd_dg240.view.CurveChartView;
import com.example.gtj_sd_dg240.view.RecordListDialog;
import com.example.gtj_sd_dg240.view.StyleAlertDialog;
import com.example.gtj_sd_dg240.view.StyleInputDialog;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.inuker.bluetooth.library.BluetoothManager;
import com.inuker.bluetooth.library.Constants;
import com.inuker.bluetooth.library.connect.listener.BleConnectStatusListener;
import com.inuker.bluetooth.library.connect.response.BleNotifyResponse;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 保护层厚度预测（参照 E:\Code\_v1 的预测流程）。
 * <p>
 * 流程：蓝牙采集 10 条扫描路径曲线 → 自动寻点（波峰/波谷归属到 30 个测点）
 * → 人工微调 → 分量几何均值 → 反演模型给出（判别直径, 保护层厚度）。
 * <p>
 * 步骤流程指导、曲线交互微调、次优直径 / 置信比 / 判别清晰度等辅助验证手段均在本界面完成。
 */
@SuppressLint({"SetTextI18n", "DefaultLocale"})
public class DetectActivity3 extends BaseActivity<ActDetect3Binding> {

    private static final String MODEL_ASSET = "model_inversion.json";
    /** 一条路径至少需要的采样点数。 */
    private static final int MIN_POINTS = 20;
    private static final String INFO_DEFAULT = "点击曲线上的测点可选中，按住可左右拖动微调";
    /** 蓝牙设备 MAC 的本地存储键。 */
    private static final String SP_BLE_MAC = "bluetooth-mac";
    /** 导出记录到公共目录时的存储权限请求码（仅 Android 9 及以下需要）。 */
    private static final int REQ_EXPORT_STORAGE = 101;

    // ------------------------------------------------------------------ 数据
    /** 路径编号（1~10）-> 滑动的距离序列 / 信号序列（已按设备校准）。 */
    private final Map<Integer, List<Integer>> pathDisp = new LinkedHashMap<>();
    private final Map<Integer, List<Integer>> pathSig = new LinkedHashMap<>();
    /** 路径编号 -> 设备原始采集的距离 / 信号序列（未做异常点剔除，仅存档备查）。 */
    private final Map<Integer, List<Integer>> pathRawDisp = new LinkedHashMap<>();
    private final Map<Integer, List<Integer>> pathRawSig = new LinkedHashMap<>();
    /** 路径编号 -> 采集结束时剔除的异常点数。 */
    private final Map<Integer, Integer> pathRemoved = new LinkedHashMap<>();
    private final Map<Integer, ScanPointFinder.Curve> curves = new LinkedHashMap<>();
    /** 人工微调后的测点下标（优先于自动寻点结果）。 */
    private final Map<String, Integer> manualIndex = new LinkedHashMap<>();
    private final List<TextView> pathItemViews = new ArrayList<>();
    private final List<Integer> bufferDisp = new ArrayList<>();
    private final List<Integer> bufferSig = new ArrayList<>();

    private List<Integer> calibrationStandardList = new ArrayList<>();
    private List<Integer> calibrationList = new ArrayList<>();
    private Aa55FrameDataProcessor dataProcessor;
    private Optimized10ElementTrimmedMeanUtils meanUtils;   //平均信号
    private BleConnectStatusListener bleConnectStatusListener;
    private String spMac;
    private Handler mainHandler;
    private MediaPlayer mediaPlayer;
    private InversionModel model;
    private ScanPointFinder.ExtractResult extractResult;
    private InversionModel.Result lastResult;
    private Map<String, Double> lastComponents = new LinkedHashMap<>();
    private List<String> lastWarnings = new ArrayList<>();
    /** 当前记录名称（已保存或已加载），为空表示尚未命名。 */
    private String recordName = "";
    /** 存在未保存的改动。 */
    private boolean dataDirty;
    private RecordListDialog recordDialog;

    private int currentPath = 1;
    private String selectedCol = "";
    private double[] curY = new double[0];
    private int[] curX = new int[0];
    private volatile boolean collecting;

    @Override
    protected int getActivityFlags() {
        //本页面参照 CorrosionDetectActivity2 自行管理蓝牙连接与 Notify，不使用 BluetoothService 的自动重连与数据回调
        return FLAG_HIDE_NAVIGATION;
    }

    @Override
    protected ActDetect3Binding getBinding() {
        return ActDetect3Binding.inflate(getLayoutInflater());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initView();
    }

    private void initView() {
        mainHandler = new Handler(Looper.getMainLooper());
        setHideKeyboard();
        binding.navigationBar.setTitleText("保护层厚度预测");
        initBatteryReceiver(binding.navigationBar);
        initBluetoothStatus(binding.navigationBar);
        mediaPlayer = CustomMediaPlayer.getMediaPlayer(null);
        calibrationSignalValue();
        loadModel();
        initDataProcessor();
        initBluetooth();
        initPathList();
        binding.chart.setOnChartListener(chartListener);
        binding.btnStartStop.setOnClickListener(this::onViewClicked);
        binding.btnRecollect.setOnClickListener(this::onViewClicked);
        binding.btnPrevPath.setOnClickListener(this::onViewClicked);
        binding.btnNextPath.setOnClickListener(this::onViewClicked);
        binding.btnPrevPoint.setOnClickListener(this::onViewClicked);
        binding.btnNextPoint.setOnClickListener(this::onViewClicked);
        binding.btnNudgeLeft.setOnClickListener(this::onViewClicked);
        binding.btnNudgeRight.setOnClickListener(this::onViewClicked);
        binding.btnResetPoint.setOnClickListener(this::onViewClicked);
        binding.btnReanalyze.setOnClickListener(this::onViewClicked);
        binding.btnSave.setOnClickListener(this::onViewClicked);
        binding.btnRecords.setOnClickListener(this::onViewClicked);
        binding.btnClear.setOnClickListener(this::onViewClicked);
        binding.btnBack.setOnClickListener(this::onViewClicked);
        refreshStepPanel();
        refreshChart();
        refreshResult();
        refreshRecordPanel();
    }

    // ------------------------------------------------------------------ 初始化

    private void calibrationSignalValue() {
        String strStandard = SPUtils.getInstance().getString("calibration-standard-list");
        String strCalibration = SPUtils.getInstance().getString("calibration-list");
        List<Integer> standard = new Gson().fromJson(strStandard, new TypeToken<List<Integer>>() {
        }.getType());
        List<Integer> calibration = new Gson().fromJson(strCalibration, new TypeToken<List<Integer>>() {
        }.getType());
        if (standard != null) {
            calibrationStandardList = standard;
        }
        if (calibration != null) {
            calibrationList = calibration;
        }
    }

    /** 按设备校准表修正信号读数（与 DetectActivity2 口径一致）。 */
    private int getSignalValue(int value) {
        int offset = 0;
        int size = Math.min(calibrationList.size(), calibrationStandardList.size());
        for (int i = 0; i < size; i++) {
            if (value >= calibrationList.get(i)) {
                if (i - 1 >= 0) {
                    int indexMax = calibrationList.get(i - 1) - calibrationList.get(i);
                    int indexMin = 0;
                    int max = calibrationList.get(i - 1) - calibrationStandardList.get(i - 1);
                    int min = calibrationList.get(i) - calibrationStandardList.get(i);
                    int indexCurrent = value - calibrationList.get(i);
                    offset = (int) StringUtils.getRounding(
                            StringUtils.getInterpolationValue(indexMax, max, indexMin, min, indexCurrent), 0);
                }
                break;
            }
        }
        return value - offset;
    }

    private void loadModel() {
        try (InputStream is = getAssets().open(MODEL_ASSET)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int len;
            while ((len = is.read(buf)) > 0) {
                bos.write(buf, 0, len);
            }
            model = InversionModel.fromJson(new String(bos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            model = null;
            ToastUtils.showShort("模型参数加载失败：" + e.getMessage());
        }
    }

    private void initDataProcessor() {
        meanUtils = new Optimized10ElementTrimmedMeanUtils();
        //与 CorrosionDetectActivity2 一致：AA55 帧解析 → 校准 → 滑动平均 → 实时显示
        dataProcessor = new Aa55FrameDataProcessor((position, signal, frameData) -> {
            //校准信号
            int signalValue = getSignalValue(signal);
            //平均信号（仅用于实时显示，不参与曲线存储）
            int tempSignal = (int) meanUtils.addValue(signalValue);
            //切回主线程刷新实时数据显示
            mainHandler.post(() -> showRealtime(position, signal, signalValue, tempSignal));
            //缓存采集数据：每一帧（距离, 校准信号）原样写入，不做任何过滤
            treatSignal(position, signalValue);
        });
    }

    /** 实时显示当前蓝牙数据（滑动的距离 / 原始信号 / 校准后信号 / 平均信号）。 */
    private void showRealtime(int position, int rawSignal, int signalValue, int tempSignal) {
        //固定两行，避免文本长度变化导致左栏上下跳动
        binding.tvSignal.setText("距离 " + position + "　信号 " + tempSignal
                + "\n原始 " + rawSignal + "　校准 " + signalValue);
    }

    /**
     * 缓存蓝牙数据（仅采集中写入）。
     * <p>
     * 采集不做任何过滤：设备推送的每一帧（滑动的距离, 信号）均按接收顺序写入曲线，
     * 不做采样间隔节流，不剔除距离重复的点，也不做滑动平均。
     */
    private void treatSignal(int position, int signal) {
        if (!collecting) {
            return;
        }
        bufferDisp.add(position);
        bufferSig.add(signal);
        if (bufferSig.size() % 5 == 0) {
            final int size = bufferSig.size();
            final int disp = position;
            final int sig = signal;
            mainHandler.post(() -> binding.tvCollectState.setText(
                    "采集中… 已收 " + size + " 点\n距离 " + disp + "　信号 " + sig));
        }
    }

    /** 参照 CorrosionDetectActivity2：注册连接状态监听，已连接则订阅 Notify。 */
    private void initBluetooth() {
        spMac = SPUtils.getInstance().getString(SP_BLE_MAC);
        if (TextUtils.isEmpty(spMac)) {
            binding.tvSignal.setText("未绑定蓝牙设备\n请先在设置中连接");
            return;
        }
        bleConnectStatusListener = new BleConnectStatusListener() {
            @Override
            public void onConnectStatusChanged(String mac, int status) {
                if (status == Constants.STATUS_CONNECTED) {
                    notifyBluetoothDevice();
                    mainHandler.post(() -> {
                        binding.navigationBar.setIvBluetooth(true);
                        ToastUtils.showShort("蓝牙已连接");
                    });
                } else if (status == Constants.STATUS_DISCONNECTED) {
                    BluetoothManager.unNotifyBluetoothDevice(spMac);
                    mainHandler.post(() -> {
                        binding.navigationBar.setIvBluetooth(false);
                        binding.tvSignal.setText("蓝牙已断开");
                    });
                }
            }
        };
        BluetoothManager.registerConnectStatusListener(spMac, bleConnectStatusListener);
        if (BluetoothManager.getConnectStatus(spMac)) {
            notifyBluetoothDevice();
        }
    }

    /**
     * 订阅蓝牙设备的 Notify 数据推送：页面可见时把原始帧交给 AA55 解析器。
     */
    private void notifyBluetoothDevice() {
        BluetoothManager.notifyBluetoothDevice(spMac, new BleNotifyResponse() {
            @Override
            public void onNotify(UUID service, UUID character, byte[] value) {
                if (!isShow) {
                    return;
                }
                dataProcessor.receiveDataOptimized(value);
            }

            @Override
            public void onResponse(int code) {
            }
        });
    }

    private void initPathList() {
        binding.layoutPathList.removeAllViews();
        pathItemViews.clear();
        for (int p = 1; p <= ScanPointFinder.PATH_COUNT; p++) {
            TextView tv = new TextView(this);
            tv.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            int pad = SizeUtils.dp2px(3);
            tv.setPadding(pad, pad, pad, pad);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            final int path = p;
            tv.setOnClickListener(v -> selectPath(path, v));
            binding.layoutPathList.addView(tv);
            pathItemViews.add(tv);
        }
        refreshPathList();
    }

    // ------------------------------------------------------------------ 采集

    private void startCollect() {
        bufferDisp.clear();
        bufferSig.clear();
        collecting = true;
        binding.btnStartStop.setText("停止采集");
        refreshRecordPanel();
        binding.tvCollectState.setTextColor(getColor(R.color.color006F5F));
        binding.tvCollectState.setText("采集中…\n请按指导匀速推拉探头");
        ToastUtils.showShort("开始采集路径 " + currentPath);
    }

    private void stopCollect() {
        collecting = false;
        binding.btnStartStop.setText("开始采集");
        refreshRecordPanel();
        if (bufferSig.size() < MIN_POINTS) {
            bufferDisp.clear();
            bufferSig.clear();
            ToastUtils.showShort("数据过少（需≥" + MIN_POINTS + " 点），请重新采集");
            refreshStepPanel();
            return;
        }
        //原始采集数据先留存（不做任何清洗），随记录一并存档
        List<Integer> rawDisp = new ArrayList<>(bufferDisp);
        List<Integer> rawSig = new ArrayList<>(bufferSig);
        //剔除设备偶发错帧产生的异常点（孤立跳点 / 极端值），正常峰谷不受影响
        AbnormalPointFilter.Result cleaned = AbnormalPointFilter.clean(bufferDisp, bufferSig);
        if (cleaned.sig.size() < MIN_POINTS) {
            bufferDisp.clear();
            bufferSig.clear();
            ToastUtils.showShort("剔除异常点后数据过少（需≥" + MIN_POINTS + " 点），请重新采集");
            refreshStepPanel();
            return;
        }
        pathDisp.put(currentPath, cleaned.disp);
        pathSig.put(currentPath, cleaned.sig);
        pathRawDisp.put(currentPath, rawDisp);
        pathRawSig.put(currentPath, rawSig);
        pathRemoved.put(currentPath, cleaned.removed);
        bufferDisp.clear();
        bufferSig.clear();
        clearManualOfPath(currentPath);
        dataDirty = true;
        recomputeAll();
        CustomMediaPlayer.startSpeaking(this, mediaPlayer, 1);
        if (cleaned.removed > 0) {
            ToastUtils.showShort("已剔除 " + cleaned.removed + " 个异常点");
        }
        ToastUtils.showShort("路径 " + currentPath + " 采集完成，可复核测点后点「下一条」");
        //10 条路径全部采集完成 → 提示命名并保存记录
        if (pathSig.size() >= ScanPointFinder.PATH_COUNT) {
            showSaveDialog(null);
        }
    }

    private void clearManualOfPath(int path) {
        List<String> cols = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : manualIndex.entrySet()) {
            if (ScanPointFinder.sourcePathOf(entry.getKey()) == path) {
                cols.add(entry.getKey());
            }
        }
        for (String col : cols) {
            manualIndex.remove(col);
        }
        if (selectedCol.length() > 0 && ScanPointFinder.sourcePathOf(selectedCol) == path) {
            selectedCol = "";
        }
    }

    private void selectPath(int path, View trigger) {
        if (collecting) {
            warnCollecting(trigger, "切换路径");
            return;
        }
        if (path < 1 || path > ScanPointFinder.PATH_COUNT) {
            return;
        }
        currentPath = path;
        selectedCol = "";
        refreshStepPanel();
        refreshChart();
    }

    /**
     * 采集中拦截操作时的明显提示：被点击的控件与「停止采集」按钮同时抖动 + 长提示，
     * 避免用户以为按钮失灵。
     *
     * @param trigger 被点击的控件，可为 null
     * @param action  提示中「再」之后要做的操作，如「切换路径」
     */
    private void warnCollecting(View trigger, String action) {
        ToastUtils.showLong("正在采集，请先点击「停止采集」再" + action);
        if (trigger != null) {
            trigger.startAnimation(AnimationUtils.loadAnimation(this, R.anim.shake));
        }
        binding.btnStartStop.startAnimation(AnimationUtils.loadAnimation(this, R.anim.shake));
    }

    // ------------------------------------------------------------------ 计算

    /** 重新寻点 → 应用人工微调 → 重新反演。 */
    private void recomputeAll() {
        curves.clear();
        for (int p = 1; p <= ScanPointFinder.PATH_COUNT; p++) {
            List<Integer> sig = pathSig.get(p);
            if (sig == null || sig.size() < MIN_POINTS) {
                continue;
            }
            double[] y = toDouble(sig);
            int[] x = toInt(pathDisp.get(p));
            curves.put(p, ScanPointFinder.analyze(y, x, ScanPointFinder.preferPeaksOf(p)));
        }
        extractResult = ScanPointFinder.extract(curves);
        applyManual();
        refreshPathList();
        refreshStepPanel();
        refreshChart();
        refreshResult();
    }

    private void applyManual() {
        if (extractResult == null) {
            return;
        }
        for (Map.Entry<String, Integer> entry : manualIndex.entrySet()) {
            ScanPointBean bean = extractResult.points.get(entry.getKey());
            if (bean == null) {
                continue;
            }
            ScanPointFinder.Curve c = curves.get(bean.path);
            int idx = entry.getValue();
            if (c == null || !c.valid || idx < 0 || idx >= c.y.length) {
                continue;
            }
            int autoIndex = bean.index;
            bean.index = idx;
            bean.value = ScanPointFinder.avg3(c.y, idx);
            bean.manual = true;
            bean.review = false;
            bean.note = "人工微调至点" + (idx + 1)
                    + (autoIndex >= 0 ? "（自动寻点为点" + (autoIndex + 1) + "）" : "（自动寻点未取到）");
        }
    }

    // ------------------------------------------------------------------ 界面

    private void refreshPathList() {
        for (int p = 1; p <= pathItemViews.size(); p++) {
            TextView tv = pathItemViews.get(p - 1);
            List<Integer> sig = pathSig.get(p);
            ScanPointFinder.Curve c = curves.get(p);
            String state;
            if (sig == null) {
                state = "未采集";
            } else if (c == null || !c.valid) {
                state = sig.size() + "点 数据过少";
            } else {
                state = sig.size() + "点 " + c.getTag() + (c.isOk() ? " ✔" : " ⚠");
            }
            tv.setText("路径" + p + "　" + pathShort(p) + "　" + state);
            boolean cur = p == currentPath;
            tv.setBackgroundColor(getColor(cur ? R.color.colorF2F8F8 : R.color.colorFFF));
            tv.setTextColor(getColor(cur ? R.color.color006F5F : R.color.color333));
        }
        refreshRecordPanel();
    }

    /** 刷新记录名与「保存记录」按钮状态（10 条路径全部采集完成后才允许保存）。 */
    private void refreshRecordPanel() {
        boolean complete = pathSig.size() >= ScanPointFinder.PATH_COUNT;
        boolean canSave = complete && !collecting;
        binding.btnSave.setEnabled(canSave);
        binding.btnSave.setBackgroundResource(canSave
                ? R.drawable.bg_button_btn_green : R.drawable.bg_button_gray);
        String state = TextUtils.isEmpty(recordName)
                ? "记录：未保存"
                : "记录：" + recordName + (dataDirty ? "（有未保存修改）" : "");
        binding.tvRecordName.setText(state);
    }

    private void refreshStepPanel() {
        binding.tvProgress.setText("进度：已采集 " + pathSig.size() + " / " + ScanPointFinder.PATH_COUNT + " 条");
        binding.tvPathTitle.setText(ScanPointFinder.pathTitle(currentPath));
        binding.tvPathGuide.setText(ScanPointFinder.pathGuide(currentPath));
        binding.tvPathPoints.setText("本条测点：" + ScanPointFinder.pathPoints(currentPath));
        binding.btnStartStop.setText(collecting ? "停止采集" : "开始采集");
        if (collecting) {
            return;
        }
        List<Integer> sig = pathSig.get(currentPath);
        ScanPointFinder.Curve c = curves.get(currentPath);
        if (sig == null) {
            binding.tvCollectState.setTextColor(getColor(R.color.colorFF9600));
            binding.tvCollectState.setText("未采集\n点击「开始采集」后按指导推拉探头");
        } else if (c == null || !c.valid) {
            binding.tvCollectState.setTextColor(getColor(R.color.colorFF3B30));
            binding.tvCollectState.setText("已采集 " + sig.size() + " 点\n数据不足以识别峰谷，请重采");
        } else {
            boolean ok = c.isOk();
            binding.tvCollectState.setTextColor(getColor(ok ? R.color.color006F5F : R.color.colorFF9600));
            binding.tvCollectState.setText("已采集 " + sig.size() + " 点　检测到 " + c.getTag()
                    + "\n期望 " + c.getExpect() + "　" + (ok ? "结构正常" : "结构异常，请重采"));
        }
    }

    private void refreshChart() {
        List<Integer> sig = pathSig.get(currentPath);
        List<Integer> disp = pathDisp.get(currentPath);
        if (sig == null || sig.size() < 2) {
            curY = new double[0];
            curX = new int[0];
            binding.chart.setCurve(curY, curX);
            binding.chart.setStructure(new int[0], new int[0]);
            binding.chart.setMarks(new ArrayList<>(), -1);
            binding.tvCurveTitle.setText("路径 " + currentPath + " 曲线（尚未采集）");
            binding.tvPointInfo.setText(INFO_DEFAULT);
            return;
        }
        curY = toDouble(sig);
        curX = toInt(disp);
        binding.chart.setCurve(curY, curX);
        Integer removed = pathRemoved.get(currentPath);
        String removedText = removed != null && removed > 0 ? "，剔除异常 " + removed + " 点" : "";
        ScanPointFinder.Curve c = curves.get(currentPath);
        if (c != null && c.valid) {
            binding.chart.setStructure(c.peaks, c.valleys);
            binding.tvCurveTitle.setText("路径 " + currentPath + " 曲线（" + c.getTag()
                    + "，期望 " + c.getExpect() + "，剔除开头 " + c.cut + " 点" + removedText + "）");
        } else {
            binding.chart.setStructure(new int[0], new int[0]);
            binding.tvCurveTitle.setText("路径 " + currentPath + " 曲线（" + sig.size() + " 点" + removedText + "）");
        }
        List<CurveChartView.Mark> marks = buildMarks();
        binding.chart.setMarks(marks, indexOfCol(marks, selectedCol));
        updatePointInfo();
    }

    private List<CurveChartView.Mark> buildMarks() {
        List<CurveChartView.Mark> marks = new ArrayList<>();
        if (extractResult == null) {
            return marks;
        }
        for (String col : ScanPointFinder.ALL_COLS) {
            ScanPointBean bean = extractResult.points.get(col);
            if (bean == null || bean.path != currentPath || !bean.isValid()) {
                continue;
            }
            CurveChartView.Mark mark = new CurveChartView.Mark();
            mark.label = col;
            mark.index = bean.index;
            mark.value = bean.value;
            mark.valley = bean.valley;
            mark.review = bean.review;
            mark.manual = bean.manual;
            marks.add(mark);
        }
        Integer alt = extractResult.altMidPeak.get(currentPath);
        if (alt != null && alt >= 0 && alt < curY.length) {
            CurveChartView.Mark mark = new CurveChartView.Mark();
            mark.label = "候选峰";
            mark.index = alt;
            mark.value = ScanPointFinder.avg3(curY, alt);
            mark.valley = false;
            mark.candidate = true;
            marks.add(mark);
        }
        return marks;
    }

    private int indexOfCol(List<CurveChartView.Mark> marks, String col) {
        if (col == null || col.length() == 0) {
            return -1;
        }
        for (int i = 0; i < marks.size(); i++) {
            if (col.equals(marks.get(i).label)) {
                return i;
            }
        }
        return -1;
    }

    private CurveChartView.Mark markAt(int position) {
        List<CurveChartView.Mark> marks = binding.chart.getMarks();
        if (position < 0 || position >= marks.size()) {
            return null;
        }
        return marks.get(position);
    }

    private void updatePointInfo() {
        ScanPointBean bean = (extractResult == null || selectedCol.length() == 0)
                ? null : extractResult.points.get(selectedCol);
        if (bean == null) {
            binding.tvPointInfo.setText(INFO_DEFAULT);
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(bean.col).append("（").append(bean.getKindText()).append("，路径").append(bean.path).append("）");
        if (bean.isValid()) {
            sb.append("　点").append(bean.index + 1).append("　值 ").append(String.format("%.0f", bean.value));
        } else {
            sb.append("　未取到");
        }
        if (bean.manual) {
            sb.append("　[已人工微调]");
        } else if (bean.review) {
            sb.append("　[待复核]");
        }
        if (!TextUtils.isEmpty(bean.note)) {
            sb.append("\n").append(bean.note);
        }
        binding.tvPointInfo.setText(sb.toString());
    }

    // ------------------------------------------------------------------ 曲线交互

    private final CurveChartView.OnChartListener chartListener = new CurveChartView.OnChartListener() {
        @Override
        public void onMarkSelected(int position) {
            CurveChartView.Mark mark = markAt(position);
            if (mark == null || mark.candidate) {
                return;
            }
            selectedCol = mark.label;
            updatePointInfo();
        }

        @Override
        public void onMarkMoved(int position, int newIndex, double newValue, boolean finished) {
            CurveChartView.Mark mark = markAt(position);
            if (mark == null || mark.candidate) {
                return;
            }
            selectedCol = mark.label;
            manualIndex.put(mark.label, newIndex);
            ScanPointBean bean = extractResult == null ? null : extractResult.points.get(mark.label);
            if (bean != null) {
                bean.index = newIndex;
                bean.value = newValue;
                bean.manual = true;
                bean.review = false;
            }
            updatePointInfo();
            if (finished) {
                dataDirty = true;
                recomputeAll();   //拖动结束即重新反演
            }
        }

        @Override
        public void onCrosshair(int index) {
            binding.tvPointInfo.setText(index < 0 ? INFO_DEFAULT : binding.chart.getCrosshairText());
        }
    };

    private void stepPoint(int delta) {
        List<CurveChartView.Mark> marks = binding.chart.getMarks();
        if (marks.isEmpty()) {
            ToastUtils.showShort("本条路径没有可调整的测点");
            return;
        }
        int size = marks.size();
        int pos = binding.chart.getSelected();
        int p = pos < 0 ? (delta > 0 ? -1 : 0) : pos;
        int target = -1;
        for (int k = 0; k < size; k++) {
            p = (p + delta + size) % size;
            if (!marks.get(p).candidate) {
                target = p;
                break;
            }
        }
        if (target < 0) {
            return;
        }
        selectedCol = marks.get(target).label;
        binding.chart.setSelected(target);
        updatePointInfo();
    }

    private void nudge(int delta) {
        int pos = binding.chart.getSelected();
        CurveChartView.Mark mark = markAt(pos);
        if (mark == null || mark.candidate) {
            ToastUtils.showShort("请先在曲线上选中一个测点");
            return;
        }
        if (curY.length == 0) {
            return;
        }
        int idx = Math.max(0, Math.min(curY.length - 1, mark.index + delta));
        if (idx == mark.index) {
            return;
        }
        chartListener.onMarkMoved(pos, idx, ScanPointFinder.avg3(curY, idx), true);
    }

    private void resetPoint() {
        if (selectedCol.length() == 0 || !manualIndex.containsKey(selectedCol)) {
            ToastUtils.showShort("当前测点未做人工微调");
            return;
        }
        manualIndex.remove(selectedCol);
        dataDirty = true;
        recomputeAll();
        ToastUtils.showShort(selectedCol + " 已恢复为自动寻点");
    }

    // ------------------------------------------------------------------ 结果

    private void refreshResult() {
        lastWarnings = new ArrayList<>();
        if (extractResult == null) {
            binding.tvResultMain.setText("等待采集数据…");
            binding.tvResultAux.setText("");
            binding.tvWarning.setText("");
            binding.tvComponent.setText("");
            binding.tvPoints.setText("");
            binding.tvResultTable.setText("");
            binding.tvResultResidual.setText("");
            return;
        }
        Map<String, ScanPointBean> points = extractResult.points;
        int[] counts = ScanPointFinder.componentCounts(points);
        lastComponents = ScanPointFinder.componentValues(points);

        //分量汇总
        StringBuilder comp = new StringBuilder();
        List<String> missing = new ArrayList<>();
        for (int g = 0; g < ScanPointFinder.GROUPS.length; g++) {
            String name = ScanPointFinder.GROUPS[g];
            int total = ScanPointFinder.GROUP_COLS[g].length;
            Double value = lastComponents.get(name);
            comp.append(name).append("（").append(ScanPointFinder.GROUP_DESC[g]).append("）\n");
            comp.append("　可用 ").append(counts[g]).append("/").append(total)
                    .append("，需≥").append(ScanPointFinder.MIN_COVER[g]);
            if (value != null) {
                comp.append("，几何均值 ").append(String.format("%.1f", value));
            } else {
                comp.append("，未参与反演");
                missing.add(name);
            }
            comp.append("\n");
        }
        binding.tvComponent.setText(comp.toString());

        //30 个测点
        StringBuilder pts = new StringBuilder();
        for (String col : ScanPointFinder.ALL_COLS) {
            ScanPointBean bean = points.get(col);
            if (bean == null) {
                continue;
            }
            pts.append(col).append("　").append(bean.getKindText()).append("　路径").append(bean.path);
            if (bean.isValid()) {
                pts.append("　点").append(bean.index + 1).append("=").append(String.format("%.0f", bean.value));
            } else {
                pts.append("　未取到");
            }
            if (bean.manual) {
                pts.append("　*已微调");
            } else if (bean.review) {
                pts.append("　?待复核");
            }
            pts.append("\n");
        }
        binding.tvPoints.setText(pts.toString());

        if (model == null) {
            binding.tvResultMain.setText("模型参数未加载，无法预测");
            binding.tvResultAux.setText("");
            binding.tvWarning.setText("请检查 assets/" + MODEL_ASSET);
            binding.tvResultTable.setText("");
            binding.tvResultResidual.setText("");
            return;
        }
        if (lastComponents.isEmpty()) {
            binding.tvResultMain.setText("有效分量不足，无法预测");
            binding.tvResultAux.setText("");
            binding.tvWarning.setText("请至少完成 1~4 号路径（V0、V1a）与 5~8 号路径（V1b、V3b）的采集");
            binding.tvResultTable.setText("");
            binding.tvResultResidual.setText("");
            return;
        }

        lastResult = model.invert(lastComponents);
        InversionModel.Result result = lastResult;
        double bias = model.getBias(result.d);
        double hShow = result.h + bias;

        String main = "<font color=#333333>判别直径：</font><font color=#006F5F><b>"
                + fmtDiameter(result.d) + " mm</b></font><br/>"
                + "<font color=#333333>保护层厚度：</font><font color=#006F5F><b>"
                + String.format("%.2f", hShow) + " mm</b></font><br/>"
                + "<font color=#333333>参与分量：</font>" + result.nComp + " / " + model.getComponentCount();
        if (Math.abs(bias) > 1e-6) {
            main += "<br/><font color=#333333>已按判别直径施加偏置修正 </font>"
                    + String.format("%+.2f", bias) + " mm（原始 " + String.format("%.2f", result.h) + " mm）";
        }
        binding.tvResultMain.setText(Html.fromHtml(main, Html.FROM_HTML_MODE_LEGACY));

        boolean ambiguous = model.isAmbiguous(result);
        StringBuilder aux = new StringBuilder();
        aux.append("次优直径：").append(fmtDiameter(result.secondD)).append(" mm（加权残差 ")
                .append(String.format("%.3f", result.secondRms)).append("）\n");
        aux.append("置信比（次优/最优）：").append(String.format("%.2f", result.gap))
                .append("（阈值 ").append(String.format("%.2f", model.getAmbigRatio())).append("）\n");
        aux.append("判别清晰度：").append(ambiguous ? "模糊" : "明确")
                .append("（残差余量 ").append(String.format("%+.0f%%", (result.gap - 1) * 100)).append("）\n");
        aux.append("加权残差 RMS：").append(String.format("%.3f", result.rms))
                .append("　未加权对数残差 RMS：").append(String.format("%.1f%%", result.rmsLog * 100)).append("\n");
        aux.append("保护层参考区间：±").append(String.format("%.1f", model.getHTol())).append(" mm");
        binding.tvResultAux.setText(aux.toString());

        //告警
        lastWarnings = buildWarnings(missing, result, hShow, points);
        binding.tvWarning.setText(lastWarnings.isEmpty() ? "无告警" : TextUtils.join("\n", lastWarnings));

        //候选直径排序
        StringBuilder table = new StringBuilder();
        List<InversionModel.Row> rows = result.table;
        for (int i = 0; i < rows.size(); i++) {
            InversionModel.Row row = rows.get(i);
            table.append(i == 0 ? "★ " : "　 ");
            table.append(fmtDiameter(row.d)).append(" mm　h=").append(String.format("%.2f", row.h))
                    .append("　加权 ").append(String.format("%.3f", row.rms))
                    .append("　未加权 ").append(String.format("%.1f%%", row.rmsLog * 100))
                    .append("　分量 ").append(row.n).append("\n");
        }
        binding.tvResultTable.setText(table.toString());

        //逐分量残差
        StringBuilder res = new StringBuilder();
        for (Map.Entry<String, Double> entry : result.res.entrySet()) {
            String name = entry.getKey();
            Double obs = lastComponents.get(name);
            Double pred = result.pred.get(name);
            res.append(name).append("　实测 ").append(obs == null ? "--" : String.format("%.1f", obs))
                    .append("　预测 ").append(pred == null ? "--" : String.format("%.1f", pred))
                    .append("　偏差 ").append(String.format("%+.1f%%", entry.getValue() * 100)).append("\n");
        }
        binding.tvResultResidual.setText(res.toString());
    }

    /** 界面告警列表（保存记录时随结果快照一并存档）。 */
    private List<String> buildWarnings(List<String> missing, InversionModel.Result result, double hShow,
                                       Map<String, ScanPointBean> points) {
        List<String> warns = new ArrayList<>();
        if (!missing.isEmpty()) {
            warns.add("以下分量测点不足，未参与反演：" + TextUtils.join("、", missing));
        }
        if (result.nComp < model.getComponentCount()) {
            warns.add("参与反演的分量仅 " + result.nComp + "/" + model.getComponentCount() + " 个，结果可靠性下降");
        }
        if (model.isAmbiguous(result)) {
            warns.add("判别模糊：置信比 " + String.format("%.2f", result.gap) + " 低于阈值 "
                    + String.format("%.2f", model.getAmbigRatio()) + "，直径判别不可靠，建议复测");
        }
        if (result.hAtBound) {
            warns.add("保护层解触及搜索边界（" + InversionModel.H_MIN + "~" + InversionModel.H_MAX + " mm），结果不可信");
        }
        if (hShow < InversionModel.H_VALID_MIN || hShow > InversionModel.H_VALID_MAX) {
            warns.add("保护层 " + String.format("%.2f", hShow) + " mm 超出标定有效范围 "
                    + InversionModel.H_VALID_MIN + "~" + InversionModel.H_VALID_MAX + " mm，属外推");
        }
        int review = ScanPointFinder.reviewPointCount(points);
        if (review > 0) {
            warns.add("有 " + review + " 个测点自动寻点存疑（曲线上标 ?），请人工复核或微调");
        }
        for (String bad : extractResult.pairBad) {
            warns.add("正反两次测量峰数不一致：" + bad);
        }
        if (extractResult.v1Deviation > ScanPointFinder.V1_DEV_LIMIT) {
            warns.add("V1 的 5~8 号路径与 1~4 号路径均值偏差 "
                    + String.format("%.1f", extractResult.v1Deviation) + "%，以 1~4 号路径为准");
        }
        return warns;
    }

    // ------------------------------------------------------------------ 点击

    public void onViewClicked(View view) {
        int id = view.getId();
        if (id == binding.btnStartStop.getId()) {
            if (collecting) {
                stopCollect();
            } else {
                startCollect();
            }
        } else if (id == binding.btnRecollect.getId()) {
            if (collecting) {
                warnCollecting(view, "重新采集");
                return;
            }
            pathDisp.remove(currentPath);
            pathSig.remove(currentPath);
            pathRawDisp.remove(currentPath);
            pathRawSig.remove(currentPath);
            pathRemoved.remove(currentPath);
            clearManualOfPath(currentPath);
            dataDirty = true;
            recomputeAll();
            startCollect();
        } else if (id == binding.btnPrevPath.getId()) {
            selectPath(currentPath > 1 ? currentPath - 1 : ScanPointFinder.PATH_COUNT, view);
        } else if (id == binding.btnNextPath.getId()) {
            selectPath(currentPath < ScanPointFinder.PATH_COUNT ? currentPath + 1 : 1, view);
        } else if (id == binding.btnPrevPoint.getId()) {
            stepPoint(-1);
        } else if (id == binding.btnNextPoint.getId()) {
            stepPoint(1);
        } else if (id == binding.btnNudgeLeft.getId()) {
            nudge(-1);
        } else if (id == binding.btnNudgeRight.getId()) {
            nudge(1);
        } else if (id == binding.btnResetPoint.getId()) {
            resetPoint();
        } else if (id == binding.btnReanalyze.getId()) {
            if (collecting) {
                warnCollecting(view, "重新计算");
                return;
            }
            if (extractResult == null) {
                ToastUtils.showShort("尚无采集数据");
                return;
            }
            manualIndex.clear();
            dataDirty = true;
            recomputeAll();
            ToastUtils.showShort("已按自动寻点重新计算");
        } else if (id == binding.btnSave.getId()) {
            showSaveDialog(view);
        } else if (id == binding.btnRecords.getId()) {
            showRecordList(view);
        } else if (id == binding.btnClear.getId()) {
            if (collecting) {
                warnCollecting(view, "清空数据");
                return;
            }
            StyleAlertDialog dialog = new StyleAlertDialog(this, "red");
            dialog.setContent("确定清空全部采集数据与人工微调？")
                    .setLeftButton("取消", v -> dialog.dismiss())
                    .setRightButton("确定", v -> {
                        dialog.dismiss();
                        clearAll();
                    }).show();
        } else if (id == binding.btnBack.getId()) {
            if (collecting) {
                warnCollecting(view, "退出");
                return;
            }
            if (pathSig.isEmpty() || !dataDirty) {
                finish();
                return;
            }
            StyleAlertDialog dialog = new StyleAlertDialog(this, "red");
            dialog.setContent("采集数据未保存，确定退出？")
                    .setLeftButton("取消", v -> dialog.dismiss())
                    .setRightButton("确定", v -> {
                        dialog.dismiss();
                        finish();
                    }).show();
        }
    }

    private void clearAll() {
        pathDisp.clear();
        pathSig.clear();
        pathRawDisp.clear();
        pathRawSig.clear();
        pathRemoved.clear();
        curves.clear();
        manualIndex.clear();
        bufferDisp.clear();
        bufferSig.clear();
        extractResult = null;
        lastResult = null;
        lastComponents = new LinkedHashMap<>();
        recordName = "";
        dataDirty = false;
        selectedCol = "";
        refreshPathList();
        refreshStepPanel();
        refreshChart();
        refreshResult();
        ToastUtils.showShort("已清空");
    }

    // ------------------------------------------------------------------ 记录保存与加载

    /**
     * 弹出命名对话框并保存记录（仅当 10 条路径全部采集完成后可用）。
     *
     * @param trigger 触发控件，可为 null
     */
    private void showSaveDialog(View trigger) {
        if (collecting) {
            warnCollecting(trigger, "保存记录");
            return;
        }
        if (pathSig.size() < ScanPointFinder.PATH_COUNT) {
            ToastUtils.showShort("需完成全部 " + ScanPointFinder.PATH_COUNT + " 条路径采集后才能保存");
            return;
        }
        StyleInputDialog dialog = new StyleInputDialog(this);
        dialog.setTitleText("保存记录")
                .setHint("请输入记录名称")
                .setDefaultText(TextUtils.isEmpty(recordName) ? defaultRecordName() : recordName)
                .setTip("同名记录将被覆盖")
                .setConfirmListener(text -> {
                    if (TextUtils.isEmpty(text)) {
                        ToastUtils.showShort("记录名称不能为空");
                        return;
                    }
                    dialog.dismiss();
                    saveRecord(text);
                })
                .show();
    }

    private void saveRecord(String name) {
        //同名记录：非当前记录时需确认覆盖
        if (ProtectRecordStore.exists(this, name) && !name.equals(recordName)) {
            StyleAlertDialog dialog = new StyleAlertDialog(this, "red");
            dialog.setContent("已存在同名记录「" + name + "」，是否覆盖？")
                    .setLeftButton("取消", v -> dialog.dismiss())
                    .setRightButton("覆盖", v -> {
                        dialog.dismiss();
                        doSaveRecord(name);
                    }).show();
            return;
        }
        doSaveRecord(name);
    }

    private void doSaveRecord(String name) {
        ProtectRecordBean bean = buildRecord(name);
        progressiveDialog.setTvContent("保存中…").show();
        executorService.submit(() -> {
            ProtectRecordBean saved = ProtectRecordStore.save(this, bean);
            uiHandler.post(() -> {
                progressiveDialog.dismiss();
                if (saved == null) {
                    ToastUtils.showShort("保存失败，请检查存储空间");
                    return;
                }
                recordName = saved.name;
                dataDirty = false;
                refreshRecordPanel();
                ToastUtils.showShort("已保存：" + saved.name);
            });
        });
    }

    /** 组装记录：原始采集数据 + 清洗后数据 + 人工微调 + 结果快照。 */
    private ProtectRecordBean buildRecord(String name) {
        ProtectRecordBean bean = new ProtectRecordBean();
        bean.name = name;
        bean.saveMillis = System.currentTimeMillis();
        bean.saveTime = StringUtils.getTime(bean.saveMillis, "yyyy-MM-dd HH:mm:ss");
        bean.pathDisp = copyIntMap(pathDisp);
        bean.pathSig = copyIntMap(pathSig);
        bean.pathRawDisp = copyIntMap(pathRawDisp);
        bean.pathRawSig = copyIntMap(pathRawSig);
        bean.pathRemoved = new LinkedHashMap<>(pathRemoved);
        bean.manualIndex = new LinkedHashMap<>(manualIndex);
        bean.result = buildResultSnapshot();
        return bean;
    }

    /** 当前界面结果快照（加载后仅用于列表摘要与核对，界面结果由数据重新计算）。 */
    private ProtectRecordBean.ResultSnapshot buildResultSnapshot() {
        ProtectRecordBean.ResultSnapshot snapshot = new ProtectRecordBean.ResultSnapshot();
        if (extractResult != null) {
            for (String col : ScanPointFinder.ALL_COLS) {
                ScanPointBean bean = extractResult.points.get(col);
                if (bean == null) {
                    continue;
                }
                ProtectRecordBean.PointSnapshot point = new ProtectRecordBean.PointSnapshot();
                point.col = bean.col;
                point.group = bean.group;
                point.path = bean.path;
                point.valley = bean.valley;
                point.index = bean.index;
                point.value = bean.value;
                point.review = bean.review;
                point.manual = bean.manual;
                point.note = bean.note;
                snapshot.points.add(point);
            }
        }
        snapshot.components = new LinkedHashMap<>(lastComponents);
        snapshot.warnings = new ArrayList<>(lastWarnings);
        InversionModel.Result result = lastResult;
        if (result != null) {
            snapshot.valid = true;
            snapshot.d = result.d;
            snapshot.h = result.h;
            snapshot.bias = model == null ? 0 : model.getBias(result.d);
            snapshot.hShow = result.h + snapshot.bias;
            snapshot.secondD = result.secondD;
            snapshot.secondRms = result.secondRms;
            snapshot.gap = result.gap;
            snapshot.rms = result.rms;
            snapshot.rmsLog = result.rmsLog;
            snapshot.nComp = result.nComp;
            snapshot.ambiguous = model != null && model.isAmbiguous(result);
            snapshot.hAtBound = result.hAtBound;
        }
        return snapshot;
    }

    /** 读取已保存记录并以列表弹窗展示。 */
    private void showRecordList(View trigger) {
        if (collecting) {
            warnCollecting(trigger, "查看历史记录");
            return;
        }
        progressiveDialog.setTvContent("读取中…").show();
        executorService.submit(() -> {
            List<ProtectRecordBean> records = ProtectRecordStore.list(this);
            uiHandler.post(() -> {
                progressiveDialog.dismiss();
                if (recordDialog != null && recordDialog.isShowing()) {
                    recordDialog.dismiss();
                }
                recordDialog = new RecordListDialog(this);
                recordDialog.setData(records)
                        .setOnRecordListener(new RecordListDialog.OnRecordListener() {
                            @Override
                            public void onLoad(ProtectRecordBean bean) {
                                confirmLoadRecord(bean);
                            }

                            @Override
                            public void onDelete(ProtectRecordBean bean) {
                                deleteRecord(bean);
                            }

                            @Override
                            public void onExport(List<ProtectRecordBean> records) {
                                exportRecords(records);
                            }
                        }).show();
            });
        });
    }

    private void confirmLoadRecord(ProtectRecordBean bean) {
        if (bean == null) {
            return;
        }
        if (!pathSig.isEmpty() && dataDirty) {
            StyleAlertDialog dialog = new StyleAlertDialog(this, "red");
            dialog.setContent("当前数据尚未保存，加载「" + bean.name + "」将覆盖当前数据，确定继续？")
                    .setLeftButton("取消", v -> dialog.dismiss())
                    .setRightButton("加载", v -> {
                        dialog.dismiss();
                        applyRecord(bean);
                    }).show();
            return;
        }
        applyRecord(bean);
    }

    /** 载入记录：恢复数据与人工微调后重新寻点与反演，界面结果与保存时一致。 */
    private void applyRecord(ProtectRecordBean bean) {
        pathDisp.clear();
        pathSig.clear();
        pathRawDisp.clear();
        pathRawSig.clear();
        pathRemoved.clear();
        manualIndex.clear();
        putIntMap(pathDisp, bean.pathDisp);
        putIntMap(pathSig, bean.pathSig);
        putIntMap(pathRawDisp, bean.pathRawDisp);
        putIntMap(pathRawSig, bean.pathRawSig);
        if (bean.pathRemoved != null) {
            pathRemoved.putAll(bean.pathRemoved);
        }
        if (bean.manualIndex != null) {
            manualIndex.putAll(bean.manualIndex);
        }
        bufferDisp.clear();
        bufferSig.clear();
        recordName = bean.name == null ? "" : bean.name;
        dataDirty = false;
        currentPath = 1;
        selectedCol = "";
        recomputeAll();
        ToastUtils.showShort(pathSig.isEmpty() ? "记录「" + recordName + "」无有效数据" : "已加载：" + recordName);
    }

    private void deleteRecord(ProtectRecordBean bean) {
        StyleAlertDialog dialog = new StyleAlertDialog(this, "red");
        dialog.setContent("确定删除记录「" + bean.name + "」？删除后不可恢复。")
                .setLeftButton("取消", v -> dialog.dismiss())
                .setRightButton("删除", v -> {
                    dialog.dismiss();
                    executorService.submit(() -> {
                        boolean ok = ProtectRecordStore.delete(this, bean.fileName);
                        List<ProtectRecordBean> records = ProtectRecordStore.list(this);
                        uiHandler.post(() -> {
                            ToastUtils.showShort(ok ? "已删除：" + bean.name : "删除失败");
                            if (ok && !pathSig.isEmpty() && TextUtils.equals(recordName, bean.name)) {
                                //内存中的数据已无对应文件，按未保存处理
                                dataDirty = true;
                                refreshRecordPanel();
                            }
                            if (recordDialog != null && recordDialog.isShowing()) {
                                recordDialog.setData(records);
                            }
                        });
                    });
                }).show();
    }

    /** 导出勾选的记录到公共「下载/保护层记录」目录（任意文件管理器可见）。 */
    private void exportRecords(List<ProtectRecordBean> records) {
        if (records == null || records.isEmpty()) {
            ToastUtils.showShort("请先勾选要导出的记录");
            return;
        }
        if (!ensureStoragePermission()) {
            return;
        }
        progressiveDialog.setTvContent("导出中…").show();
        executorService.submit(() -> {
            int okCount = 0;
            List<String> failedNames = new ArrayList<>();
            for (ProtectRecordBean bean : records) {
                if (ProtectRecordExporter.export(this, bean) != null) {
                    okCount++;
                } else {
                    failedNames.add(bean.name);
                }
            }
            final int ok = okCount;
            final List<String> failed = failedNames;
            uiHandler.post(() -> {
                progressiveDialog.dismiss();
                if (recordDialog != null && recordDialog.isShowing()) {
                    recordDialog.clearSelection();
                }
                if (failed.isEmpty()) {
                    ToastUtils.showLong("已导出 " + ok + " 条到 下载/" + ProtectRecordExporter.EXPORT_FOLDER);
                } else {
                    ToastUtils.showLong("成功 " + ok + " 条，失败：" + TextUtils.join("、", failed));
                }
            });
        });
    }

    /** Android 10+ 走 MediaStore 无需权限；Android 9 及以下写公共目录需存储权限。 */
    private boolean ensureStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return true;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_EXPORT_STORAGE);
        ToastUtils.showShort("请授予存储权限后重新导出");
        return false;
    }

    private static String defaultRecordName() {
        return "记录_" + StringUtils.getTime(System.currentTimeMillis(), "yyyyMMdd_HHmmss");
    }

    private static Map<Integer, List<Integer>> copyIntMap(Map<Integer, List<Integer>> source) {
        Map<Integer, List<Integer>> copy = new LinkedHashMap<>();
        putIntMap(copy, source);
        return copy;
    }

    private static void putIntMap(Map<Integer, List<Integer>> target, Map<Integer, List<Integer>> source) {
        if (source == null) {
            return;
        }
        for (Map.Entry<Integer, List<Integer>> entry : source.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            target.put(entry.getKey(), new ArrayList<>(entry.getValue()));
        }
    }

    // ------------------------------------------------------------------ 工具

    private static String pathShort(int path) {
        switch (path) {
            case 1:
            case 2:
            case 3:
            case 4:
                return "纵筋间隙·竖向";
            case 5:
            case 6:
            case 7:
            case 8:
                return "箍筋上·横向";
            case 9:
            case 10:
                return "纵筋正上方·竖向";
            default:
                return "";
        }
    }

    private static String fmtDiameter(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            return "--";
        }
        if (d == Math.rint(d)) {
            return String.valueOf((long) d);
        }
        return String.format(Locale.CHINA, "%.1f", d);
    }

    private static double[] toDouble(List<Integer> list) {
        if (list == null) {
            return new double[0];
        }
        double[] out = new double[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    private static int[] toInt(List<Integer> list) {
        if (list == null) {
            return new int[0];
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        collecting = false;
        if (dataProcessor != null) {
            dataProcessor.shutdown();
        }
        if (!TextUtils.isEmpty(spMac)) {
            BluetoothManager.unNotifyBluetoothDevice(spMac);
            if (bleConnectStatusListener != null) {
                BluetoothManager.unregisterConnectStatusListener(spMac, bleConnectStatusListener);
            }
        }
        CustomMediaPlayer.releasePlayer(mediaPlayer);
    }
}
