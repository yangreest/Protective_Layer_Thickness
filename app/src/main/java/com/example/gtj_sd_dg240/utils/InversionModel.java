package com.example.gtj_sd_dg240.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 钢筋直径 / 保护层厚度反演模型（移植自 E:\Code\_v1\inversion_model.py）。
 * <p>
 * 分量模型（对数域）：{@code ln A_g = a(d_k) + p_g·ln(h + c_g)}，
 * 每个标定直径一个自由水平，{@code c_g} 由网格搜索确定，反演按分量 σ 加权。
 * <p>
 * 反演：遍历每个标定直径 d_k，解最优 h，取加权残差最小者
 * <pre>min_h  Σ_g [ (ln A_g,实测 − ln A_g,模型(d_k, h)) / σ_g ]²</pre>
 * 直径只做「标定水平判别」（实测直径响应严重非单调，不能连续插值），
 * 保护层厚度为连续估计。
 * <p>
 * 模型参数来自 {@code assets/model_inversion.json}（v1 留一验算：直径判别 34/36，
 * 保护层 MAE 0.96 mm、合格 33/36）。
 */
public class InversionModel {

    public static final double H_MIN = 2.0;
    public static final double H_MAX = 45.0;
    private static final int H_GRID = 441;
    private static final double GOLDEN = (Math.sqrt(5) - 1) / 2;
    /** 保护层有效范围（超出属外推）。 */
    public static final double H_VALID_MIN = 9.0;
    public static final double H_VALID_MAX = 35.0;

    // ------------------------------------------------------------------ 数据结构
    public static class Component {
        public String name;
        public String form;
        public double c;
        public double[] coef;
        public double[] levels;
        public boolean useGeom;
        public int n;
        public double rmse;
        public double sigma;
    }

    /** 某个标定直径的反演结果。 */
    public static class Row {
        public double d;       //标定直径
        public double h;       //该直径下解出的保护层厚度
        public double rms;     //加权残差 RMS
        public double rmsLog;  //未加权对数残差 RMS
        public int n;          //参与分量数
    }

    public static class Result {
        public double d;          //判别直径
        public double h;          //保护层厚度（原始解，未做偏置修正）
        public double rms;        //加权残差 RMS
        public double rmsLog;     //未加权对数残差 RMS
        public double u;          //笼体几何因子（几何项关闭时恒为 0）
        public int nComp;         //参与反演的分量数
        public double secondD;    //次优直径
        public double secondRms;  //次优直径的加权残差
        public double gap;        //置信比 = 次优残差 / 最优残差
        public boolean hAtBound;  //保护层解触到搜索边界
        public final Map<String, Double> res = new LinkedHashMap<>();     //exp(r)-1
        public final Map<String, Double> resLog = new LinkedHashMap<>();  //ln 实测 − ln 模型
        public final Map<String, Double> pred = new LinkedHashMap<>();   //模型预测值
        public final List<Row> table = new ArrayList<>();                 //按加权残差升序
    }

    // ------------------------------------------------------------------ 模型
    private final Map<String, Component> comps = new LinkedHashMap<>();
    private final Map<String, Double> sigma = new LinkedHashMap<>();
    private final Map<Double, Double> hBias = new LinkedHashMap<>();
    private String form = "free";
    private boolean useGeom;
    private boolean weighted = true;
    private double[] levels = new double[0];
    private double ambigRatio = 1.15;
    private double hTol = 2.0;

    public String getForm() {
        return form;
    }

    public boolean isUseGeom() {
        return useGeom;
    }

    public boolean isWeighted() {
        return weighted;
    }

    public double[] getLevels() {
        return levels.clone();
    }

    public double getAmbigRatio() {
        return ambigRatio;
    }

    public double getHTol() {
        return hTol;
    }

    public int getComponentCount() {
        return comps.size();
    }

    public List<String> getComponentNames() {
        return new ArrayList<>(comps.keySet());
    }

    public double getSigma(String name) {
        Double v = sigma.get(name);
        return v == null ? 1.0 : v;
    }

    public Component getComponent(String name) {
        return comps.get(name);
    }

    /** 按判别直径给出的保护层偏置修正量（v1 验算未发现显著偏差，通常为空）。 */
    public double getBias(double d) {
        Double v = hBias.get(d);
        return v == null ? 0.0 : v;
    }

