package com.example.gtj_sd_dg240.model;

/**
 * 扫描曲线上的一个测点（V0-1 ~ V3-8 共 30 个）。
 * <p>
 * 口径与 E:\Code\_v1\find_points.py 一致：
 * 取值 = 极值点及其左右各 1 个点（共 3 点）的平均；
 * index 为该测点所在曲线（path）中的采样点下标。
 */
public class ScanPointBean {
    public String col;        //测点列名，如 V0-1、V1-9、V3-5
    public String group;      //所属分量：V0 / V1a / V1b / V2 / V3a / V3b
    public int path;          //来源路径编号 1~10（对应 1.txt ~ 10.txt）
    public boolean valley;    //true=波谷取值，false=波峰取值
    public int index = -1;    //采样点下标，-1 表示未取到
    public double value;      //3 点平均取值
    public boolean review;    //自动寻点存疑，需人工复核
    public boolean manual;    //已人工微调
    public String note = "";  //判读说明

    public boolean isValid() {
        return index >= 0 && value > 0;
    }

    public String getKindText() {
        return valley ? "波谷" : "波峰";
    }
}
