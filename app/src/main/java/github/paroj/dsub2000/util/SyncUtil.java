package github.paroj.dsub2000.util;

import android.content.Context;

import java.io.File;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import github.paroj.dsub2000.domain.MusicDirectory.Entry;
import github.paroj.dsub2000.service.DownloadFile;

/**
 * Created by Scott on 11/24/13.
 */
public final class SyncUtil {
	private static String TAG = SyncUtil.class.getSimpleName();
	private static ArrayList<SyncSet> syncedPlaylists;
	private static ArrayList<SyncSet> syncedPodcasts;
	private static String url;

	private static void checkRestURL(Context context) {
		int instance = Util.getActiveServer(context);
		String newURL = Util.getRestUrl(context, null, instance, false);
		if(url == null || !url.equals(newURL)) {
			syncedPlaylists = null;
			syncedPodcasts = null;
			url = newURL;
		}
	}

	// Playlist sync
	public static synchronized boolean isSyncedPlaylist(Context context, String playlistId) {
		checkRestURL(context);
		if (syncedPlaylists == null) syncedPlaylists = getSyncedPlaylists(context, Util.getActiveServer(context));
		return syncedPlaylists.contains(new SyncSet(playlistId));
	}

	public static synchronized ArrayList<SyncSet> getSyncedPlaylists(Context context, int instance) {
		String file = getPlaylistSyncFile(context, instance);
		ArrayList<SyncSet> playlists = FileUtil.deserializeCompressed(context, file, ArrayList.class);
		if (playlists != null) return playlists;

		// Old records listed every track, including manual pins. Keep subscriptions
		// but only release files we know a playlist actually pinned.
		String legacy = "sync-playlist-" + Util.getRestUrl(context, null, instance, false).hashCode() + ".ser";
		if (!new File(context.getCacheDir(), legacy).exists()) return new ArrayList<>();
		playlists = FileUtil.deserializeCompressed(context, legacy, ArrayList.class);
		if (playlists != null) {
			for (SyncSet playlist : playlists) playlist.synced = null;
		} else {
			ArrayList<String> ids = FileUtil.deserialize(context, legacy, ArrayList.class);
			playlists = new ArrayList<>();
			if (ids == null) return playlists;
			for (String id : ids) playlists.add(new SyncSet(id));
		}
		savePlaylists(context, instance, playlists);
		return playlists;
	}

	private static String getPlaylistSyncFile(Context context, int instance) {
		return "sync-playlist-pins-" + Util.getRestUrl(context, null, instance, false).hashCode() + ".ser";
	}

	private static boolean savePlaylists(Context context, int instance, ArrayList<SyncSet> playlists) {
		if (!FileUtil.serializeCompressed(context, playlists, getPlaylistSyncFile(context, instance))) return false;
		syncedPlaylists = null;
		return true;
	}

	public static synchronized void addSyncedPlaylist(Context context, String id) {
		int instance = Util.getActiveServer(context);
		ArrayList<SyncSet> playlists = getSyncedPlaylists(context, instance);
		SyncSet playlist = new SyncSet(id);
		if (playlists.contains(playlist)) return;
		playlists.add(playlist);
		savePlaylists(context, instance, playlists);
	}

	public static synchronized void removeSyncedPlaylist(Context context, String id, int instance) {
		ArrayList<SyncSet> playlists = getSyncedPlaylists(context, instance);
		int index = playlists.indexOf(new SyncSet(id));
		if (index < 0) return;
		SyncSet removed = playlists.remove(index);
		if (savePlaylists(context, instance, playlists) && removed.synced != null) {
			releasePins(context, removed.synced, playlists);
		}
	}

