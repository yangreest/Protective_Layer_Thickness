package com.example.gtj_sd_dg240.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 保护层厚度预测的一次完整记录（10 条扫描路径的原始采集数据 + 清洗后数据 + 人工微调 + 结果快照）。
 * <p>
 * 记录以 JSON 形式保存到应用外部专属目录，供后续「加载重看」使用：
 * 加载时由 {@code pathDisp / pathSig / manualIndex} 重新寻点与反演，界面结果与保存时一致；
 * {@code result} 为保存当时的结果快照，仅用于列表摘要与核对。
 */
public class ProtectRecordBean {

    /** 记录结构版本号（字段含义变化时递增）。 */
    public int version = 1;
    /** 记录名称（用户命名）。 */
    public String name = "";
    /** 存储文件名（由 ProtectRecordStore 维护）。 */
    public String fileName = "";
    /** 保存时间，yyyy-MM-dd HH:mm:ss。 */
    public String saveTime = "";
    /** 保存时间戳（毫秒），用于列表排序。 */
    public long saveMillis;

    /** 路径编号（1~10）-> 清洗后的滑动距离 / 信号序列（参与寻点与反演）。 */
    public Map<Integer, List<Integer>> pathDisp = new LinkedHashMap<>();
    public Map<Integer, List<Integer>> pathSig = new LinkedHashMap<>();
    /** 路径编号 -> 设备原始采集的距离 / 信号序列（未做异常点剔除，仅存档备查）。 */
    public Map<Integer, List<Integer>> pathRawDisp = new LinkedHashMap<>();
    public Map<Integer, List<Integer>> pathRawSig = new LinkedHashMap<>();
    /** 路径编号 -> 采集结束时剔除的异常点数。 */
    public Map<Integer, Integer> pathRemoved = new LinkedHashMap<>();
    /** 测点列名 -> 人工微调后的采样点下标。 */
    public Map<String, Integer> manualIndex = new LinkedHashMap<>();
    /** 保存当时的结果快照。 */
    public ResultSnapshot result;

    /** 一个测点的结果快照。 */
    public static class PointSnapshot {
        public String col = "";
        public String group = "";
        public int path;
        public boolean valley;
        public int index = -1;
        public double value;
        public boolean review;
        public boolean manual;
        public String note = "";
    }

    /** 反演结果快照。 */
    public static class ResultSnapshot {
        /** 是否有有效反演结果。 */
        public boolean valid;
        public double d;            //判别直径
        public double h;            //保护层厚度（原始解）
        public double bias;         //按判别直径施加的偏置修正
        public double hShow;        //修正后的保护层厚度
        public double secondD;      //次优直径
        public double secondRms;    //次优直径加权残差
        public double gap;          //置信比
        public double rms;          //加权残差 RMS
        public double rmsLog;       //未加权对数残差 RMS
        public int nComp;           //参与反演的分量数
        public boolean ambiguous;   //判别模糊
        public boolean hAtBound;    //解触及搜索边界
        /** 30 个测点快照，顺序同 ScanPointFinder.ALL_COLS。 */
        public List<PointSnapshot> points = new ArrayList<>();
        /** 参与反演的分量几何均值。 */
        public Map<String, Double> components = new LinkedHashMap<>();
        /** 保存当时界面上的告警文本。 */
        public List<String> warnings = new ArrayList<>();
    }

    /** 已采集的路径条数。 */
    public int pathCount() {
        return pathSig == null ? 0 : pathSig.size();
    }

    /** 列表摘要：判别直径与保护层厚度。 */
    public String getSummary() {
        if (result == null || !result.valid) {
            return "无有效预测结果";
        }
        return "直径 " + fmt(result.d) + " mm　保护层 " + String.format("%.2f", result.hShow) + " mm";
    }

    private static String fmt(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            return "--";
        }
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format("%.1f", d);
    }
}
