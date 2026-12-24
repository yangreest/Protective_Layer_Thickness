package com.example.gtj_sd_dg240.utils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 采集数据异常点剔除。
 * <p>
 * 设备偶发错帧会在正常曲线里混入与相邻点相差数个数量级的孤立跳点
 * （例如整条曲线在 4000 左右，却突然冒出一个 2.9×10^7 的点），
 * 直接入曲线会把纵轴拉满、峰谷完全识别不出来。这里在采集结束、数据入库前统一剔除：
 * <ol>
 *     <li>无效值（null）直接剔除；</li>
 *     <li><b>全局极端值</b>：与全局中位数相差超过 {@link #GLOBAL_SIGMA} 倍全局稳健标准差、
 *         且超过全局中位数 {@link #GLOBAL_REL} 倍的点判为异常（应对错帧、连续多帧坏数据）；</li>
 *     <li><b>孤立尖刺</b>：与局部中位数（窗口 ±{@link #HALF_WINDOW}）相差超过阈值，
 *         并且左右两侧最近的有效点（锚点）彼此接近、而该点与两侧锚点都相差很大，
 *         说明它是孤立跳点而不是一段正常的峰，才判为异常。</li>
 * </ol>
 * 正常的峰谷是多个采样点连续变化，锚点会随峰抬高，不会被误删。
 */
public final class AbnormalPointFilter {

    /** 局部窗口半宽（窗口长度 = HALF_WINDOW * 2 + 1）。 */
    private static final int HALF_WINDOW = 5;
    /** 局部判据：局部稳健标准差（1.4826×MAD）的倍数。 */
    private static final double N_SIGMA = 8.0;
    /** 局部判据：相邻点步长中位数的倍数（数据本身抖动很大时放宽阈值）。 */
    private static final double STEP_K = 3.0;
    /** 局部判据：局部中位数的倍数，只有偏离超过 3 倍中位数（>4 倍基线）才可能是异常。 */
    private static final double LEVEL_K = 3.0;
    /** 局部判据的绝对下限，防止数值很小时把正常抖动判为异常。 */
    private static final double MIN_ABS = 100.0;
    /** 锚点取左右各最近几个有效点。 */
    private static final int ANCHOR_COUNT = 3;
    /** 锚点最多向后/向前找多远（个采样点）。 */
    private static final int ANCHOR_RANGE = 6;
    /** 全局判据：全局稳健标准差的倍数。 */
    private static final double GLOBAL_SIGMA = 50.0;
    /** 全局判据：全局中位数的倍数。 */
    private static final double GLOBAL_REL = 50.0;
    /** 少于该点数时不做统计剔除（样本太少，中位数不稳定）。 */
    private static final int MIN_SIZE = 11;
    /** 孤立尖刺判据的迭代轮数（每轮剔除后重新计算锚点）。 */
    private static final int ROUNDS = 2;

    private AbnormalPointFilter() {
    }

    /** 剔除结果：异常点已从距离序列与信号序列中同时移除，两者仍一一对应。 */
    public static class Result {
        public final List<Integer> disp;
        public final List<Integer> sig;
        /** 被剔除的点数。 */
        public final int removed;

        Result(List<Integer> disp, List<Integer> sig, int removed) {
            this.disp = disp;
            this.sig = sig;
            this.removed = removed;
        }
    }

    /**
     * 剔除异常点。
     *
     * @param disp 滑动的距离序列（与 sig 等长，可为 null）
     * @param sig  信号序列
     * @return 剔除后的序列与剔除点数
     */
    public static Result clean(List<Integer> disp, List<Integer> sig) {
        int n0 = sig == null ? 0 : sig.size();
        //1) 去掉无效值
        List<Integer> d0 = new ArrayList<>(n0);
        List<Integer> s0 = new ArrayList<>(n0);
        for (int i = 0; i < n0; i++) {
            Integer v = sig.get(i);
            if (v == null) {
                continue;
            }
            s0.add(v);
            d0.add(disp != null && i < disp.size() && disp.get(i) != null ? disp.get(i) : 0);
        }
        int n = s0.size();
        if (n < MIN_SIZE) {
            return new Result(d0, s0, n0 - n);
        }

        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            y[i] = s0.get(i);
        }
        boolean[] bad = new boolean[n];

        //2) 全局极端值
        double gMed = median(y, 0, n - 1);
        double gSigma = 1.4826 * mad(y, 0, n - 1, gMed);
        double gThreshold = Math.max(GLOBAL_SIGMA * gSigma, GLOBAL_REL * Math.abs(gMed));
        for (int i = 0; i < n; i++) {
            if (Math.abs(y[i] - gMed) > gThreshold) {
                bad[i] = true;
            }
        }

        //3) 孤立尖刺（迭代两轮，每轮用上一轮结果重新选锚点）
        for (int round = 0; round < ROUNDS; round++) {
            double stepMed = stepMedian(y, bad);
            if (stepMed < 0) {
                break;
            }
            boolean changed = false;
            double[] window = new double[HALF_WINDOW * 2 + 1];
            for (int i = 0; i < n; i++) {
                if (bad[i]) {
                    continue;
                }
                int from = Math.max(0, i - HALF_WINDOW);
                int to = Math.min(n - 1, i + HALF_WINDOW);
                int len = 0;
                for (int j = from; j <= to; j++) {
                    if (!bad[j] || j == i) {
                        window[len++] = y[j];
                    }
                }
                double med = median(window, 0, len - 1);
                double sigma = 1.4826 * mad(window, 0, len - 1, med);
                double threshold = Math.max(Math.max(N_SIGMA * sigma, STEP_K * stepMed),
                        Math.max(LEVEL_K * Math.abs(med), MIN_ABS));
                if (Math.abs(y[i] - med) <= threshold) {
                    continue;
                }
                //孤立性：左右锚点彼此接近，且该点与两侧锚点都相差很大
                double anchorL = anchor(y, bad, i, -1);
                double anchorR = anchor(y, bad, i, 1);
                if (Double.isNaN(anchorL) || Double.isNaN(anchorR)) {
                    continue;
                }
                if (Math.abs(anchorL - anchorR) > threshold / 2) {
                    continue;
                }
                if (Math.abs(y[i] - anchorL) > threshold / 2 && Math.abs(y[i] - anchorR) > threshold / 2) {
                    bad[i] = true;
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
        }

        List<Integer> outDisp = new ArrayList<>(n);
        List<Integer> outSig = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            if (bad[i]) {
                continue;
            }
            outSig.add(s0.get(i));
            outDisp.add(d0.get(i));
        }
        return new Result(outDisp, outSig, n0 - outSig.size());
    }

    /** 取 from 方向（step=-1 向左，step=+1 向右）最近若干个有效点的中位数，没有则返回 NaN。 */
    private static double anchor(double[] y, boolean[] bad, int from, int step) {
        double[] buf = new double[ANCHOR_COUNT];
        int k = 0;
        for (int j = 1; j <= ANCHOR_RANGE && k < ANCHOR_COUNT; j++) {
            int idx = from + step * j;
            if (idx < 0 || idx >= y.length) {
                break;
            }
            if (bad[idx]) {
                continue;
            }
            buf[k++] = y[idx];
        }
        if (k == 0) {
            return Double.NaN;
        }
        return median(buf, 0, k - 1);
    }

    /** 相邻有效点步长的中位数；没有可用相邻对时返回 -1。 */
    private static double stepMedian(double[] y, boolean[] bad) {
        double[] diffs = new double[y.length];
        int k = 0;
        for (int i = 0; i + 1 < y.length; i++) {
            if (bad[i] || bad[i + 1]) {
                continue;
            }
            diffs[k++] = Math.abs(y[i + 1] - y[i]);
        }
        if (k == 0) {
            return -1;
        }
        return median(diffs, 0, k - 1);
    }

    /** 闭区间 [from, to] 的中位数（内部拷贝后排序，不改动入参）。 */
    private static double median(double[] src, int from, int to) {
        int len = to - from + 1;
        double[] tmp = new double[len];
        System.arraycopy(src, from, tmp, 0, len);
        Arrays.sort(tmp);
        int mid = len / 2;
        return len % 2 == 1 ? tmp[mid] : (tmp[mid - 1] + tmp[mid]) / 2.0;
    }

    /** 闭区间 [from, to] 相对 med 的绝对偏差中位数（MAD）。 */
    private static double mad(double[] src, int from, int to, double med) {
        int len = to - from + 1;
        double[] tmp = new double[len];
        for (int i = 0; i < len; i++) {
            tmp[i] = Math.abs(src[from + i] - med);
        }
        Arrays.sort(tmp);
        int mid = len / 2;
        return len % 2 == 1 ? tmp[mid] : (tmp[mid - 1] + tmp[mid]) / 2.0;
    }
}