	// A manual Keep offline supersedes every playlist claim on the same file.
	public static synchronized void keepOffline(Context context, List<DownloadFile> files) {
		int instance = Util.getActiveServer(context);
		ArrayList<SyncSet> playlists = getSyncedPlaylists(context, instance);
		if (playlists.isEmpty()) return;
		Set<String> manual = new HashSet<>();
		for (DownloadFile file : files) manual.add(file.getSaveFile().getPath());
		boolean changed = false;
		for (SyncSet playlist : playlists) {
			if (playlist.synced != null) changed |= playlist.synced.removeAll(manual);
		}
		if (changed) savePlaylists(context, instance, playlists);
	}

	public static synchronized boolean claimPlaylistPins(Context context, int instance, String id, List<DownloadFile> files) {
		ArrayList<SyncSet> playlists = getSyncedPlaylists(context, instance);
		int index = playlists.indexOf(new SyncSet(id));
		if (index < 0) return false; // Sync was stopped while loading the playlist.
		Set<String> owned = new HashSet<>();
		for (SyncSet playlist : playlists) {
			if (playlist.synced != null) owned.addAll(playlist.synced);
		}
		Set<String> paths = new HashSet<>();
		for (DownloadFile file : files) {
			String path = file.getSaveFile().getPath();
			if (owned.contains(path) || !file.isSaved()) paths.add(path);
		}
		updatePins(context, instance, playlists, playlists.get(index), paths);
		return true;
	}

	public static synchronized void retainPlaylistPins(Context context, int instance, String id, List<Entry> entries) {
		ArrayList<SyncSet> playlists = getSyncedPlaylists(context, instance);
		int index = playlists.indexOf(new SyncSet(id));
		if (index < 0) return;
		SyncSet playlist = playlists.get(index);
		if (playlist.synced == null || playlist.synced.isEmpty()) return;
		FileUtil.SongFileBatch batch = new FileUtil.SongFileBatch(context);
		Set<String> paths = new HashSet<>();
		for (Entry entry : entries) paths.add(batch.get(entry).save().getPath());
		paths.retainAll(new HashSet<>(playlist.synced));
		updatePins(context, instance, playlists, playlist, paths);
	}

	private static void updatePins(Context context, int instance, ArrayList<SyncSet> playlists,
			SyncSet playlist, Set<String> paths) {
		List<String> old = playlist.synced;
		if (old != null && old.size() == paths.size() && paths.containsAll(old)) return;
		playlist.synced = new ArrayList<>(paths);
		if (savePlaylists(context, instance, playlists) && old != null) releasePins(context, old, playlists);
	}

	private static void releasePins(Context context, List<String> old, List<SyncSet> playlists) {
		Set<String> released = new HashSet<>(old);
		for (SyncSet playlist : playlists) {
			if (playlist.synced != null) released.removeAll(playlist.synced);
		}
		for (String path : released) {
			File file = new File(path);
			if (file.exists()) FileUtil.unpinSong(context, file);
		}
	}

	// Podcast sync
	public static boolean isSyncedPodcast(Context context, String podcastId) {
		checkRestURL(context);
		if(syncedPodcasts == null) {
			syncedPodcasts = getSyncedPodcasts(context);
		}
		return syncedPodcasts.contains(new SyncSet(podcastId));
	}
	public static ArrayList<SyncSet> getSyncedPodcasts(Context context) {
		return getSyncedPodcasts(context, Util.getActiveServer(context));
	}
	public static ArrayList<SyncSet> getSyncedPodcasts(Context context, int instance) {
		ArrayList<SyncSet> podcasts = FileUtil.deserialize(context, getPodcastSyncFile(context, instance), ArrayList.class);
		if(podcasts == null) {
			podcasts = new ArrayList<SyncSet>();
		}
		return podcasts;
	}
	public static void addSyncedPodcast(Context context, String podcastId, List<String> synced) {
		String podcastFile = getPodcastSyncFile(context);
		ArrayList<SyncSet> podcasts = getSyncedPodcasts(context);
		SyncSet set = new SyncSet(podcastId, synced);
		if(!podcasts.contains(set)) {
			podcasts.add(set);
		}
		FileUtil.serialize(context, podcasts, podcastFile);
		syncedPodcasts = podcasts;
	}
	public static void removeSyncedPodcast(Context context, String podcastId) {
		removeSyncedPodcast(context, podcastId, Util.getActiveServer(context));
	}
	public static void removeSyncedPodcast(Context context, String podcastId, int instance) {
		String podcastFile = getPodcastSyncFile(context, instance);
		ArrayList<SyncSet> podcasts = getSyncedPodcasts(context, instance);
		SyncSet set = new SyncSet(podcastId);
		if(podcasts.contains(set)) {
			podcasts.remove(set);
			FileUtil.serialize(context, podcasts, podcastFile);
			syncedPodcasts = podcasts;
		}
	}
	public static String getPodcastSyncFile(Context context) {
		int instance = Util.getActiveServer(context);
		return getPodcastSyncFile(context, instance);
	}
	public static String getPodcastSyncFile(Context context, int instance) {
		return "sync-podcast-" + (Util.getRestUrl(context, null, instance, false)).hashCode() + ".ser";
	}
	
