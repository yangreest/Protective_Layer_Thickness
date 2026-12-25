package com.example.gtj_sd_dg240.view;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ListView;
import android.widget.TextView;

import com.example.gtj_sd_dg240.R;
import com.example.gtj_sd_dg240.model.ProtectRecordBean;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 已保存记录列表弹窗（保护层厚度预测），风格与其他弹窗保持一致。
 * <p>
 * 每条记录展示名称、保存时间、路径条数与结果摘要，支持：
 * <ul>
 *   <li>勾选若干条后点「导出所选」一次性导出（可「全选」）；</li>
 *   <li>「加载」：先关闭本弹窗再回调；</li>
 *   <li>「删除」：由调用方二次确认后执行。</li>
 * </ul>
 * 列表数据变化（如删除后）通过 {@link #setData(List)} 刷新，已不存在的勾选项会被自动清理。
 */
public class RecordListDialog extends Dialog {

    public interface OnRecordListener {
        void onLoad(ProtectRecordBean bean);

        void onDelete(ProtectRecordBean bean);

        /** 导出勾选的记录（按列表顺序）。 */
        void onExport(List<ProtectRecordBean> records);
    }

    private final List<ProtectRecordBean> data = new ArrayList<>();
    /** 已勾选记录的文件名。 */
    private final Set<String> selected = new LinkedHashSet<>();
    private OnRecordListener recordListener;
    private RecordAdapter adapter;
    private ListView listView;
    private TextView tvEmpty;
    private CheckBox cbSelectAll;
    private Button btnExport;
    private final CompoundButton.OnCheckedChangeListener selectAllListener = (buttonView, checked) -> {
        selected.clear();
        if (checked) {
            for (ProtectRecordBean bean : data) {
                selected.add(keyOf(bean));
            }
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        refreshSelectionView();
    };

    public RecordListDialog(Context context) {
        super(context, R.style.StyleAlertDialog);
        setCancelable(true);
        setCanceledOnTouchOutside(true);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.view_dialog_record_list);
        listView = findViewById(R.id.dialog_list);
        tvEmpty = findViewById(R.id.dialog_empty);
        cbSelectAll = findViewById(R.id.cb_select_all);
        btnExport = findViewById(R.id.btn_dialog_export);
        Button btnClose = findViewById(R.id.btn_dialog_close);
        btnClose.setOnClickListener(v -> dismiss());
        cbSelectAll.setOnCheckedChangeListener(selectAllListener);
        btnExport.setOnClickListener(v -> {
            List<ProtectRecordBean> records = getSelected();
            if (records.isEmpty()) {
                return;
            }
            if (recordListener != null) {
                recordListener.onExport(records);
            }
        });
        adapter = new RecordAdapter();
        listView.setAdapter(adapter);
        refreshEmpty();
        refreshSelectionView();
    }

    /** 设置（或刷新）列表数据，按保存时间倒序传入。 */
    public RecordListDialog setData(List<ProtectRecordBean> records) {
        data.clear();
        if (records != null) {
            data.addAll(records);
        }
        //清理已不存在的勾选项
        Set<String> alive = new LinkedHashSet<>();
        for (ProtectRecordBean bean : data) {
            alive.add(keyOf(bean));
        }
        selected.retainAll(alive);
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        refreshEmpty();
        refreshSelectionView();
        return this;
    }

    public RecordListDialog setOnRecordListener(OnRecordListener listener) {
        this.recordListener = listener;
        return this;
    }

    /** 当前勾选的记录（按列表顺序）。 */
    public List<ProtectRecordBean> getSelected() {
        List<ProtectRecordBean> records = new ArrayList<>();
        for (ProtectRecordBean bean : data) {
            if (selected.contains(keyOf(bean))) {
                records.add(bean);
            }
        }
        return records;
    }

    /** 清空勾选状态（导出完成后调用）。 */
    public RecordListDialog clearSelection() {
        selected.clear();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        refreshSelectionView();
        return this;
    }

    private void refreshEmpty() {
        if (tvEmpty != null) {
            tvEmpty.setVisibility(data.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void refreshSelectionView() {
        if (btnExport == null || cbSelectAll == null) {
            return;
        }
        int count = selected.size();
        boolean canExport = count > 0;
        btnExport.setEnabled(canExport);
        btnExport.setBackgroundResource(canExport
                ? R.drawable.bg_button_btn_green : R.drawable.bg_button_gray);
        btnExport.setText(canExport ? "导出所选（" + count + "）" : "导出所选");
        //「全选」状态跟随列表，切换时避免触发自身的监听
        cbSelectAll.setOnCheckedChangeListener(null);
        cbSelectAll.setChecked(!data.isEmpty() && count == data.size());
        cbSelectAll.setEnabled(!data.isEmpty());
        cbSelectAll.setOnCheckedChangeListener(selectAllListener);
    }

    private static String keyOf(ProtectRecordBean bean) {
        return TextUtils.isEmpty(bean.fileName) ? bean.name : bean.fileName;
    }

    private class RecordAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public ProtectRecordBean getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_protect_record, parent, false);
                holder = new ViewHolder(convertView);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }
            ProtectRecordBean bean = data.get(position);
            String key = keyOf(bean);
            holder.tvName.setText(bean.name);
            holder.tvInfo.setText(bean.saveTime + "　" + bean.pathCount() + " 条路径");
            holder.tvSummary.setText(bean.getSummary());
            //先解绑再设置状态，避免复用视图时误触发勾选回调
            holder.cbSelect.setOnCheckedChangeListener(null);
            holder.cbSelect.setChecked(selected.contains(key));
            holder.cbSelect.setOnCheckedChangeListener((buttonView, checked) -> {
                if (checked) {
                    selected.add(key);
                } else {
                    selected.remove(key);
                }
                refreshSelectionView();
            });
            holder.btnLoad.setOnClickListener(v -> {
                dismiss();
                if (recordListener != null) {
                    recordListener.onLoad(bean);
                }
            });
            holder.btnDelete.setOnClickListener(v -> {
                if (recordListener != null) {
                    recordListener.onDelete(bean);
                }
            });
            return convertView;
        }
    }

    private static class ViewHolder {
        final CheckBox cbSelect;
        final TextView tvName;
        final TextView tvInfo;
        final TextView tvSummary;
        final Button btnLoad;
        final Button btnDelete;

        ViewHolder(View view) {
            cbSelect = view.findViewById(R.id.cb_record_select);
            tvName = view.findViewById(R.id.tv_record_name);
            tvInfo = view.findViewById(R.id.tv_record_info);
            tvSummary = view.findViewById(R.id.tv_record_summary);
            btnLoad = view.findViewById(R.id.btn_record_load);
            btnDelete = view.findViewById(R.id.btn_record_delete);
        }
    }
}
