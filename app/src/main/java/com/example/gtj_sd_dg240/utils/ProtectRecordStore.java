package com.example.gtj_sd_dg240.utils;

import android.content.Context;
import android.text.TextUtils;

import com.example.gtj_sd_dg240.model.ProtectRecordBean;
import com.google.gson.Gson;
import com.orhanobut.logger.Logger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 保护层厚度预测记录的本地存储（JSON 文件）。
 * <p>
 * 存放位置：应用外部专属目录 {@code Android/data/<包名>/files/protect_records/}，
 * 无需任何存储权限，可用文件管理器查看与拷贝；外部存储不可用时回退到应用内部目录。
 * <p>
 * 文件名由记录名称决定（非法字符替换为下划线），因此同名记录保存即覆盖。
 */
public class ProtectRecordStore {

    private static final String DIR_NAME = "protect_records";
    private static final String SUFFIX = ".json";
    /** 文件名中不允许出现的字符。 */
    private static final String ILLEGAL_CHARS = "[\\\\/:*?\"<>|\\r\\n\\t]";
    private static final int NAME_MAX_LENGTH = 40;

    private static final Gson GSON = new Gson();

    /** 记录存放目录（不存在则创建）。 */
    public static File dir(Context context) {
        File dir = context.getExternalFilesDir(DIR_NAME);
        if (dir == null) {
            dir = new File(context.getFilesDir(), DIR_NAME);
        }
        if (!dir.exists() && !dir.mkdirs()) {
            Logger.e("保护层记录目录创建失败：" + dir.getAbsolutePath());
        }
        return dir;
    }

    /** 记录名称对应的文件名（同名同文件）。 */
    public static String fileNameOf(String name) {
        String safe = name == null ? "" : name.replaceAll(ILLEGAL_CHARS, "_").trim();
        if (safe.length() > NAME_MAX_LENGTH) {
            safe = safe.substring(0, NAME_MAX_LENGTH);
        }
        if (TextUtils.isEmpty(safe)) {
            safe = "未命名记录";
        }
        return safe + SUFFIX;
    }

    /** 是否已存在同名记录。 */
    public static boolean exists(Context context, String name) {
        return new File(dir(context), fileNameOf(name)).exists();
    }

    /**
     * 保存记录（同名覆盖）。
     *
     * @return 保存成功返回写入后的记录（fileName 已回填），失败返回 null
     */
    public static ProtectRecordBean save(Context context, ProtectRecordBean bean) {
        if (bean == null || TextUtils.isEmpty(bean.name)) {
            return null;
        }
        bean.fileName = fileNameOf(bean.name);
        File target = new File(dir(context), bean.fileName);
        File temp = new File(dir(context), bean.fileName + ".tmp");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(temp), StandardCharsets.UTF_8)) {
            GSON.toJson(bean, writer);
        } catch (Exception e) {
            Logger.e("保护层记录写入失败：" + e.getMessage());
            deleteQuietly(temp);
            return null;
        }
        if (target.exists() && !target.delete()) {
            Logger.e("保护层记录覆盖失败：" + target.getAbsolutePath());
            deleteQuietly(temp);
            return null;
        }
        if (!temp.renameTo(target)) {
            Logger.e("保护层记录重命名失败：" + target.getAbsolutePath());
            deleteQuietly(temp);
            return null;
        }
        return bean;
    }

    /** 读取指定文件名的记录，失败返回 null。 */
    public static ProtectRecordBean load(Context context, String fileName) {
        if (TextUtils.isEmpty(fileName)) {
            return null;
        }
        File file = new File(dir(context), fileName);
        if (!file.exists()) {
            return null;
        }
        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            ProtectRecordBean bean = GSON.fromJson(reader, ProtectRecordBean.class);
            if (bean != null && TextUtils.isEmpty(bean.fileName)) {
                bean.fileName = fileName;
            }
            return bean;
        } catch (Exception e) {
            Logger.e("保护层记录读取失败：" + fileName + "，" + e.getMessage());
            return null;
        }
    }

    /** 全部记录，按保存时间倒序（最新在前）。 */
    public static List<ProtectRecordBean> list(Context context) {
        List<ProtectRecordBean> records = new ArrayList<>();
        File[] files = dir(context).listFiles();
        if (files == null) {
            return records;
        }
        for (File file : files) {
            String name = file.getName();
            if (!name.endsWith(SUFFIX)) {
                continue;
            }
            ProtectRecordBean bean = load(context, name);
            if (bean != null) {
                records.add(bean);
            }
        }
        records.sort((a, b) -> Long.compare(b.saveMillis, a.saveMillis));
        return records;
    }

    /** 删除指定文件名的记录。 */
    public static boolean delete(Context context, String fileName) {
        if (TextUtils.isEmpty(fileName)) {
            return false;
        }
        File file = new File(dir(context), fileName);
        return !file.exists() || file.delete();
    }

    private static void deleteQuietly(File file) {
        if (file.exists() && !file.delete()) {
            Logger.e("临时文件删除失败：" + file.getAbsolutePath());
        }
    }
}