	// Starred
	public static ArrayList<String> getSyncedStarred(Context context, int instance) {
		ArrayList<String> list = FileUtil.deserializeCompressed(context, getStarredSyncFile(context, instance), ArrayList.class);
		if(list == null) {
			list = new ArrayList<String>();
		}
		return list;
	}
	public static void setSyncedStarred(ArrayList<String> syncedList, Context context, int instance) {
		FileUtil.serializeCompressed(context, syncedList, SyncUtil.getStarredSyncFile(context, instance));
	}
	public static String getStarredSyncFile(Context context, int instance) {
		return "sync-starred-" + (Util.getRestUrl(context, null, instance, false)).hashCode() + ".ser";
	}
	
	// Most Recently Added
	public static ArrayList<String> getSyncedMostRecent(Context context, int instance) {
		ArrayList<String> list = FileUtil.deserialize(context, getMostRecentSyncFile(context, instance), ArrayList.class);
		if(list == null) {
			list = new ArrayList<String>();
		}
		return list;
	}
	public static void removeMostRecentSyncFiles(Context context) {
		int total = Util.getServerCount(context);
		for(int i = 0; i < total; i++) {
			File file = new File(context.getCacheDir(), getMostRecentSyncFile(context, i));
			file.delete();
		}
	}
	public static String getMostRecentSyncFile(Context context, int instance) {
		return "sync-most_recent-" + (Util.getRestUrl(context, null, instance, false)).hashCode() + ".ser";
	}

	// Entire library
	public static ArrayList<String> getSyncedLibrary(Context context, int instance) {
		ArrayList<String> list = FileUtil.deserializeCompressed(context, getLibrarySyncFile(context, instance), ArrayList.class);
		if(list == null) {
			list = new ArrayList<String>();
		}
		return list;
	}
	public static void setSyncedLibrary(ArrayList<String> syncedList, Context context, int instance) {
		FileUtil.serializeCompressed(context, syncedList, SyncUtil.getLibrarySyncFile(context, instance));
	}
	public static String getLibrarySyncFile(Context context, int instance) {
		return "sync-library-" + (Util.getRestUrl(context, null, instance, false)).hashCode() + ".ser";
	}

	public static String joinNames(List<String> names) {
		StringBuilder builder = new StringBuilder();
		for (String val : names) {
			builder.append(val).append(", ");
		}
		builder.setLength(builder.length() - 2);
		return builder.toString();
	}

	public static class SyncSet implements Serializable {
		public String id;
		public List<String> synced;

		protected SyncSet() {

		}
		public SyncSet(String id) {
			this.id = id;
		}
		public SyncSet(String id, List<String> synced) {
			this.id = id;
			this.synced = synced;
		}

		@Override
		public boolean equals(Object obj) {
			if(obj instanceof SyncSet) {
				return this.id.equals(((SyncSet)obj).id);
			} else {
				return false;
			}
		}

		@Override
		public int hashCode() {
			return id.hashCode();
		}
	}
}
