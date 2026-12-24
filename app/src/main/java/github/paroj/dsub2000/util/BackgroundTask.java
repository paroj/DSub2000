/*
 This file is part of Subsonic.

 Subsonic is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 Subsonic is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.

 You should have received a copy of the GNU General Public License
 along with Subsonic.  If not, see <http://www.gnu.org/licenses/>.

 Copyright 2009 (C) Sindre Mehus
 */
package github.paroj.dsub2000.util;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;

import org.xmlpull.v1.XmlPullParserException;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import javax.net.ssl.SSLException;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.view.ErrorDialog;

/**
 * @author Sindre Mehus
 */
public abstract class BackgroundTask<T> implements ProgressListener {
    private static final String TAG = BackgroundTask.class.getSimpleName();

    // Queue bursts of work without dropping tasks or creating extra workers under load.
    private static final Executor WORKERS = Executors.newFixedThreadPool(8);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private final Executor executor;
    protected final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile FutureTask<Void> task;

    public BackgroundTask(Context context) {
        this(context, WORKERS);
    }

    protected BackgroundTask(Context context, Executor executor) {
        this.context = context;
        this.executor = executor;
    }

    protected Activity getActivity() {
        return (context instanceof Activity) ? ((Activity) context) : null;
    }

	protected Context getContext() {
		return context;
	}
    protected Handler getHandler() {
        return MAIN;
    }

    public void execute() {
        FutureTask<Void> work = new FutureTask<>(() -> {
            if (isCancelled()) return;
            try {
                T result = doInBackground();
                MAIN.post(() -> finish(result, null));
            } catch (Throwable failure) {
                MAIN.post(() -> finish(null, failure));
            }
        }, null);
        task = work;
        executor.execute(work);
    }

    /** UI owners are inspected on main, never by the worker. */
    protected boolean canDeliver() { return true; }

    private void finish(T result, Throwable failure) {
        if (isCancelled() || !canDeliver()) return;
        try {
            hideProgress();
            if (failure == null) {
                done(result);
                return;
            }
        } catch (Throwable callbackFailure) {
            failure = callbackFailure;
        }
        try {
            error(failure);
        } catch (Exception e) {
            Log.w(TAG, "Failed to report task error", e);
        }
    }

    protected void hideProgress() {}

    protected abstract T doInBackground() throws Throwable;

    protected abstract void done(T result);

    protected void error(Throwable error) {
        Log.w(TAG, "Got exception: " + error, error);
		Activity activity = getActivity();
		if(activity != null) {
        	new ErrorDialog(activity, getErrorMessage(error), true);
		}
    }

    protected String getErrorMessage(Throwable error) {

        if (error instanceof IOException && !Util.isNetworkConnected(context)) {
            return context.getResources().getString(R.string.background_task_no_network);
        }

        if (error instanceof FileNotFoundException) {
            return context.getResources().getString(R.string.background_task_not_found);
        }

        if (error instanceof SSLException) {
            return context.getResources().getString(R.string.background_task_network_insecure_error);
        }

        if (error instanceof IOException) {
            return context.getResources().getString(R.string.background_task_network_error);
        }

        if (error instanceof XmlPullParserException) {
            return context.getResources().getString(R.string.background_task_parse_error);
        }

        String message = error.getMessage();
        if (message != null) {
            return message;
        }
        return error.getClass().getSimpleName();
    }

    public void cancel() {
        cancelled.set(true);
        FutureTask<Void> work = task;
        if (work != null) work.cancel(true);
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    public boolean isRunning() {
        FutureTask<Void> work = task;
        return work != null && !work.isDone();
    }

    @Override
    public abstract void updateProgress(final String message);

    @Override
    public void updateProgress(int messageId) {
        updateProgress(context.getResources().getString(messageId));
    }

	@Override
	public void updateCache(int changeCode) {

	}
}
