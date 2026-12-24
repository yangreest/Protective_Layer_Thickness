package com.example.gtj_sd_dg240.utils;

import com.example.gtj_sd_dg240.model.ScanPointBean;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 钢筋笼扫描曲线寻点（移植自 E:\Code\_v1\find_points.py）。
 * <p>
 * 取点口径（与「钢筋笼扫描路径示意图」一致）：
 * <pre>
 *   V0-1~V0-4    1~4 号路径的中间波谷（两个中间波峰之间的波谷）
 *   V1-1~V1-8    1~4 号路径的中间两个波峰（每条路径 2 个）
 *   V1-9~V1-16   5~8 号路径中间波峰左右两侧的波谷（每条路径 2 个）
 *   V2-1、V2-2   9、10 号路径的中间波谷
 *   V3-1~V3-4    9、10 号路径的中间两个波峰
 *   V3-5~V3-8    5~8 号路径的中间波峰
 * </pre>
 * 取值 = 极值点及其左右各 1 个点（共 3 点）的平均。
 * <p>
 * 路径编号 1~10 对应参考工程的 1.txt ~ 10.txt：
 * 1↔3、2↔4 为纵筋间隙的竖向路径，5↔6、7↔8 为压在箍筋上的横向路径，
 * 9↔10 为中间纵筋正上方的竖向路径。
 */
public class ScanPointFinder {

    // ------------------------------------------------------------------ 参数
    public static final double VALLEY_FLOOR_REL = 0.02;   //候选谷的最低显著性（相对极差）
    public static final double GAP_RATIO_4PEAK = 0.05;    //需「两个波峰」的曲线（1~4、9、10）
    public static final double GAP_RATIO_3PEAK = 0.5;     //需「中间波峰」的曲线（5~8）
    public static final int SMOOTH_WIN = 9;               //峰谷检测用的平滑窗口
    public static final double MIN_SEP_REL = 0.03;        //相邻谷的最小间距（相对曲线长度）
    public static final int MIN_SEP_ABS = 8;
    public static final int HEAD_MAX = 6;                 //最多剔除的开头点数
    public static final double HEAD_TOL_REL = 0.03;       //开头点与后续中位数偏差超过极差 3% 即视为保持值
    public static final double WEAK_VALLEY_RATIO = 0.25;  //第 3 谷显著性低于第 2 谷该比例时标记待复核
    public static final double WEAK_VALLEY_ABS_REL = 0.05;//第 3 谷显著度低于极差该比例时标记待复核
    public static final double V1_DEV_LIMIT = 15.0;       //5678 与 1234 的 V1 偏差超过该百分比即「以 1234 为准」

    // ------------------------------------------------------------------ 路径
    public static final int PATH_COUNT = 10;
    public static final int[] GROUP_1234 = {1, 2, 3, 4};
    public static final int[] GROUP_5678 = {5, 6, 7, 8};
    public static final int[] GROUP_910 = {9, 10};

    // ------------------------------------------------------------------ 测点与分量
    public static final String[] GROUPS = {"V0", "V1a", "V1b", "V2", "V3a", "V3b"};
    public static final String[][] GROUP_COLS = {
            {"V0-1", "V0-2", "V0-3", "V0-4"},
            {"V1-1", "V1-2", "V1-3", "V1-4", "V1-5", "V1-6", "V1-7", "V1-8"},
            {"V1-9", "V1-10", "V1-11", "V1-12", "V1-13", "V1-14", "V1-15", "V1-16"},
            {"V2-1", "V2-2"},
            {"V3-1", "V3-2", "V3-3", "V3-4"},
            {"V3-5", "V3-6", "V3-7", "V3-8"}
    };
    /** 一个分量至少要有多少个可用测点才允许参与反演（组内点数的一半，向上取整）。 */
    public static final int[] MIN_COVER = {2, 4, 4, 1, 2, 2};
    public static final String[] GROUP_DESC = {
            "1~4 号路径中间波谷（网格中心，无钢筋）",
            "1~4 号路径中间两峰（螺旋筋正上方）",
            "5~8 号路径中间峰两侧波谷（同一点，另一路径）",
            "9、10 号路径中间波谷（纵筋正上方）",
            "9、10 号路径中间两峰（纵筋+螺旋筋交汇）",
            "5~8 号路径中间波峰（同一点，另一路径）"
    };
    public static final String[] ALL_COLS;

