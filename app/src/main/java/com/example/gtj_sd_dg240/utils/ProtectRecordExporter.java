package com.example.gtj_sd_dg240.utils;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;

import com.example.gtj_sd_dg240.model.ProtectRecordBean;
import com.orhanobut.logger.Logger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 把已保存的保护层记录导出到公共「下载」目录，方便用任意文件管理器查看与拷贝。
 * <p>
 * 导出位置：{@code 下载/保护层记录/<记录名>.json}。
 * Android 10 及以上走 MediaStore（无需任何权限），Android 9 及以下直接写公共目录（需存储权限）。
 * 同名文件会被覆盖，不会生成「xxx (1).json」这类副本。
 */
public class ProtectRecordExporter {

    /** 导出目录名（位于公共「下载」目录下）。 */
    public static final String EXPORT_FOLDER = "保护层记录";
    private static final String MIME_JSON = "application/json";
    private static final int BUFFER_SIZE = 8192;

    /**
     * 导出单条记录。
     *
     * @return 导出位置说明（用于提示），失败返回 null
     */
    public static String export(Context context, ProtectRecordBean bean) {
        if (context == null || bean == null || TextUtils.isEmpty(bean.fileName)) {
            return null;
        }
        File source = new File(ProtectRecordStore.dir(context), bean.fileName);
        if (!source.exists()) {
            Logger.e("导出失败，记录文件不存在：" + source.getAbsolutePath());
            return null;
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? exportByMediaStore(context, source)
                : exportByFile(context, source);
    }

    /** Android 10+：通过 MediaStore 写入公共「下载」目录，无需权限。 */
    private static String exportByMediaStore(Context context, File source) {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String relativePath = Environment.DIRECTORY_DOWNLOADS + File.separator + EXPORT_FOLDER;
        deleteExisting(resolver, collection, relativePath, source.getName());

        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, source.getName());
        values.put(MediaStore.Downloads.MIME_TYPE, MIME_JSON);
        values.put(MediaStore.Downloads.RELATIVE_PATH, relativePath);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) {
            Logger.e("导出失败，MediaStore 无法创建文件：" + source.getName());
            return null;
        }
        try (InputStream in = new FileInputStream(source);
             OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) {
                throw new IOException("openOutputStream 返回 null");
            }
            copy(in, out);
        } catch (Exception e) {
            Logger.e("导出失败：" + source.getName() + "，" + e.getMessage());
            resolver.delete(uri, null, null);
            return null;
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Downloads.IS_PENDING, 0);
        resolver.update(uri, done, null, null);
        return "下载/" + EXPORT_FOLDER + "/" + source.getName();
    }

    /** Android 9 及以下：直接写公共「下载」目录（需 WRITE_EXTERNAL_STORAGE 权限）。 */
    private static String exportByFile(Context context, File source) {
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS), EXPORT_FOLDER);
        if (!dir.exists() && !dir.mkdirs()) {
            Logger.e("导出失败，无法创建目录：" + dir.getAbsolutePath());
            return null;
        }
        File target = new File(dir, source.getName());
        try (InputStream in = new FileInputStream(source);
             OutputStream out = new FileOutputStream(target)) {
            copy(in, out);
        } catch (Exception e) {
            Logger.e("导出失败：" + source.getName() + "，" + e.getMessage());
            return null;
        }
        OtherUtils.notifySystemToScan(context, target.getAbsolutePath());
        return target.getAbsolutePath();
    }

    /** 删除「下载/保护层记录」下的同名文件，保证重复导出为覆盖。 */
    private static void deleteExisting(ContentResolver resolver, Uri collection,
                                       String relativePath, String displayName) {
        String selection = MediaStore.Downloads.RELATIVE_PATH + " LIKE ? AND "
                + MediaStore.Downloads.DISPLAY_NAME + " = ?";
        String[] args = {relativePath + File.separator + "%", displayName};
        try (Cursor cursor = resolver.query(collection, new String[]{MediaStore.Downloads._ID},
                selection, args, null)) {
            if (cursor == null) {
                return;
            }
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        MediaStore.Downloads._ID + " = ?", new String[]{String.valueOf(id)});
            }
        } catch (Exception e) {
            //删除旧文件失败不阻断导出（MediaStore 会自动另存为副本）
            Logger.e("导出前清理同名文件失败：" + displayName + "，" + e.getMessage());
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        int len;
        while ((len = in.read(buffer)) > 0) {
            out.write(buffer, 0, len);
        }
        out.flush();
    }
}
