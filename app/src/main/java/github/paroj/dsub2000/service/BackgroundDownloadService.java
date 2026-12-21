package github.paroj.dsub2000.service;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import github.paroj.dsub2000.util.Notifications;
import github.paroj.dsub2000.util.SimpleServiceBinder;

/** Keeps the existing queue and downloader alive independently of Media3 playback. */
public final class BackgroundDownloadService extends Service implements ServiceConnection {
	private static final String TAG = "BackgroundDownloads";
	private static final String EXTRA_NOTIFICATION = "notification";
	private DownloadService queue;
	private boolean bound;

	static void start(DownloadService queue, Notification notification) {
		// Carry the real initial progress even if cancellation beats onStartCommand.
		Intent start = new Intent(queue, BackgroundDownloadService.class)
				.putExtra(EXTRA_NOTIFICATION, notification);
		try {
			ContextCompat.startForegroundService(queue, start);
		} catch (IllegalStateException | SecurityException denied) {
			Log.w(TAG, "Cannot start background downloads", denied);
			queue.pauseBackgroundDownloads();
		}
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		queue = DownloadService.getInstance();
		if (intent == null || DownloadService.CANCEL_DOWNLOADS.equals(intent.getAction())) {
			if (intent != null && queue != null) queue.clearBackground();
			// A binding still in flight will observe the empty queue on connection.
			if (!bound || queue == null) finishDownloads();
			return START_NOT_STICKY;
		}

		Notification initial = intent.getParcelableExtra(EXTRA_NOTIFICATION);
		if (initial == null || !promote(initial) || queue == null) {
			finishDownloads();
			return START_NOT_STICKY;
		}

		// Keep the in-process queue alive if the playback service loses its started
		// state (e.g. the user dismisses the task while playback is paused).
		bound = bindService(new Intent(this, DownloadService.class), this, BIND_AUTO_CREATE);
		if (!bound) {
			queue.pauseBackgroundDownloads();
			finishDownloads();
		}
		return START_NOT_STICKY;
	}

	@Override
	public void onServiceConnected(ComponentName name, IBinder binder) {
		if (!bound) return;
		if (((SimpleServiceBinder<?>) binder).getService() != queue || !queue.attachDownloads(this)) {
			finishDownloads();
		}
	}

	@Override
	public void onServiceDisconnected(ComponentName name) {
		finishDownloads();
	}

	void updateProgress(Notification notification) {
		NotificationManager manager = getSystemService(NotificationManager.class);
		if (manager.areNotificationsEnabled()) {
			manager.notify(Notifications.NOTIFICATION_ID_DOWNLOADING, notification);
		}
	}

	private boolean promote(Notification notification) {
		try {
			ServiceCompat.startForeground(this, Notifications.NOTIFICATION_ID_DOWNLOADING,
					notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
			return true;
		} catch (IllegalStateException | SecurityException denied) {
			Log.w(TAG, "Cannot run dataSync in the foreground", denied);
			if (queue != null) queue.pauseBackgroundDownloads();
			return false;
		}
	}

	@Override
	public void onTimeout(int startId, int fgsType) {
		// Android 15+ gives us only seconds. Keep .partial files and wait for
		// the next user interaction before requesting more dataSync time.
		stopSelf();
		if (queue != null) queue.pauseBackgroundDownloads();
		releaseQueue();
	}

	void finishDownloads() {
		stopForeground(STOP_FOREGROUND_REMOVE);
		stopSelf();
		releaseQueue();
	}

	private void releaseQueue() {
		if (bound) {
			bound = false;
			unbindService(this);
		}
		queue = null;
	}

	@Override
	public void onDestroy() {
		if (queue != null) queue.pauseBackgroundDownloads();
		releaseQueue();
		super.onDestroy();
	}

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}
}