    // ------------------------------------------------------------------ 反序列化
    public static InversionModel fromJson(String json) {
        InversionModel model = new InversionModel();
        JsonObject root = new JsonParser().parse(json).getAsJsonObject();
        JsonObject m = root.getAsJsonObject("model");
        model.form = m.get("form").getAsString();
        model.useGeom = m.has("use_geom") && m.get("use_geom").getAsBoolean();
        model.weighted = !m.has("weighted") || m.get("weighted").getAsBoolean();
        model.levels = toArray(m.getAsJsonArray("levels"));
        JsonObject sigmaObj = m.getAsJsonObject("sigma");
        for (String key : sigmaObj.keySet()) {
            model.sigma.put(key, sigmaObj.get(key).getAsDouble());
        }
        JsonObject compsObj = m.getAsJsonObject("components");
        for (String key : compsObj.keySet()) {
            JsonObject o = compsObj.getAsJsonObject(key);
            Component comp = new Component();
            comp.name = o.get("name").getAsString();
            comp.form = o.get("form").getAsString();
            comp.c = o.get("c").getAsDouble();
            comp.coef = toArray(o.getAsJsonArray("coef"));
            comp.levels = toArray(o.getAsJsonArray("levels"));
            comp.useGeom = o.has("use_geom") && o.get("use_geom").getAsBoolean();
            comp.n = o.has("n") ? o.get("n").getAsInt() : 0;
            comp.rmse = o.has("rmse") ? o.get("rmse").getAsDouble() : 0;
            comp.sigma = o.has("sigma") ? o.get("sigma").getAsDouble() : 1.0;
            model.comps.put(key, comp);
        }
        if (root.has("ambig_ratio")) {
            model.ambigRatio = root.get("ambig_ratio").getAsDouble();
        }
        if (root.has("h_tol")) {
            model.hTol = root.get("h_tol").getAsDouble();
        }
        if (root.has("h_bias") && root.get("h_bias").isJsonObject()) {
            JsonObject bias = root.getAsJsonObject("h_bias");
            for (String key : bias.keySet()) {
                try {
                    model.hBias.put(Double.parseDouble(key), bias.get(key).getAsDouble());
                } catch (NumberFormatException ignored) {
                    //键不是数字时忽略
                }
            }
        }
        return model;
    }

    private static double[] toArray(JsonArray array) {
        double[] out = new double[array.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = array.get(i).getAsDouble();
        }
        return out;
    }

    // ------------------------------------------------------------------ 预测
    /** 返回 ln A 预测值；该直径不在标定水平内时返回 NaN。 */
    public double predictLn(Component comp, double d, double h, double u) {
        double lhc = Math.log(h + comp.c);
        double[] row = design(comp, d, lhc, u);
        if (row == null) {
            return Double.NaN;
        }
        double sum = 0;
        int n = Math.min(row.length, comp.coef.length);
        for (int i = 0; i < n; i++) {
            sum += row[i] * comp.coef[i];
        }
        return sum;
    }

    private double[] design(Component comp, double d, double lhc, double u) {
        String f = comp.form == null ? "" : comp.form;
        if (!f.startsWith("free")) {
            return null;   //多项式直径项（quad/cubic）留一判别几乎全错，不支持
        }
        int lvCount = comp.levels.length;
        int idx = -1;
        for (int i = 0; i < lvCount; i++) {
            if (Math.abs(d - comp.levels[i]) < 1e-6) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            return null;
        }
        boolean inter = f.equals("free_i") || f.equals("free_iq");
        boolean quad = f.equals("free_q") || f.equals("free_iq");
        int size = lvCount + (inter ? lvCount : 1) + (quad ? 1 : 0) + (comp.useGeom ? 1 : 0);
        double[] row = new double[size];
        row[idx] = 1;
        int p = lvCount;
        if (inter) {
            row[p + idx] = lhc;
            p += lvCount;
        } else {
            row[p] = lhc;
            p += 1;
        }
        if (quad) {
            row[p] = lhc * lhc;
            p++;
        }
        if (comp.useGeom) {
            row[p] = u;
        }
        return row;
    }

    /** 笼体几何因子 u = lnV0实测 − lnV0模型(d,h)；几何项关闭时为 0。 */
    private double uOf(Map<String, Double> obs, double d, double h) {
        if (!useGeom) {
            return 0.0;
        }
        Component v0 = comps.get("V0");
        Double value = obs.get("V0");
        if (v0 == null || value == null || value <= 0) {
            return 0.0;
        }
        double p = predictLn(v0, d, h, 0);
        return Double.isNaN(p) ? 0.0 : Math.log(value) - p;
    }

    /** 返回 {加权残差平方和, 参与分量数}。 */
    private double[] cost(double d, double h, Map<String, Double> obs) {
        double u = uOf(obs, d, h);
        double tot = 0;
        int cnt = 0;
        for (Component comp : comps.values()) {
            Double v = obs.get(comp.name);
            if (v == null || v <= 0) {
                continue;
            }
            if (useGeom && "V0".equals(comp.name)) {
                continue;   //V0 的残差已被几何因子吸收
            }
            double p = predictLn(comp, d, h, comp.useGeom ? u : 0.0);
            if (Double.isNaN(p)) {
                continue;
            }
            double w = weighted ? getSigma(comp.name) : 1.0;
            double r = (Math.log(v) - p) / w;
            tot += r * r;
            cnt++;
        }
        return new double[]{tot, cnt};
    }

