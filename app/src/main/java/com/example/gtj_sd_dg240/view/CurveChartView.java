package com.example.gtj_sd_dg240.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.blankj.utilcode.util.SizeUtils;
import com.example.gtj_sd_dg240.utils.ScanPointFinder;

import java.util.ArrayList;
import java.util.List;

/**
 * 扫描曲线交互视图：显示一条路径的信号曲线、检测到的峰谷与 30 个测点中的本路径测点，
 * 支持点选测点并沿曲线拖动微调。
 * <p>
 * 横轴为采样点序号（与参考工程 find_points.py 的行号口径一致），纵轴为信号读数。
 */
public class CurveChartView extends View {

    /** 曲线上的一个可交互标记。 */
    public static class Mark {
        public String label;
        public int index;
        public double value;
        public boolean valley;      //true=波谷，false=波峰
        public boolean review;      //自动寻点存疑
        public boolean manual;      //已人工微调
        public boolean candidate;   //未采用的候选峰（不可拖动）
    }

    public interface OnChartListener {
        /** 选中了一个测点，position 为 marks 下标。 */
        void onMarkSelected(int position);

        /** 拖动微调测点；finished 表示手指抬起。 */
        void onMarkMoved(int position, int newIndex, double newValue, boolean finished);

        /** 点击空白处，index<0 表示取消十字线。 */
        void onCrosshair(int index);
    }

    private static final int COLOR_CURVE = 0xFF1F77B4;
    private static final int COLOR_GRID = 0xFFE6E6E6;
    private static final int COLOR_AXIS = 0xFF666666;
    private static final int COLOR_PEAK_HOLLOW = 0xFF888888;
    private static final int COLOR_VALLEY_HOLLOW = 0xFFBBBBBB;
    private static final int COLOR_VALLEY = 0xFFD62728;
    private static final int COLOR_PEAK = 0xFF2CA02C;
    private static final int COLOR_CANDIDATE = 0xFFFF7F0E;
    private static final int COLOR_SELECT = 0xFF006F5F;
    private static final int COLOR_REVIEW_BG = 0xFFFFF3CD;
    private static final int COLOR_CROSSHAIR = 0xFF999999;

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hollowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curvePath = new Path();
    private final RectF rect = new RectF();

    private double[] y = new double[0];
    private int[] x = new int[0];
    private int[] peakIdx = new int[0];
    private int[] valleyIdx = new int[0];
    private final List<Mark> marks = new ArrayList<>();
    private int selected = -1;
    private int crosshair = -1;
    private boolean dragging;
    private String emptyText = "尚未采集数据";
    private OnChartListener listener;

    private float padLeft, padRight, padTop, padBottom;
    private float plotLeft, plotTop, plotRight, plotBottom;
    private double yMin, yMax;

    public CurveChartView(Context context) {
        super(context);
        init();
    }

