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

package github.paroj.dsub2000.service.sync;

import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.domain.MusicDirectory;
import github.paroj.dsub2000.domain.Playlist;
import github.paroj.dsub2000.service.DownloadFile;
import github.paroj.dsub2000.service.parser.SubsonicRESTException;
import github.paroj.dsub2000.util.FileUtil;
import github.paroj.dsub2000.util.Notifications;
import github.paroj.dsub2000.util.SyncUtil;
import github.paroj.dsub2000.util.SyncUtil.SyncSet;
import github.paroj.dsub2000.util.Util;

/**
 * Created by Scott on 8/28/13.
*/

public class PlaylistSyncAdapter extends SubsonicSyncAdapter {
	private static String TAG = PlaylistSyncAdapter.class.getSimpleName();
	// Update playlists every day to make sure they are still valid
	private static int MAX_PLAYLIST_AGE = 24;

	public PlaylistSyncAdapter(Context context, boolean autoInitialize) {
		super(context, autoInitialize);
	}
	public PlaylistSyncAdapter(Context context, boolean autoInitialize, boolean allowParallelSyncs) {
		super(context, autoInitialize, allowParallelSyncs);
	}

	@Override
	public void onExecuteSync(Context context, int instance) throws NetworkNotValidException {
		String serverName = Util.getServerName(context, instance);

		List<Playlist> remainder = null;
		try {
			// Just update playlist listings so user doesn't have to
			remainder = musicService.getPlaylists(true, context, null);
		} catch(Exception e) {
			Log.e(TAG, "Failed to refresh playlist list for " + serverName);
		}

		ArrayList<SyncSet> playlistList = SyncUtil.getSyncedPlaylists(context, instance);
		List<String> updated = new ArrayList<String>();
		String updatedId = null;
		for (SyncSet cachedPlaylist : playlistList) {
			String id = cachedPlaylist.id;
			
			// Remove playlist from remainder list
			if(remainder != null) {
				remainder.remove(new Playlist(id, ""));
			}

			try {
				MusicDirectory playlist = musicService.getPlaylist(true, id, serverName, context, null);

				List<DownloadFile> files = new ArrayList<>();
				for (MusicDirectory.Entry entry : playlist.getChildren()) files.add(new DownloadFile(context, entry, true));
				if (!SyncUtil.claimPlaylistPins(context, instance, id, files)) continue;
				for (DownloadFile file : files) {
					while(!file.isSaved() && !file.isFailedMax()) {
						throwIfNetworkInvalid();
						file.downloadNow(musicService);
						if(file.isSaved() && !updated.contains(playlist.getName())) {
							updated.add(playlist.getName());
							if(updatedId == null) {
								updatedId = playlist.getId();
							}
						}
					}
				}
			} catch(SubsonicRESTException e) {
				if(e.getCode() == 70) {
					SyncUtil.removeSyncedPlaylist(context, id, instance);
					Log.i(TAG, "Unsync deleted playlist " + id + " for " + serverName);
				}
			} catch(Exception e) {
				Log.e(TAG, "Failed to get playlist " + id + " for " + serverName, e);
			}
		}
		
		// For remaining playlists, check to make sure they have been updated recently
		if(remainder != null) {
			for (Playlist playlist : remainder) {
				MusicDirectory dir = FileUtil.deserialize(context, Util.getCacheName(context, instance, "playlist", playlist.getId()), MusicDirectory.class, MAX_PLAYLIST_AGE);
				if (dir == null) {
					try {
						musicService.getPlaylist(true, playlist.getId(), serverName, context, null);
					} catch(Exception e) {
						Log.w(TAG, "Failed to update playlist for " + playlist.getName());
					}
				}
			}
		}

		if(updated.size() > 0) {
			Notifications.showSyncNotification(context, R.string.sync_new_playlists, SyncUtil.joinNames(updated), updatedId);
		}
	}
}