    /** 逐分量对数残差 ln 实测 − ln 模型。 */
    private Map<String, Double> residuals(double d, double h, Map<String, Double> obs) {
        Map<String, Double> out = new LinkedHashMap<>();
        double u = uOf(obs, d, h);
        for (Component comp : comps.values()) {
            Double v = obs.get(comp.name);
            if (v == null || v <= 0) {
                continue;
            }
            if (useGeom && "V0".equals(comp.name)) {
                continue;
            }
            double p = predictLn(comp, d, h, comp.useGeom ? u : 0.0);
            if (Double.isNaN(p)) {
                continue;
            }
            out.put(comp.name, Math.log(v) - p);
        }
        return out;
    }

    /** 对给定直径解最优保护层厚度，返回 {h, 加权残差平方和}。 */
    private double[] solveH(double d, Map<String, Double> obs) {
        double step = (H_MAX - H_MIN) / (H_GRID - 1);
        double best = Double.MAX_VALUE;
        int bi = 0;
        for (int i = 0; i < H_GRID; i++) {
            double h = H_MIN + step * i;
            double c = cost(d, h, obs)[0];
            if (c < best) {
                best = c;
                bi = i;
            }
        }
        double lo = H_MIN + step * Math.max(bi - 1, 0);
        double hi = H_MIN + step * Math.min(bi + 1, H_GRID - 1);
        // 黄金分割细化（等价于 scipy.optimize.minimize_scalar 的 bounded）
        double a = lo, b = hi;
        double c1 = b - GOLDEN * (b - a);
        double c2 = a + GOLDEN * (b - a);
        double f1 = cost(d, c1, obs)[0];
        double f2 = cost(d, c2, obs)[0];
        for (int it = 0; it < 100 && (b - a) > 1e-7; it++) {
            if (f1 < f2) {
                b = c2;
                c2 = c1;
                f2 = f1;
                c1 = b - GOLDEN * (b - a);
                f1 = cost(d, c1, obs)[0];
            } else {
                a = c1;
                c1 = c2;
                f1 = f2;
                c2 = a + GOLDEN * (b - a);
                f2 = cost(d, c2, obs)[0];
            }
        }
        double h = (a + b) / 2;
        return new double[]{h, cost(d, h, obs)[0]};
    }

    /**
     * 由观测分量反演（直径, 保护层）。缺失分量自动跳过。
     *
     * @param obs 分量名 -> 读数（几何均值）
     */
    public Result invert(Map<String, Double> obs) {
        Result result = new Result();
        List<Row> rows = new ArrayList<>();
        for (double dv : levels) {
            double[] solved = solveH(dv, obs);
            int n = Math.max((int) cost(dv, solved[0], obs)[1], 1);
            Map<String, Double> rl = residuals(dv, solved[0], obs);
            double ss = 0;
            for (double v : rl.values()) {
                ss += v * v;
            }
            Row row = new Row();
            row.d = dv;
            row.h = solved[0];
            row.rms = Math.sqrt(solved[1] / n);
            row.rmsLog = Math.sqrt(ss / Math.max(rl.size(), 1));
            row.n = n;
            rows.add(row);
        }
        rows.sort((a, b) -> Double.compare(a.rms, b.rms));
        result.table.addAll(rows);
        if (rows.isEmpty()) {
            return result;
        }
        Row best = rows.get(0);
        result.d = best.d;
        result.h = best.h;
        result.rms = best.rms;
        result.rmsLog = best.rmsLog;
        result.nComp = best.n;
        result.hAtBound = best.h <= H_MIN + 1e-3 || best.h >= H_MAX - 1e-3;
        if (rows.size() > 1) {
            result.secondD = rows.get(1).d;
            result.secondRms = rows.get(1).rms;
            result.gap = best.rms > 0 ? rows.get(1).rms / best.rms : Double.POSITIVE_INFINITY;
        } else {
            result.secondD = Double.NaN;
            result.secondRms = Double.NaN;
            result.gap = Double.POSITIVE_INFINITY;
        }
        result.u = uOf(obs, best.d, best.h);
        result.resLog.putAll(residuals(best.d, best.h, obs));
        for (Map.Entry<String, Double> entry : result.resLog.entrySet()) {
            double r = entry.getValue();
            result.res.put(entry.getKey(), Math.exp(r) - 1.0);
            Double v = obs.get(entry.getKey());
            if (v != null) {
                result.pred.put(entry.getKey(), Math.exp(Math.log(v) - r));
            }
        }
        return result;
    }

    /** 判别是否模糊（置信比低于阈值）。 */
    public boolean isAmbiguous(Result result) {
        return result.gap < ambigRatio;
    }
}
