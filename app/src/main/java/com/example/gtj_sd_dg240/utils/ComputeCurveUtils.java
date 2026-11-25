package com.example.gtj_sd_dg240.utils;

import org.apache.commons.math3.fitting.PolynomialCurveFitter;
import org.apache.commons.math3.fitting.WeightedObservedPoints;

public class ComputeCurveUtils {

    public static int[] getCurveY(double[] coefficients, int size) {
        int[] signals = new int[size];
        for (int i = 0; i < size; i++) {
            double y = getY(coefficients, i + 1);
            signals[i] = (int) y;
            if (i == 60) {
            }
        }

        return signals;
    }

    public static double[] getDistance(String poleNorm, double R, double r, double d, int size) {
        double[] distances = new double[size];
        for (int i = 0; i < size; i++) {
            distances[i] = calculateDistance(poleNorm, R, r, d, i + 1 - 61);
        }
        for (int i = 0; i < size; i++) {
            distances[i] += (size >> 1) + 1;
        }
        return distances;
    }

    private static double calculateDistance(String poleNorm, double R, double r, double d, int x) {
        double angle = calculateAngleInDegrees(R, x);
        double C = calculateThirdSide(R - d - r, R, angle);
        double distance = calculateDistance(C, d, r);
        if (!Double.isFinite(distance)) {
            distance = 0;
        }
        if (angle < 0) {
            distance = -distance;
        }
        return distance;
    }

    public static double calculateAngleInDegrees(double R, int x) {
        //∠c
        return (x * 0.54d) / (Math.PI * R * 2) * 360;
    }

    public static double calculateThirdSide(double a, double b, double angleDegrees) {
        // 将角度转换为弧度
        double angleRadians = Math.toRadians(angleDegrees);
        // 使用余弦定理计算第三边
        double cSquared = a * a + b * b - 2 * a * b * Math.cos(angleRadians);
        // 返回平方根
        return StringUtils.getRounding(Math.sqrt(cSquared), 1);
    }

    private static double calculateDistance(double C, double d, double r) {
        double lSquared = C * C - (d + r) * (d + r);
        return Math.sqrt(lSquared);
    }

    public static double[] getCoefficient(double[] x, int[] y) {
        WeightedObservedPoints obs = new WeightedObservedPoints();
        for (int i = 0; i < x.length; i++) {
            obs.add(x[i], y[i]);
        }
        PolynomialCurveFitter fitter = PolynomialCurveFitter.create(2);
        return fitter.fit(obs.toList());
    }

    private static double getY(double[] coefficients, double x) {
        return StringUtils.getRounding(coefficients[0] + coefficients[1] * x + coefficients[2] * x * x, 1);
    }
}
