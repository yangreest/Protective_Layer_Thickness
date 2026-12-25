package com.example.gtj_sd_dg240.view;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import com.example.gtj_sd_dg240.R;

import androidx.core.content.ContextCompat;

/**
 * 带输入框的弹窗（记录命名等），风格与 {@link StyleAlertDialog} 保持一致：
 * 白底圆角卡片 + 主题色标题 + 「取消」次要按钮 / 「确定」主按钮。
 * <p>
 * 点击「确定」不会自动关闭弹窗，由调用方在 {@link OnConfirmListener#onConfirm(String)} 中校验后决定。
 */
public class StyleInputDialog extends Dialog {

    public interface OnConfirmListener {
        void onConfirm(String text);
    }

    private String titleText = "";
    private String hintText = "";
    private String defaultText = "";
    private String tipText = "";
    private OnConfirmListener confirmListener;

    private TextView tvTitle;
    private TextView tvTip;
    private EditText etInput;

    public StyleInputDialog(Context context) {
        super(context, R.style.StyleAlertDialog);
        setCancelable(false);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.view_dialog_input);
        if (getWindow() != null) {
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        initView();
    }

    private void initView() {
        tvTitle = findViewById(R.id.dialog_title);
        tvTip = findViewById(R.id.dialog_tip);
        etInput = findViewById(R.id.dialog_input);
        Button btnLeft = findViewById(R.id.btn_dialog_cancel);
        Button btnRight = findViewById(R.id.btn_dialog_submit);
        btnLeft.setBackgroundResource(R.drawable.bg_button_secondary);
        btnLeft.setTextColor(ContextCompat.getColor(getContext(), R.color.color006F5F));
        btnRight.setBackgroundResource(R.drawable.bg_button_btn_green);
        btnRight.setTextColor(ContextCompat.getColor(getContext(), R.color.colorFFF));

        tvTitle.setText(titleText);
        tvTip.setText(tipText);
        tvTip.setVisibility(TextUtils.isEmpty(tipText) ? View.GONE : View.VISIBLE);
        etInput.setHint(hintText);
        etInput.setText(defaultText);
        etInput.setSelection(etInput.getText().length());

        btnLeft.setOnClickListener(v -> dismiss());
        btnRight.setOnClickListener(v -> {
            if (confirmListener != null) {
                confirmListener.onConfirm(etInput.getText().toString().trim());
            }
        });
    }

    @Override
    public void dismiss() {
        hideKeyboard();
        super.dismiss();
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager) getContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }

    public StyleInputDialog setTitleText(String title) {
        this.titleText = title;
        return this;
    }

    public StyleInputDialog setHint(String hint) {
        this.hintText = hint;
        return this;
    }

    public StyleInputDialog setDefaultText(String text) {
        this.defaultText = text;
        return this;
    }

    /** 输入框下方的补充说明，为空则不显示。 */
    public StyleInputDialog setTip(String tip) {
        this.tipText = tip;
        return this;
    }

    public StyleInputDialog setConfirmListener(OnConfirmListener listener) {
        this.confirmListener = listener;
        return this;
    }

    /** 当前输入内容（需在弹窗显示之后调用）。 */
    public String getText() {
        return etInput == null ? "" : etInput.getText().toString().trim();
    }
}
