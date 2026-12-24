package github.paroj.dsub2000.util;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import github.paroj.dsub2000.R;

public abstract class LoadingTask<T> extends ProgressTask<T> {
    private final boolean cancellable;
    private AlertDialog loading;
    private TextView loadingMessage;

    public LoadingTask(Activity activity) {
        this(activity, true);
    }

    public LoadingTask(Activity activity, boolean cancellable) {
        super(activity);
        this.cancellable = cancellable;
    }

    @Override protected boolean canDeliver() {
        Activity activity = getActivity();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    @Override protected void showProgress() {
        Activity activity = getActivity();
        View view = activity.getLayoutInflater().inflate(R.layout.dialog_loading, null);
        loadingMessage = view.findViewById(R.id.loading_message);
        loading = new MaterialAlertDialogBuilder(activity)
                .setView(view)
                .setCancelable(cancellable)
                .setOnCancelListener(dialog -> cancel())
                .show();
    }

    @Override protected void dismissProgress() {
        if (loading.isShowing()) loading.dismiss();
    }

    @Override protected void showMessage(String message) {
        loadingMessage.setText(message);
    }
}
