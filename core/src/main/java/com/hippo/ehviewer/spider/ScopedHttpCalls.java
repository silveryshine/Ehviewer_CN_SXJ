package com.hippo.ehviewer.spider;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.OkHttpClient;

/** Track one reader or download attempt through response-body close, including calls in EhEngine. */
public final class ScopedHttpCalls extends EventListener implements AutoCloseable {
    private final OkHttpClient client;
    private final Set<Call> active = new HashSet<>();
    private boolean closed;

    public ScopedHttpCalls(OkHttpClient base) {
        client = base.newBuilder().eventListener(this).build();
    }

    public OkHttpClient getClient() {
        return client;
    }

    @Override
    public void callStart(Call call) {
        synchronized (this) {
            if (!closed) {
                active.add(call);
                return;
            }
        }
        call.cancel();
    }

    @Override
    public synchronized void callEnd(Call call) {
        active.remove(call);
    }

    @Override
    public void callFailed(Call call, IOException error) {
        callEnd(call);
    }

    @Override
    public void close() {
        Call[] calls;
        synchronized (this) {
            if (closed) return;
            closed = true;
            calls = active.toArray(new Call[0]);
            active.clear();
        }
        for (Call call : calls) call.cancel();
    }
}
