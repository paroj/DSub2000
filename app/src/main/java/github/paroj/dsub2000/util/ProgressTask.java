package github.paroj.dsub2000.util;

import android.content.Context;
import android.os.Looper;

/** A background task whose progress view belongs to an activity or fragment. */
abstract class ProgressTask<T> extends BackgroundTask<T> {
    // Accessed only on the main thread, including when cancel() comes from a worker.
    private boolean showing;

    ProgressTask(Context context) {
        super(context);
    }

    private void onMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run();
        else getHandler().post(action);
    }

    @Override public final void execute() {
        onMain(() -> {
            if (isCancelled() || !canDeliver()) return;
            showProgress();
            showing = true;
            super.execute();
        });
    }

    @Override public final void updateProgress(String message) {
        onMain(() -> {
            if (showing && !isCancelled() && canDeliver()) showMessage(message);
        });
    }

    @Override public void cancel() {
        super.cancel();
        onMain(this::hideProgress);
    }

    @Override protected final void hideProgress() {
        if (!showing) return;
        showing = false;
        if (canDeliver()) dismissProgress();
    }

    @Override protected abstract boolean canDeliver();
    protected abstract void showProgress();
    protected abstract void showMessage(String message);
    protected abstract void dismissProgress();
}