    public CurveChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public CurveChartView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        padLeft = SizeUtils.dp2px(46);
        padRight = SizeUtils.dp2px(14);
        padTop = SizeUtils.dp2px(18);
        padBottom = SizeUtils.dp2px(24);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(SizeUtils.dp2px(1f));
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1);
        gridPaint.setColor(COLOR_GRID);
        textPaint.setTextSize(SizeUtils.dp2px(10));
        textPaint.setColor(COLOR_AXIS);
        fillPaint.setStyle(Paint.Style.FILL);
        hollowPaint.setStyle(Paint.Style.STROKE);
        hollowPaint.setStrokeWidth(SizeUtils.dp2px(1));
        setBackgroundColor(Color.WHITE);
    }

    public void setOnChartListener(OnChartListener listener) {
        this.listener = listener;
    }

    public void setEmptyText(String emptyText) {
        this.emptyText = emptyText;
    }

    /** 设置曲线数据；x 为滑动的距离（仅用于十字线读数），y 为信号。 */
    public void setCurve(double[] y, int[] x) {
        this.y = y == null ? new double[0] : y;
        this.x = x == null ? new int[0] : x;
        this.crosshair = -1;
        updateRange();
        invalidate();
    }

    /** 设置检测到的峰谷（空心标记，仅作参考）。 */
    public void setStructure(int[] peaks, int[] valleys) {
        this.peakIdx = peaks == null ? new int[0] : peaks;
        this.valleyIdx = valleys == null ? new int[0] : valleys;
        invalidate();
    }

    public void setMarks(List<Mark> newMarks, int selectedPosition) {
        marks.clear();
        if (newMarks != null) {
            marks.addAll(newMarks);
        }
        this.selected = selectedPosition >= 0 && selectedPosition < marks.size() ? selectedPosition : -1;
        invalidate();
    }

    public int getSelected() {
        return selected;
    }

    public void setSelected(int position) {
        this.selected = position >= 0 && position < marks.size() ? position : -1;
        invalidate();
    }

    public List<Mark> getMarks() {
        return marks;
    }

    private void updateRange() {
        if (y.length == 0) {
            yMin = 0;
            yMax = 1;
            return;
        }
        double min = y[0], max = y[0];
        for (double v : y) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        double margin = (max - min) * 0.2;
        if (margin <= 0) {
            margin = Math.max(Math.abs(max) * 0.05, 1);
        }
        //纵轴从 0 起（不出现负数刻度）；仅当数据本身含负值时才向下留白
        yMin = min < 0 ? min - margin : 0;
        yMax = max + margin;
        if (yMax <= yMin) {
            yMax = yMin + 1;
        }
    }

    private float xOf(int index) {
        int n = y.length;
        if (n <= 1) {
            return plotLeft;
        }
        return plotLeft + (float) index / (n - 1) * (plotRight - plotLeft);
    }

    private float yOf(double value) {
        if (yMax - yMin <= 0) {
            return plotBottom;
        }
        return (float) (plotBottom - (value - yMin) / (yMax - yMin) * (plotBottom - plotTop));
    }

    private int indexOf(float px) {
        int n = y.length;
        if (n <= 1) {
            return 0;
        }
        float ratio = (px - plotLeft) / (plotRight - plotLeft);
        int idx = Math.round(ratio * (n - 1));
        return Math.max(0, Math.min(n - 1, idx));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        plotLeft = padLeft;
        plotTop = padTop;
        plotRight = w - padRight;
        plotBottom = h - padBottom;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (plotRight <= plotLeft || plotBottom <= plotTop) {
            return;
        }
        drawGrid(canvas);
        if (y.length == 0) {
            drawEmpty(canvas);
            return;
        }
        drawCurve(canvas);
        drawStructure(canvas);
        drawCrosshair(canvas);
        drawMarks(canvas);
    }

    private void drawGrid(Canvas canvas) {
        int lines = 5;
        for (int i = 0; i <= lines; i++) {
            float py = plotBottom - (plotBottom - plotTop) * i / lines;
            canvas.drawLine(plotLeft, py, plotRight, py, gridPaint);
            double value = yMin + (yMax - yMin) * i / lines;
            String text = String.format("%.0f", value);
            canvas.drawText(text, plotLeft - SizeUtils.dp2px(4) - textPaint.measureText(text), py + 4, textPaint);
        }
        int n = y.length;
        if (n > 1) {
            int ticks = Math.min(8, n - 1);
            for (int i = 0; i <= ticks; i++) {
                int idx = Math.round((n - 1) * i / (float) ticks);
                float px = xOf(idx);
                canvas.drawLine(px, plotTop, px, plotBottom, gridPaint);
                String text = String.valueOf(idx + 1);
                canvas.drawText(text, px - textPaint.measureText(text) / 2, plotBottom + SizeUtils.dp2px(14), textPaint);
            }
        }
    }

    private void drawEmpty(Canvas canvas) {
        textPaint.setTextSize(SizeUtils.dp2px(14));
        float w = textPaint.measureText(emptyText);
        canvas.drawText(emptyText, (plotLeft + plotRight) / 2 - w / 2, (plotTop + plotBottom) / 2, textPaint);
        textPaint.setTextSize(SizeUtils.dp2px(10));
    }

    private void drawCurve(Canvas canvas) {
        curvePath.reset();
        curvePath.moveTo(xOf(0), yOf(y[0]));
        for (int i = 1; i < y.length; i++) {
            curvePath.lineTo(xOf(i), yOf(y[i]));
        }
        linePaint.setColor(COLOR_CURVE);
        canvas.drawPath(curvePath, linePaint);
    }

    private void drawStructure(Canvas canvas) {
        float size = SizeUtils.dp2px(4);
        hollowPaint.setColor(COLOR_PEAK_HOLLOW);
        for (int p : peakIdx) {
            if (p < 0 || p >= y.length) {
                continue;
            }
            float px = xOf(p), py = yOf(y[p]);
            Path path = new Path();
            path.moveTo(px, py - size);
            path.lineTo(px - size, py + size);
            path.lineTo(px + size, py + size);
            path.close();
            canvas.drawPath(path, hollowPaint);
        }
        hollowPaint.setColor(COLOR_VALLEY_HOLLOW);
        for (int v : valleyIdx) {
            if (v < 0 || v >= y.length) {
                continue;
            }
            canvas.drawCircle(xOf(v), yOf(y[v]), size, hollowPaint);
        }
    }

    private void drawCrosshair(Canvas canvas) {
        if (crosshair < 0 || crosshair >= y.length) {
            return;
        }
        float px = xOf(crosshair);
        linePaint.setColor(COLOR_CROSSHAIR);
        linePaint.setPathEffect(new DashPathEffect(new float[]{SizeUtils.dp2px(4), SizeUtils.dp2px(3)}, 0));
        canvas.drawLine(px, plotTop, px, plotBottom, linePaint);
        linePaint.setPathEffect(null);
        fillPaint.setColor(COLOR_CROSSHAIR);
        canvas.drawCircle(px, yOf(y[crosshair]), SizeUtils.dp2px(3), fillPaint);
    }

    @SuppressLint("DrawAllocation")
    private void drawMarks(Canvas canvas) {
        float radius = SizeUtils.dp2px(4);
        textPaint.setTextSize(SizeUtils.dp2px(10));
        for (int i = 0; i < marks.size(); i++) {
            Mark mark = marks.get(i);
            if (mark.index < 0 || mark.index >= y.length) {
                continue;
            }
            float px = xOf(mark.index);
            float py = yOf(y[mark.index]);
            int color = mark.valley ? COLOR_VALLEY : COLOR_PEAK;
            if (mark.candidate) {
                hollowPaint.setColor(COLOR_CANDIDATE);
                float s = SizeUtils.dp2px(5);
                canvas.drawRect(px - s, py - s, px + s, py + s, hollowPaint);
            } else {
                fillPaint.setColor(color);
                canvas.drawCircle(px, py, radius, fillPaint);
                if (mark.review) {
                    hollowPaint.setColor(color);
                    canvas.drawCircle(px, py, radius + SizeUtils.dp2px(3), hollowPaint);
                }
                if (i == selected) {
                    hollowPaint.setColor(COLOR_SELECT);
                    hollowPaint.setStrokeWidth(SizeUtils.dp2px(2));
                    canvas.drawCircle(px, py, radius + SizeUtils.dp2px(5), hollowPaint);
                    hollowPaint.setStrokeWidth(SizeUtils.dp2px(1));
                }
            }
            //标签：波峰标在点上方，波谷标在点下方，相邻标签错开避免重叠
            String label = mark.label + "=" + String.format("%.0f", mark.value) + (mark.manual ? "*" : "")
                    + (mark.review && !mark.candidate ? "?" : "");
            float textWidth = textPaint.measureText(label);
            float offset = (mark.valley ? 1 : -1) * (SizeUtils.dp2px(14) + (i % 2) * SizeUtils.dp2px(13));
            float ty = py + offset;
            rect.set(px - textWidth / 2 - 3, ty - SizeUtils.dp2px(10), px + textWidth / 2 + 3, ty + 3);
            fillPaint.setColor(mark.review && !mark.candidate ? COLOR_REVIEW_BG : Color.WHITE);
            canvas.drawRoundRect(rect, 3, 3, fillPaint);
            hollowPaint.setColor(mark.candidate ? COLOR_CANDIDATE : color);
            canvas.drawRoundRect(rect, 3, 3, hollowPaint);
            textPaint.setColor(mark.candidate ? COLOR_CANDIDATE : color);
            canvas.drawText(label, px - textWidth / 2, ty, textPaint);
        }
        textPaint.setColor(COLOR_AXIS);
    }

    private int findMarkNear(float tx, float ty) {
        float slop = SizeUtils.dp2px(26);
        int best = -1;
        float bestDist = slop * slop;
        for (int i = 0; i < marks.size(); i++) {
            Mark mark = marks.get(i);
            if (mark.candidate || mark.index < 0 || mark.index >= y.length) {
                continue;
            }
            float dx = xOf(mark.index) - tx;
            float dy = yOf(y[mark.index]) - ty;
            float dist = dx * dx + dy * dy;
            if (dist <= bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (y.length == 0) {
            return super.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                int pos = findMarkNear(event.getX(), event.getY());
                if (pos >= 0) {
                    selected = pos;
                    dragging = true;
                    crosshair = -1;
                    if (listener != null) {
                        listener.onMarkSelected(pos);
                    }
                } else {
                    dragging = false;
                    crosshair = indexOf(event.getX());
                    if (listener != null) {
                        listener.onCrosshair(crosshair);
                    }
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging && selected >= 0 && selected < marks.size()) {
                    Mark mark = marks.get(selected);
                    int idx = indexOf(event.getX());
                    if (idx != mark.index) {
                        mark.index = idx;
                        mark.value = ScanPointFinder.avg3(y, idx);
                        mark.manual = true;
                        if (listener != null) {
                            listener.onMarkMoved(selected, idx, mark.value, false);
                        }
                        invalidate();
                    }
                } else if (crosshair >= 0) {
                    int idx = indexOf(event.getX());
                    if (idx != crosshair) {
                        crosshair = idx;
                        if (listener != null) {
                            listener.onCrosshair(crosshair);
                        }
                        invalidate();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                if (dragging && selected >= 0 && selected < marks.size()) {
                    dragging = false;
                    Mark mark = marks.get(selected);
                    if (listener != null) {
                        listener.onMarkMoved(selected, mark.index, mark.value, true);
                    }
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    /** 十字线处的读数说明。 */
    public String getCrosshairText() {
        if (crosshair < 0 || crosshair >= y.length) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("序号 ").append(crosshair + 1).append("，信号 ").append(String.format("%.0f", y[crosshair]));
        if (crosshair < x.length) {
            sb.append("，距离 ").append(x[crosshair]);
        }
        return sb.toString();
    }
}
