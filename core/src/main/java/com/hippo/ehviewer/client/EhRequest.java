package com.hippo.ehviewer.client;

public class EhRequest {

    private int mMethod;
    private Object[] mArgs;
    private EhClient.Callback mCallback;
    private EhConfig mEhConfig;

    EhClient.Task task;

    private boolean mCancel = false;

    public EhRequest setMethod(int method) {
        mMethod = method;
        return this;
    }

    public EhRequest setArgs(Object... args) {
        mArgs = args;
        return this;
    }

    public EhRequest setCallback(EhClient.Callback callback) {
        mCallback = callback;
        return this;
    }

    public EhRequest setEhConfig(EhConfig ehConfig) {
        mEhConfig = ehConfig;
        return this;
    }

    public int getMethod() {
        return mMethod;
    }

    public Object[] getArgs() {
        return mArgs;
    }

    public EhClient.Callback getCallback() {
        return mCallback;
    }

    public EhConfig getEhConfig() {
        return mEhConfig != null ? mEhConfig : new EhConfig();
    }

    public void cancel() {
        if (!mCancel) {
            mCancel = true;
            if (task != null) {
                task.stop();
                task = null;
            }
        }
    }

    public boolean isCancelled() {
        return mCancel;
    }
}
