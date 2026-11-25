package com.example.gtj_sd_dg240.activity.start;

import androidx.viewbinding.ViewBinding;

public abstract class BaseNoConnectActivity<T extends ViewBinding> extends BaseActivity<T> {

    @Override
    protected int getActivityFlags() {
        // 隐藏虚拟按键，但不自动重连
        return FLAG_HIDE_NAVIGATION;
    }
}