    static {
        List<String> cols = new ArrayList<>();
        for (String[] groupCols : GROUP_COLS) {
            cols.addAll(Arrays.asList(groupCols));
        }
        ALL_COLS = cols.toArray(new String[0]);
    }

    public static int groupIndexOf(String col) {
        for (int g = 0; g < GROUP_COLS.length; g++) {
            for (String c : GROUP_COLS[g]) {
                if (c.equals(col)) {
                    return g;
                }
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ 曲线
    /** 一条路径曲线的峰谷结构（索引为采样点下标，0 起）。 */
    public static class Curve {
        public double[] y;                 //信号值
        public int[] x;                    //位移
        public int preferPeaks;            //4：期望 4 峰；3：期望 3~4 峰
        public boolean valid;              //数据是否足够
        public int cut;                    //剔除的开头「保持值」点数
        public double rng;                 //平滑后极差
        public int[] valleys = new int[0]; //采用的波谷
        public int[] peaks = new int[0];   //波峰（相邻谷之间的最高点 + 首尾高台）
        public int[] allValleys = new int[0];     //全部候选谷，按显著性降序
        public double[] allValleyProm = new double[0];
        public boolean weakThird;          //第 3 个波谷相对第 2 个过于微弱
        public boolean weakAbs;            //第 3 个波谷显著度接近噪声下限
        public double thirdProm;
        public int altMidPeak = -1;        //5~8 号路径未采用的另一个中间波峰候选

        public int getPeakCount() {
            return peaks.length;
        }

        public String getTag() {
            return getPeakCount() + "峰";
        }

        public String getExpect() {
            return preferPeaks == 4 ? "4峰" : "3~4峰";
        }

        public boolean isOk() {
            return preferPeaks == 4 ? getPeakCount() == 4 : (getPeakCount() == 3 || getPeakCount() == 4);
        }

        /** 中间波峰：4 峰取中间两个，3 峰取中间一个。 */
        public int[] midPeaks() {
            if (getPeakCount() >= 4) {
                return new int[]{peaks[1], peaks[2]};
            }
            if (getPeakCount() == 3) {
                return new int[]{peaks[1]};
            }
            return peaks.clone();
        }

        /** 中间两个波峰之间的波谷；3 峰曲线无中间波谷。 */
        public int midValley() {
            int[] mids = midPeaks();
            if (mids.length >= 2) {
                return argMin(y, mids[0], mids[1]);
            }
            return -1;
        }

        /** 紧邻指定波峰左右两侧的波谷，缺失用 -1 表示。 */
        public int[] flankValleys(int peak) {
            int left = -1, right = -1;
            for (int v : valleys) {
                if (v < peak) {
                    left = v;
                }
            }
            for (int v : valleys) {
                if (v > peak) {
                    right = v;
                    break;
                }
            }
            return new int[]{left, right};
        }

        public String valleyCands() {
            if (valleys.length == 0) {
                return "无";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < valleys.length; i++) {
                if (i > 0) {
                    sb.append("、");
                }
                sb.append("点").append(valleys[i] + 1).append("=").append(String.format("%.0f", y[valleys[i]]));
            }
            return sb.toString();
        }
    }

    private static class Cand {
        int idx;
        double prom;

        Cand(int idx, double prom) {
            this.idx = idx;
            this.prom = prom;
        }
    }

    // ------------------------------------------------------------------ 基础运算
    /** 极值点及其左右各 1 个点（共 3 点）的平均。 */
    public static double avg3(double[] y, int i) {
        int lo = Math.max(i - 1, 0);
        int hi = Math.min(i + 1, y.length - 1);
        double sum = 0;
        for (int k = lo; k <= hi; k++) {
            sum += y[k];
        }
        return sum / (hi - lo + 1);
    }

    private static int argMin(double[] y, int a, int b) {
        int lo = Math.max(a, 0);
        int hi = Math.min(b, y.length - 1);
        int best = lo;
        for (int i = lo; i <= hi; i++) {
            if (y[i] < y[best]) {
                best = i;
            }
        }
        return best;
    }

    private static int argMax(double[] y, int a, int b) {
        int lo = Math.max(a, 0);
        int hi = Math.min(b, y.length - 1);
        int best = lo;
        for (int i = lo; i <= hi; i++) {
            if (y[i] > y[best]) {
                best = i;
            }
        }
        return best;
    }

    private static double median(double[] y, int from, int toExclusive) {
        double[] tmp = Arrays.copyOfRange(y, from, toExclusive);
        Arrays.sort(tmp);
        int n = tmp.length;
        if (n == 0) {
            return 0;
        }
        return n % 2 == 1 ? tmp[n / 2] : (tmp[n / 2 - 1] + tmp[n / 2]) / 2d;
    }

    /** 剔除开头 1~3 个「保持值」（上一段末尾的旧读数）。 */
    public static int headCut(double[] y) {
        if (y.length < 20) {
            return 0;
        }
        double max = y[0], min = y[0];
        for (double v : y) {
            max = Math.max(max, v);
            min = Math.min(min, v);
        }
        double rng = max - min;
        if (rng <= 0) {
            return 0;
        }
        double tol = HEAD_TOL_REL * rng;
        int i = 0;
        while (i < HEAD_MAX && i + 1 + 5 < y.length) {
            double ref = median(y, i + 1, i + 1 + 5);
            if (Math.abs(y[i] - ref) > tol) {
                i++;
            } else {
                break;
            }
        }
        return i;
    }

    /** 边缘填充的滑动平均，长度与输入一致。 */
    public static double[] smooth(double[] y, int w) {
        if (y.length < w) {
            return y.clone();
        }
        int pad = w / 2;
        double[] yp = new double[y.length + 2 * pad];
        for (int i = 0; i < yp.length; i++) {
            int src = Math.min(Math.max(i - pad, 0), y.length - 1);
            yp[i] = y[src];
        }
        double[] out = new double[y.length];
        for (int i = 0; i < out.length; i++) {
            double sum = 0;
            for (int k = 0; k < w; k++) {
                sum += yp[i + k];
            }
            out[i] = sum / w;
        }
        return out;
    }

    /** 等价于 scipy.signal.find_peaks(v, prominence=minProm)，返回按位置升序的峰。 */
    private static List<Cand> findPeaks(double[] v, double minProm) {
        int n = v.length;
        List<Integer> peaks = new ArrayList<>();
        int i = 1;
        while (i < n - 1) {
            if (v[i] > v[i - 1]) {
                int j = i;
                while (j + 1 < n && v[j + 1] == v[i]) {
                    j++;
                }
                if (j < n - 1 && v[j] > v[j + 1]) {
                    peaks.add((i + j) / 2);   //平台取中点
                }
                i = j + 1;
            } else {
                i++;
            }
        }
        List<Cand> out = new ArrayList<>();
        for (int p : peaks) {
            int iMin = p;
            while (iMin > 0 && v[iMin - 1] <= v[p]) {
                iMin--;
            }
            int iMax = p;
            while (iMax < n - 1 && v[iMax + 1] <= v[p]) {
                iMax++;
            }
            double leftMin = v[p], rightMin = v[p];
            for (int k = iMin; k <= p; k++) {
                leftMin = Math.min(leftMin, v[k]);
            }
            for (int k = p; k <= iMax; k++) {
                rightMin = Math.min(rightMin, v[k]);
            }
            double prom = v[p] - Math.max(leftMin, rightMin);
            if (prom >= minProm) {
                out.add(new Cand(p, prom));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 曲线分析
    public static Curve analyze(double[] y, int[] x, int preferPeaks) {
        Curve c = new Curve();
        c.y = y;
        c.x = x;
        c.preferPeaks = preferPeaks;
        if (y == null || y.length < 10) {
            c.valid = false;
            return c;
        }
        c.valid = true;
        c.cut = headCut(y);
        double[] yy = Arrays.copyOfRange(y, c.cut, y.length);
        double[] s = smooth(yy, SMOOTH_WIN);
        double smax = s[0], smin = s[0];
        for (double v : s) {
            smax = Math.max(smax, v);
            smin = Math.min(smin, v);
        }
        c.rng = smax - smin;
        double floor = Math.max(VALLEY_FLOOR_REL * c.rng, 1.0);
        double[] neg = new double[s.length];
        for (int i = 0; i < s.length; i++) {
            neg[i] = -s[i];
        }
        List<Cand> cand = findPeaks(neg, floor);
        // 合并间距过小的相邻谷（平底谷会被平滑切成两个极小值），保留较深者
        int minSep = Math.max(MIN_SEP_ABS, (int) (MIN_SEP_REL * y.length));
        List<Cand> merged = new ArrayList<>();
        for (Cand cd : cand) {
            if (!merged.isEmpty() && cd.idx - merged.get(merged.size() - 1).idx < minSep) {
                if (cd.prom > merged.get(merged.size() - 1).prom) {
                    merged.set(merged.size() - 1, cd);
                }
            } else {
                merged.add(cd);
            }
        }
        Integer[] order = new Integer[merged.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> Double.compare(merged.get(b).prom, merged.get(a).prom));

        // 自适应选取谷数：3 谷 -> 4 峰，2 谷 -> 3 峰
        double ratio = preferPeaks == 4 ? GAP_RATIO_4PEAK : GAP_RATIO_3PEAK;
        int k;
        if (order.length >= 3 && merged.get(order[2]).prom >= ratio * merged.get(order[1]).prom) {
            k = 3;
        } else if (order.length >= 2) {
            k = 2;
        } else {
            k = order.length;
        }
        List<Cand> picked = new ArrayList<>();
        for (int i = 0; i < k; i++) {
            picked.add(merged.get(order[i]));
        }
        picked.sort((a, b) -> Integer.compare(a.idx, b.idx));
        if (k == 3 && order.length >= 3) {
            c.weakThird = merged.get(order[2]).prom < WEAK_VALLEY_RATIO * merged.get(order[1]).prom;
            c.weakAbs = merged.get(order[2]).prom < WEAK_VALLEY_ABS_REL * c.rng;
        }
        c.thirdProm = order.length >= 3 ? merged.get(order[2]).prom : 0;

        c.allValleys = new int[order.length];
        c.allValleyProm = new double[order.length];
        for (int i = 0; i < order.length; i++) {
            c.allValleys[i] = merged.get(order[i]).idx + c.cut;
            c.allValleyProm[i] = merged.get(order[i]).prom;
        }

        // 谷位置回到原始数据的局部最小值（平滑会略微偏移极值位置）
        int half = Math.max(SMOOTH_WIN / 2, 1);
        int[] valleys = new int[picked.size()];
        for (int i = 0; i < picked.size(); i++) {
            int v = picked.get(i).idx + c.cut;
            valleys[i] = argMin(y, v - half, v + half);
        }
        c.valleys = valleys;

        // 峰 = 相邻谷之间的最高点 + 首尾高台
        int[] bounds = new int[valleys.length + 2];
        bounds[0] = c.cut;
        System.arraycopy(valleys, 0, bounds, 1, valleys.length);
        bounds[bounds.length - 1] = y.length - 1;
        List<Integer> peaks = new ArrayList<>();
        for (int i = 0; i < bounds.length - 1; i++) {
            int a = bounds[i], b = bounds[i + 1];
            if (b - a < 2) {
                continue;
            }
            peaks.add(argMax(y, a, b));
        }
        c.peaks = new int[peaks.size()];
        for (int i = 0; i < peaks.size(); i++) {
            c.peaks[i] = peaks.get(i);
        }
        return c;
    }

    public static int preferPeaksOf(int path) {
        for (int p : GROUP_5678) {
            if (p == path) {
                return 3;
            }
        }
        return 4;
    }

    // ------------------------------------------------------------------ 提取
    public static class ExtractResult {
        /** 30 个测点，键为列名，顺序同 ALL_COLS。 */
        public final LinkedHashMap<String, ScanPointBean> points = new LinkedHashMap<>();
        /** 5~8 号路径未采用的另一个中间波峰候选（供人工复核）。 */
        public final Map<Integer, Integer> altMidPeak = new LinkedHashMap<>();
        /** 正反两次测量峰数不一致的路径对。 */
        public final List<String> pairBad = new ArrayList<>();
        public double v1Deviation;   //V1 的 5678 与 1234 均值偏差百分比
    }

    private static class MidPick {
        int index;
        String note;
        boolean review;
    }

    /** 选定 5~8 号路径的「中间波峰」。 */
    private static MidPick pickMidPeak(Curve c, Curve partner) {
        MidPick pick = new MidPick();
        int[] mids = c.midPeaks();
        if (mids.length == 1) {
            pick.index = mids[0];
            pick.note = "3峰：中间波峰唯一";
            pick.review = false;
            return pick;
        }
        if (mids.length == 0) {
            pick.index = argMax(c.y, c.cut, c.y.length - 1);
            pick.note = "未检测到波峰，退化为全曲线最大值";
            pick.review = true;
            return pick;
        }
        if (partner != null && partner.valid && partner.midPeaks().length == 1) {
            double target = avg3(partner.y, partner.midPeaks()[0]);
            int best = mids[0];
            for (int m : mids) {
                if (Math.abs(avg3(c.y, m) - target) < Math.abs(avg3(c.y, best) - target)) {
                    best = m;
                }
            }
            int other = mids[0] == best ? mids[1] : mids[0];
            c.altMidPeak = other;
            pick.index = best;
            pick.note = "4峰：配对路径为3峰（中间波峰" + String.format("%.0f", target) + "），取最接近者；另一候选点"
                    + (other + 1) + "=" + String.format("%.0f", avg3(c.y, other));
            pick.review = true;
            return pick;
        }
        int lo = mids[0];
        for (int m : mids) {
            if (c.y[m] < c.y[lo]) {
                lo = m;
            }
        }
        int other = mids[0] == lo ? mids[1] : mids[0];
        c.altMidPeak = other;
        pick.index = lo;
        pick.note = "4峰：取中间两峰中较低者；另一候选点" + (other + 1) + "=" + String.format("%.0f", avg3(c.y, other));
        pick.review = true;
        return pick;
    }

    /**
     * 由 10 条路径曲线提取 30 个测点。
     *
     * @param curves 路径编号（1~10）-> 曲线；缺失的路径自动跳过，对应测点标记为未取到
     */
    public static ExtractResult extract(Map<Integer, Curve> curves) {
        ExtractResult result = new ExtractResult();
        for (Map.Entry<Integer, Curve> entry : curves.entrySet()) {
            entry.getValue().altMidPeak = -1;
        }

        // ---- V0：1~4 号路径中间两个波峰之间的波谷
        for (int b = 0; b < GROUP_1234.length; b++) {
            int path = GROUP_1234[b];
            Curve c = curves.get(path);
            if (c == null || !c.valid) {
                continue;
            }
            int v = c.midValley();
            if (v >= 0) {
                put(result, c, GROUP_COLS[0][b], path, v, true, c.getTag() + "：两个中间波峰之间的波谷", false);
            } else {
                int fallback = c.valleys.length > 0 ? c.valleys[0] : argMin(c.y, c.cut, c.y.length - 1);
                put(result, c, GROUP_COLS[0][b], path, fallback, true,
                        c.getTag() + "：无中间波谷，退化为最靠前的波谷；候选谷：" + c.valleyCands(), true);
            }
        }

        // ---- V1-1~V1-8：1~4 号路径的中间两个波峰
        for (int b = 0; b < GROUP_1234.length; b++) {
            int path = GROUP_1234[b];
            Curve c = curves.get(path);
            if (c == null || !c.valid) {
                continue;
            }
            int[] mids = c.midPeaks();
            for (int k = 0; k < mids.length && k < 2; k++) {
                put(result, c, GROUP_COLS[1][b * 2 + k], path, mids[k], false,
                        c.getTag() + "：中间第" + (k + 1) + "个波峰", false);
            }
        }

        // ---- 5~8 号路径的中间波峰（V3-5~V3-8 与 V1-9~V1-16 共用）
        Map<Integer, MidPick> mid5678 = new LinkedHashMap<>();
        for (int path : GROUP_5678) {
            Curve c = curves.get(path);
            if (c == null || !c.valid) {
                continue;
            }
            int partnerPath = path == 5 ? 6 : (path == 6 ? 5 : (path == 7 ? 8 : 7));
            mid5678.put(path, pickMidPeak(c, curves.get(partnerPath)));
            if (c.altMidPeak >= 0) {
                result.altMidPeak.put(path, c.altMidPeak);
            }
        }

        // ---- V1-9~V1-16：5~8 号路径中间波峰两侧的波谷
        for (int b = 0; b < GROUP_5678.length; b++) {
            int path = GROUP_5678[b];
            Curve c = curves.get(path);
            MidPick pick = mid5678.get(path);
            if (c == null || !c.valid || pick == null) {
                continue;
            }
            int[] flanks = c.flankValleys(pick.index);
            for (int k = 0; k < 2; k++) {
                String col = GROUP_COLS[2][b * 2 + k];
                String side = k == 0 ? "左" : "右";
                int v = flanks[k];
                if (v < 0) {
                    v = k == 0 ? argMin(c.y, c.cut, pick.index) : argMin(c.y, pick.index, c.y.length - 1);
                    put(result, c, col, path, v, true,
                            pick.note + "；中间波峰" + side + "侧无显著波谷，退化为该侧最小值", true);
                } else {
                    put(result, c, col, path, v, true, pick.note + "；中间波峰" + side + "侧波谷", pick.review);
                }
            }
        }

        // ---- V2：9、10 号路径中间两个波峰之间的波谷
        for (int b = 0; b < GROUP_910.length; b++) {
            int path = GROUP_910[b];
            Curve c = curves.get(path);
            if (c == null || !c.valid) {
                continue;
            }
            int v = c.midValley();
            if (v >= 0) {
                put(result, c, GROUP_COLS[3][b], path, v, true, c.getTag() + "：两个中间波峰之间的波谷", false);
            } else {
                int fallback = c.valleys.length > 0 ? c.valleys[0] : argMin(c.y, c.cut, c.y.length - 1);
                put(result, c, GROUP_COLS[3][b], path, fallback, true,
                        c.getTag() + "：无中间波谷，退化为最靠前的波谷；候选谷：" + c.valleyCands(), true);
            }
        }

        // ---- V3-1~V3-4：9、10 号路径的中间两个波峰
        for (int b = 0; b < GROUP_910.length; b++) {
            int path = GROUP_910[b];
            Curve c = curves.get(path);
            if (c == null || !c.valid) {
                continue;
            }
            int[] mids = c.midPeaks();
            for (int k = 0; k < mids.length && k < 2; k++) {
                put(result, c, GROUP_COLS[4][b * 2 + k], path, mids[k], false,
                        c.getTag() + "：中间第" + (k + 1) + "个波峰", false);
            }
        }

        // ---- V3-5~V3-8：5~8 号路径的中间波峰
        for (int b = 0; b < GROUP_5678.length; b++) {
            int path = GROUP_5678[b];
            Curve c = curves.get(path);
            MidPick pick = mid5678.get(path);
            if (c == null || !c.valid || pick == null) {
                continue;
            }
            put(result, c, GROUP_COLS[5][b], path, pick.index, false, pick.note, pick.review);
        }

        // ---- 未取到的测点
        for (String col : ALL_COLS) {
            if (result.points.containsKey(col)) {
                continue;
            }
            ScanPointBean bean = new ScanPointBean();
            bean.col = col;
            bean.group = GROUPS[Math.max(groupIndexOf(col), 0)];
            bean.path = sourcePathOf(col);
            bean.valley = isValleyCol(col);
            bean.index = -1;
            bean.review = true;
            Curve c = curves.get(bean.path);
            if (c == null || !c.valid) {
                bean.note = "路径 " + bean.path + " 尚未采集或数据过少";
            } else {
                bean.note = "路径 " + bean.path + " 仅检测到 " + c.getPeakCount() + " 峰（期望 " + c.getExpect()
                        + "），未取到该" + bean.getKindText() + "；候选谷：" + c.valleyCands();
            }
            result.points.put(col, bean);
        }

        // ---- 同一路径正反两次测量的峰数一致性
        int[][] pairs = {{1, 3}, {2, 4}, {5, 6}, {7, 8}, {9, 10}};
        for (int[] pair : pairs) {
            Curve ca = curves.get(pair[0]);
            Curve cb = curves.get(pair[1]);
            if (ca != null && cb != null && ca.valid && cb.valid && ca.getPeakCount() != cb.getPeakCount()) {
                result.pairBad.add("路径" + pair[0] + "(" + ca.getTag() + ")≠路径" + pair[1] + "(" + cb.getTag() + ")");
            }
        }

        // ---- V1 的 1234 / 5678 均值偏差（仅作数据质量提示）
        double sumA = 0, sumB = 0;
        int cntA = 0, cntB = 0;
        for (String col : GROUP_COLS[1]) {
            ScanPointBean bean = result.points.get(col);
            if (bean != null && bean.isValid()) {
                sumA += bean.value;
                cntA++;
            }
        }
        for (String col : GROUP_COLS[2]) {
            ScanPointBean bean = result.points.get(col);
            if (bean != null && bean.isValid()) {
                sumB += bean.value;
                cntB++;
            }
        }
        if (cntA > 0 && cntB > 0) {
            double ma = sumA / cntA, mb = sumB / cntB;
            result.v1Deviation = ma > 0 ? Math.abs(mb - ma) / ma * 100 : 0;
        }
        return result;
    }

    private static void put(ExtractResult result, Curve c, String col, int path, int index,
                            boolean valley, String note, boolean review) {
        ScanPointBean bean = new ScanPointBean();
        bean.col = col;
        bean.group = GROUPS[Math.max(groupIndexOf(col), 0)];
        bean.path = path;
        bean.valley = valley;
        bean.index = index;
        bean.value = avg3(c.y, index);
        bean.review = review;
        StringBuilder sb = new StringBuilder(note == null ? "" : note);
        if (c.weakThird) {
            sb.append("；第3个波谷显著度明显低于第2个，峰谷判读需人工复核");
            bean.review = true;
        }
        if (c.weakAbs) {
            sb.append("；第3个波谷显著度仅 ").append(String.format("%.0f", c.thirdProm))
                    .append("（极差 ").append(String.format("%.0f", c.rng)).append("），接近噪声下限，需人工复核");
            bean.review = true;
        }
        if (!c.isOk()) {
            sb.append("；曲线仅检测到 ").append(c.getPeakCount()).append(" 峰（期望 ").append(c.getExpect())
                    .append("），候选谷：").append(c.valleyCands()).append("，需人工复核");
            bean.review = true;
        }
        bean.note = sb.toString();
        result.points.put(col, bean);
    }

    /** 测点来源路径。 */
    public static int sourcePathOf(String col) {
        int g = groupIndexOf(col);
        if (g < 0) {
            return -1;
        }
        int idx = Arrays.asList(GROUP_COLS[g]).indexOf(col);
        switch (g) {
            case 0:   //V0-1~4
                return GROUP_1234[idx];
            case 1:   //V1-1~8
                return GROUP_1234[idx / 2];
            case 2:   //V1-9~16
                return GROUP_5678[idx / 2];
            case 3:   //V2-1~2
                return GROUP_910[idx];
            case 4:   //V3-1~4
                return GROUP_910[idx / 2];
            case 5:   //V3-5~8
                return GROUP_5678[idx];
            default:
                return -1;
        }
    }

    private static boolean isValleyCol(String col) {
        int g = groupIndexOf(col);
        return g == 0 || g == 2 || g == 3;
    }

    /** 路径说明（步骤流程指导用）。 */
    public static String pathTitle(int path) {
        switch (path) {
            case 1:
                return "路径 1（1→3）纵筋间隙 · 竖向";
            case 2:
                return "路径 2（2→4）纵筋间隙 · 竖向";
            case 3:
                return "路径 3（3→1）纵筋间隙 · 竖向";
            case 4:
                return "路径 4（4→2）纵筋间隙 · 竖向";
            case 5:
                return "路径 5（5→6）压在箍筋上 · 横向";
            case 6:
                return "路径 6（6→5）压在箍筋上 · 横向";
            case 7:
                return "路径 7（7→8）压在箍筋上 · 横向";
            case 8:
                return "路径 8（8→7）压在箍筋上 · 横向";
            case 9:
                return "路径 9（9→10）中间纵筋正上方 · 竖向";
            case 10:
                return "路径 10（10→9）中间纵筋正上方 · 竖向";
            default:
                return "路径 " + path;
        }
    }

    /** 路径操作要点。 */
    public static String pathGuide(int path) {
        switch (path) {
            case 1:
            case 2:
            case 3:
            case 4:
                return "把探头放在两根纵筋之间的空隙里，沿电杆轴向匀速推拉一个完整行程。"
                        + "曲线应为「深谷 + 谷间高台」交替的 4 峰结构：中间波谷即网格中心（V0），"
                        + "中间两个波峰即螺旋筋正上方（V1）。";
            case 5:
            case 6:
            case 7:
            case 8:
                return "把探头压在箍筋（螺旋筋）上，沿圆周方向匀速推拉一个完整行程。"
                        + "曲线应为 3~4 峰结构：中间波峰即纵筋与箍筋交汇点（V3），"
                        + "该波峰左右两侧的波谷即同一物理点的另一路径读数（V1）。";
            case 9:
            case 10:
                return "把探头正对中间那根纵筋，沿电杆轴向匀速推拉一个完整行程。"
                        + "曲线应为 4 峰结构：中间波谷即纵筋正上方（V2），"
                        + "中间两个波峰即纵筋与螺旋筋交汇（V3）。";
            default:
                return "";
        }
    }

    /** 路径对应的测点。 */
    public static String pathPoints(int path) {
        List<String> cols = new ArrayList<>();
        for (String col : ALL_COLS) {
            if (sourcePathOf(col) == path) {
                cols.add(col);
            }
        }
        return String.join("、", cols);
    }

    // ------------------------------------------------------------------ 特征
    /** 各分量的可用测点数（下标同 GROUPS）。 */
    public static int[] componentCounts(Map<String, ScanPointBean> points) {
        int[] counts = new int[GROUPS.length];
        for (int g = 0; g < GROUPS.length; g++) {
            int cnt = 0;
            for (String col : GROUP_COLS[g]) {
                ScanPointBean bean = points.get(col);
                if (bean != null && bean.isValid()) {
                    cnt++;
                }
            }
            counts[g] = cnt;
        }
        return counts;
    }

    /**
     * 各分量的几何均值（幅值噪声近似乘性，与 confirmed_dataset.py 一致）。
     * 可用测点数不足 MIN_COVER 的分量不参与反演，返回值中不含该键。
     */
    public static Map<String, Double> componentValues(Map<String, ScanPointBean> points) {
        Map<String, Double> values = new LinkedHashMap<>();
        int[] counts = componentCounts(points);
        for (int g = 0; g < GROUPS.length; g++) {
            if (counts[g] < MIN_COVER[g]) {
                continue;
            }
            double sum = 0;
            int cnt = 0;
            for (String col : GROUP_COLS[g]) {
                ScanPointBean bean = points.get(col);
                if (bean != null && bean.isValid()) {
                    sum += Math.log(bean.value);
                    cnt++;
                }
            }
            values.put(GROUPS[g], Math.exp(sum / cnt));
        }
        return values;
    }

    /** 已取到的测点总数。 */
    public static int validPointCount(Map<String, ScanPointBean> points) {
        int cnt = 0;
        for (ScanPointBean bean : points.values()) {
            if (bean.isValid()) {
                cnt++;
            }
        }
        return cnt;
    }

    /** 需人工复核的测点总数。 */
    public static int reviewPointCount(Map<String, ScanPointBean> points) {
        int cnt = 0;
        for (ScanPointBean bean : points.values()) {
            if (bean.review) {
                cnt++;
            }
        }
        return cnt;
    }
}
