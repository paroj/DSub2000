package github.paroj.dsub2000.service;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;
import android.view.KeyEvent;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaButtonReceiver;

import github.paroj.dsub2000.util.SimpleServiceBinder;

/** A real button press may still find an empty or unrestorable queue. */
@OptIn(markerClass = UnstableApi.class)
public final class PlaybackCommandReceiver extends MediaButtonReceiver {
	@Override
	protected boolean shouldStartForegroundService(Context context, Intent intent) {
		// Media3 has already filtered repeats, key-up and Bluetooth connection broadcasts.
		// Queue one command behind restoration. The legacy handler acts on key-up.
		KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
		Intent command = new Intent(context, DownloadService.class)
				.setAction(KeyEvent.keyCodeToString(key.getKeyCode()))
				.putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.changeAction(key, KeyEvent.ACTION_UP));
		DownloadService.startService(context, command);
		return false;
	}

	static void bindForCommand(Context context, Intent intent) {
		// Background receivers may be forbidden to start even a plain service.
		// Keep a binding through restoration and command delivery, leaving promotion to Media3.
		Context app = context.getApplicationContext();
		ServiceConnection connection = new ServiceConnection() {
			@Override
			public void onServiceConnected(ComponentName name, IBinder binder) {
				DownloadService service = (DownloadService) ((SimpleServiceBinder<?>) binder).getService();
				service.runBoundCommand(intent, () -> app.unbindService(this));
			}

			@Override
			public void onServiceDisconnected(ComponentName name) {}
		};
		if (!app.bindService(new Intent(app, DownloadService.class), connection, Context.BIND_AUTO_CREATE)) {
			Log.w("PlaybackCommandReceiver", "Unable to deliver playback command");
		}
	}
}
