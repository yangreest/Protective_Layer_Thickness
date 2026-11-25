package com.example.gtj_sd_dg240.utils;

import com.example.gtj_sd_dg240.model.Number;
import com.example.gtj_sd_dg240.stacon.StaCon_11_4;

import java.util.List;

public class CalculatedThicknessUtils_11_4 {

    public static double[] getThickness_11_4_30(String strInterval, List<Number> numberList) {
        //查表
        return switch (strInterval) {
            case "40" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_30_40_min, StaCon_11_4.signalList_11_4_30_40_max, numberList);
            case "50" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_30_50_min, StaCon_11_4.signalList_11_4_30_50_max, numberList);
            case "60" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_30_60_min, StaCon_11_4.signalList_11_4_30_60_max, numberList);
            case "120" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_30_120_min, StaCon_11_4.signalList_11_4_30_120_max, numberList);
            default ->  // 70
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_30_70_min, StaCon_11_4.signalList_11_4_30_70_max, numberList);
        };
    }

    public static double[] getThickness_11_4_40(String strInterval, List<Number> numberList) {
        //查表
        return switch (strInterval) {
            case "40" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_40_40_min, StaCon_11_4.signalList_11_4_40_40_max, numberList);
            case "50" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_40_50_min, StaCon_11_4.signalList_11_4_40_50_max, numberList);
            case "60" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_40_60_min, StaCon_11_4.signalList_11_4_40_60_max, numberList);
            case "120" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_40_120_min, StaCon_11_4.signalList_11_4_40_120_max, numberList);
            default ->  // 70
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_40_70_min, StaCon_11_4.signalList_11_4_40_70_max, numberList);
        };
    }

    public static double[] getThickness_11_4_50(String strInterval, List<Number> numberList) {
        //查表
        return switch (strInterval) {
            case "40" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_50_40_min, StaCon_11_4.signalList_11_4_50_40_max, numberList);
            case "50" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_50_50_min, StaCon_11_4.signalList_11_4_50_50_max, numberList);
            case "60" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_50_60_min, StaCon_11_4.signalList_11_4_50_60_max, numberList);
            case "120" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_50_120_min, StaCon_11_4.signalList_11_4_50_120_max, numberList);
            default ->  // 70
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_50_70_min, StaCon_11_4.signalList_11_4_50_70_max, numberList);
        };
    }

    public static double[] getThickness_11_4_60(String strInterval, List<Number> numberList) {
        //查表
        return switch (strInterval) {
            case "40" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_60_40_min, StaCon_11_4.signalList_11_4_60_40_max, numberList);
            case "50" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_60_50_min, StaCon_11_4.signalList_11_4_60_50_max, numberList);
            case "60" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_60_60_min, StaCon_11_4.signalList_11_4_60_60_max, numberList);
            case "120" ->
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_60_120_min, StaCon_11_4.signalList_11_4_60_120_max, numberList);
            default ->  // 70
                    CalculatedThicknessUtils.getThickness(StaCon_11_4.signalList_11_4_60_70_min, StaCon_11_4.signalList_11_4_60_70_max, numberList);
        };
    }
}
