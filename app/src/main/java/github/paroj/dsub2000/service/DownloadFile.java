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
package github.paroj.dsub2000.service;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import android.content.Context;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.domain.InternetRadioStation;
import github.paroj.dsub2000.domain.MusicDirectory;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.SilentBackgroundTask;
import github.paroj.dsub2000.util.FileUtil;
import github.paroj.dsub2000.util.SongDBHandler;
import github.paroj.dsub2000.util.SharedMusic;
import github.paroj.dsub2000.util.Util;
import github.paroj.dsub2000.util.CacheCleaner;
import github.paroj.serverproxy.BufferFile;

public class DownloadFile implements BufferFile {
    private static final String TAG = DownloadFile.class.getSimpleName();
    // Let playback start a transfer while the previous connection is still closing.
    private static final Executor DOWNLOADS = Executors.newFixedThreadPool(2);
    private static final Executor CANCEL_STREAM = Executors.newSingleThreadExecutor();
    private static final int MAX_FAILURES = 5;
    private static final Pattern CONTENT_RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+|\\*)", Pattern.CASE_INSENSITIVE);
    private final Context context;
    private final MusicDirectory.Entry song;
    private final File partialFile;
    private final File completeFile;
    private final File saveFile;
    private final int sharedMusicServer;
    private final String sharedMusicKey;
    private File stagingFileToRemove;
    private File pendingPublication;
    private final FileUtil.LocalFileState locallyPinned;
    private final FileUtil.LocalFileState locallyComplete;

    private final MediaStoreService mediaStoreService;
    private DownloadTask downloadTask;
    private final boolean save;
	private volatile boolean failedDownload = false;
    private volatile int failed = 0;
    // Looking up the maximum bit rate asks the system for the active network, which is
    // too slow to repeat for every song while a large playlist is queued (issue #135).
    private static final int UNKNOWN_BITRATE = -1;
    private int bitRate = UNKNOWN_BITRATE;
	// downloadNow holds the task monitor during network I/O. Playback must be
	// able to release its file independently of a transfer still in progress.
	private final Object playbackLock = new Object();
	private boolean isPlaying;
	private File pendingPromotion;
	private volatile Long contentLength = null;
	private volatile long currentSpeed = 0;
	private boolean rateLimit = false;
    private volatile boolean allowSharedMusic = true;

    public DownloadFile(Context context, MusicDirectory.Entry song, boolean save) {
        this(context, song, save, FileUtil.getSongFiles(context, song));
    }

    DownloadFile(Context context, MusicDirectory.Entry song, boolean save, FileUtil.SongFiles files) {

        this.context = context;
        this.song = song;
        this.save = save;
        saveFile = files.save();
        sharedMusicServer = Util.getRestUrlHash(context);
        sharedMusicKey = SharedMusic.key(sharedMusicServer, song);
        partialFile = files.partial();
        completeFile = files.complete();
        mediaStoreService = new MediaStoreService(context);
        SharedMusic.initialize(context);
        locallyPinned = FileUtil.localFileState(saveFile);
        locallyComplete = FileUtil.localFileState(completeFile);
    }

    public MusicDirectory.Entry getSong() {
        return song;
    }
	public boolean isSong() {
		return song.isSong();
	}

	public Context getContext() {
		return context;
	}

    /**
     * Returns the effective bit rate.
     */
    public int getBitRate() {
		if(bitRate == UNKNOWN_BITRATE || !partialFile.exists()) {
			bitRate = getActualBitrate();
		}
        if (bitRate > 0) {
            return bitRate;
        }
        return song.getBitRate() == null ? 160 : song.getBitRate();
    }
	private int getActualBitrate() {
		int br = song.isVideo() ? Util.getMaxVideoBitrate(context) : Util.getMaxBitrate(context);
		if(br == 0 && song.getTranscodedSuffix() != null && "mp3".equals(song.getTranscodedSuffix().toLowerCase())) {
			if(song.getBitRate() != null) {
				br = Math.min(320, song.getBitRate());
			} else {
				br = 320;
			}
		} else if(song.getSuffix() != null && (song.getTranscodedSuffix() == null || song.getSuffix().equals(song.getTranscodedSuffix()))) {
			// If just downsampling, don't try to upsample (ie: 128 kpbs -> 192 kpbs)
			if(song.getBitRate() != null && (br == 0 || br > song.getBitRate())) {
				br = song.getBitRate();
			}
		}

		return br;
	}
	
	public Long getContentLength() {
		return contentLength;
	}

	public long getCurrentSize() {
        SharedMusic.Track shared = getSharedTrack();
        if (shared != null) {
            return shared.size();
        }
		if(partialFile.exists()) {
			return partialFile.length();
		} else {
			File file = getCompleteFile();
			if(file.exists()) {
				return file.length();
			} else {
				return 0L;
			}
		}
	}

	@Override
	public long getEstimatedSize() {
        SharedMusic.Track shared = getSharedTrack();
        if (shared != null) {
            return shared.size();
        }
		Long length = contentLength;
		if (length != null) return length;

		File file = getCompleteFile();
		if(file.exists()) {
			return file.length();
		} else if(song.getDuration() == null) {
			return 0;
		} else {
			long br = getBitRate() * 1000L / 8;
			int duration = song.getDuration();
			return br * duration;
		}
	}

	public long getBytesPerSecond() {
		return currentSpeed;
	}

    public synchronized void download() {
    	download(false);
    }
    /**
     * Starts downloading in the background.
     *
     * @param highPerformanceWifi whether this download is backing active playback and should
     *                            prevent Wi-Fi power saving while it runs. Background caching
     *                            and sync downloads do not need a high-performance lock.
     */
    public synchronized void download(boolean highPerformanceWifi) {
    	rateLimit = false;
        failedDownload = false;
        allowSharedMusic = true;
        downloadTask = new DownloadTask(context, highPerformanceWifi, true);
        downloadTask.execute();
    }
    public synchronized void downloadNow(MusicService musicService) {
        runDownload(musicService, false);
    }

    synchronized void runDownload(MusicService musicService, boolean allowSharedMusic) {
        rateLimit = !allowSharedMusic;
        this.allowSharedMusic = allowSharedMusic;
        failedDownload = false;
        downloadTask = new DownloadTask(context, false, allowSharedMusic);
		downloadTask.setMusicService(musicService);
		try {
			downloadTask.doInBackground();
		} catch(InterruptedException e) {
			// This should never be reached
		}
    }
    /** Runs on the download thread, never on the caller's thread: it touches the database and the filesystem. */
    private void prepareDownload() {
		SongDBHandler.getHandler(context).addSong(this);  // Add every locally available
		// song to db so we can use their serverId for offline scrobbling
        FileUtil.createDirectoryForParent(partialFile);
		if(bitRate == UNKNOWN_BITRATE || !partialFile.exists()) {
			bitRate = getActualBitrate();
		}
    }

    public synchronized void cancelDownload() {
        if (downloadTask != null) {
            downloadTask.cancel();
        }
    }

    @Override
    public File getFile() {
        if (locallyPinned.present()) {
            return saveFile;
        }
        return locallyComplete.present() ? completeFile : partialFile;
    }

    public File getCompleteFile() {
        return locallyPinned.present() || !locallyComplete.present() ? saveFile : completeFile;
    }

    public File getSaveFile() {
        SharedMusic.Track track = getSharedTrack();
        return track == null ? saveFile : track.file();
    }

    public SharedMusic.Track getSharedTrack() {
        SharedMusic.Track track = SharedMusic.track(sharedMusicKey);
        return track == null ? SharedMusic.track(saveFile) : track;
    }

    public Uri getSharedUri() {
        SharedMusic.Track track = getSharedTrack();
        return track == null ? null : track.uri();
    }

    private boolean shouldPublishToMusic() {
        return allowSharedMusic && save && SharedMusic.shouldPublish(song);
    }

    public File getPartialFile() {
        return partialFile;
    }

    public boolean isSaved() {
        return getSharedTrack() != null || locallyPinned.present();
    }

    public synchronized boolean isCompleteFileAvailable() {
        return isSaved() || locallyComplete.present();
    }

    @Override
    public boolean isWorkDone() {
        synchronized (playbackLock) {
            if (shouldPublishToMusic()) {
                return getSharedTrack() != null;
            }
            return pendingPromotion != null || isSaved() || (!save && locallyComplete.present());
        }
    }

	@Override
	public void onStart() {
		setPlaying(true);
	}

	@Override
	public void onStop() {
		setPlaying(false);
	}

	@Override
	public synchronized void onResume() {
		if(!isWorkDone() && !isFailedMax() && !isDownloading() && !isDownloadCancelled()) {
			download(true);
		}
	}

	public synchronized boolean isDownloading() {
        return downloadTask != null && downloadTask.isRunning();
    }

    public synchronized boolean isDownloadCancelled() {
        return downloadTask != null && downloadTask.isCancelled();
    }

    public boolean shouldSave() {
        return save;
    }

    public boolean isFailed() {
        return failedDownload;
    }
    void resetFailures() {
        failed = 0;
        failedDownload = false;
    }

    public boolean isFailedMax() {
    	return failed > MAX_FAILURES;
    }

    public void delete() {
        cancelDownload();
        
        deleteFromStore();
		
		// Delete all possible versions of the file
		File parent = partialFile.getParentFile();
        Util.delete(partialFile);
        Util.delete(completeFile);
        deleteLocalSaveFile();
		FileUtil.deleteEmptyDir(parent);
    }

    private void deleteLocalSaveFile() {
        if (!SharedMusic.contains(saveFile)) {
            Util.delete(saveFile);
        }
    }

    public void unpin() {
        if (!SharedMusic.contains(saveFile) && saveFile.exists()) {
            try {
                Util.renameFile(saveFile, completeFile);
                renameInStore(saveFile, completeFile);
            } catch (IOException e) {
                Log.w(TAG, "Failed to unpin " + song, e);
            }
        }
    }

    public boolean cleanup() {
        boolean ok = true;
        if (completeFile.exists() || saveFile.exists()) {
            ok = Util.delete(partialFile);
        }
        if (saveFile.exists()) {
            ok &= Util.delete(completeFile);
        }
        return ok;
    }

    // In support of LRU caching.
    public void updateModificationDate() {
        if (!SharedMusic.contains(saveFile)) {
            updateModificationDate(saveFile);
        }
        updateModificationDate(partialFile);
        updateModificationDate(completeFile);
    }

    private void updateModificationDate(File file) {
        if (file.exists()) {
            boolean ok = file.setLastModified(System.currentTimeMillis());
            if (!ok) {
                Log.w(TAG, "Failed to set last-modified date on " + file);
            }
        }
    }
	
	// Either the transfer or the player may finish first. The last one to
	// finish renames the file, never while the decoder is reading it.
	private void finishDownload(File source) throws IOException {
		synchronized (playbackLock) {
			if (isPlaying) pendingPromotion = source;
			else promote(source, save ? saveFile : completeFile);
		}
	}

	public void setPlaying(boolean playing) {
		synchronized (playbackLock) {
			isPlaying = playing;
			if (playing) return;
            if (stagingFileToRemove != null) {
                removeStagingFile(stagingFileToRemove);
                stagingFileToRemove = null;
            }
            if (pendingPromotion == null) return;
			try {
				promote(pendingPromotion, save ? saveFile : completeFile);
				pendingPromotion = null;
			} catch (IOException ex) {
				Log.w(TAG, "Failed to rename file for " + song, ex);
			}
		}
	}
    private boolean deferStagingRemoval(File source) {
        synchronized (playbackLock) {
            if (isPlaying && (source.equals(getFile()) || source.equals(partialFile))) {
                stagingFileToRemove = source;
                return true;
            }
            return false;
        }
    }

    private void removeStagingFile(File source) {
        if (!Util.delete(source)) {
            return;
        }
        File cacheRoot = FileUtil.getMusicDirectory(context);
        for (File parent = source.getParentFile();
             parent != null && !parent.equals(cacheRoot) && parent.toPath().startsWith(cacheRoot.toPath());
             parent = parent.getParentFile()) {
            FileUtil.deleteEmptyDir(parent);
            if (parent.exists()) {
                break;
            }
        }
    }

    private void preserveSharedCoverArt(SharedMusic.Track track) {
        File art = FileUtil.getOfflineSongArtFile(context, saveFile);
        if (!art.isFile()) {
            art = FileUtil.getAlbumArtFile(context, song);
        }
        if (!art.isFile() && saveFile.getParentFile() != null) {
            art = FileUtil.getAlbumArtFile(saveFile.getParentFile());
        }
        if (art.isFile()) {
            try {
                FileUtil.copyFile(art, FileUtil.getOfflineSongArtFile(context, track.file()));
            } catch (IOException e) {
                Log.w(TAG, "Could not preserve cover art for shared Music", e);
            }
        }
    }

	public void renamePartial() {
		try {
			promote(partialFile, completeFile);
		} catch(IOException ex) {
			Log.w(TAG, "Failed to rename file " + partialFile + " to " + completeFile, ex);
		}
	}
	public boolean getPlaying() {
		synchronized (playbackLock) {
			return isPlaying;
		}
	}
	
	private void deleteFromStore() {
		if (getSharedTrack() == null
                && !Util.getPreferences(context).getBoolean(Constants.PREFERENCES_KEY_HIDE_MEDIA, false)) {
			try {
				mediaStoreService.deleteFromMediaStore(this);
			} catch (Exception e) {
				Log.w(TAG, "Failed to remove from store", e);
			}
		}
	}
	private void saveToStore() {
		if(!Util.getPreferences(context).getBoolean(Constants.PREFERENCES_KEY_HIDE_MEDIA, false)) {
			try {
				mediaStoreService.saveInMediaStore(this);
			} catch(Exception e) {
				Log.w(TAG, "Failed to save in media store", e);
			}
		}
	}
	private void renameInStore(File start, File end) {
		try {
			mediaStoreService.renameInMediaStore(start, end);
		} catch(Exception e) {
			Log.w(TAG, "Failed to rename in store", e);
		}
	}
	private void promote(File from, File to) throws IOException {
		if(from.equals(completeFile)) {
			Util.renameFile(from, to);
			renameInStore(from, to);
		} else {
			deleteFromStore();
			Util.renameFile(from, to);
			saveToStore();
		}
	}

	public boolean isStream() {
		return song != null && song instanceof InternetRadioStation;
	}
	public String getStream() {
		if(song != null && song instanceof InternetRadioStation) {
			InternetRadioStation station = (InternetRadioStation) song;
			return station.getStreamUrl();
		} else {
			return null;
		}
	}

    @Override
    public String toString() {
        return "DownloadFile (" + song + ")";
    }

	// Don't do this.  Causes infinite loop if two instances of same song
	/*@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (o == null || getClass() != o.getClass()) {
			return false;
		}

		DownloadFile downloadFile = (DownloadFile) o;
		return Util.equals(this.getSong(), downloadFile.getSong());
	}*/

    private class DownloadTask extends SilentBackgroundTask<Void> {
		private MusicService musicService;
        private final boolean highPerformanceWifi;
        private final boolean allowSharedMusic;
        private volatile InputStream activeStream;

        public DownloadTask(Context context, boolean highPerformanceWifi, boolean allowSharedMusic) {
            super(context, DOWNLOADS);
            this.highPerformanceWifi = highPerformanceWifi;
            this.allowSharedMusic = allowSharedMusic;
        }

        @Override
        public Void doInBackground() throws InterruptedException {
            PowerManager.WakeLock wakeLock = null;
			WifiManager.WifiLock wifiLock = null;
            SharedMusic.awaitLoaded(context);
            boolean publishToSharedMusic = allowSharedMusic && shouldPublishToMusic();
            try {
                prepareDownload();

                if (Util.isScreenLitOnDownload(context)) {
                    PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                    wakeLock = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE, toString());
                    wakeLock.acquire();
                }
				
				wifiLock = Util.createWifiLock(context, toString(), highPerformanceWifi);
				wifiLock.acquire();

                if (SharedMusic.contains(saveFile) && !saveFile.isFile()) {
                    failedDownload = true;
                    failed = MAX_FAILURES + 1;
                    checkDownloads();
                    return null;
                }
                if (getSharedTrack() != null) {
                    checkDownloads();
                    return null;
                }
                if (publishToSharedMusic && pendingPublication != null && pendingPublication.isFile()) {
                    publishToMusic(pendingPublication);
                    checkDownloads();
                    return null;
                }
                if (saveFile.exists()) {
                    if (publishToSharedMusic) {
                        publishToMusic(saveFile);
                    }
                    Log.i(TAG, saveFile + " already exists. Skipping.");
                    checkDownloads();
                    return null;
                }
                if (completeFile.exists()) {
                    if (publishToSharedMusic) {
                        publishToMusic(completeFile);
                    } else if (save) {
                        finishDownload(completeFile);
                    } else {
                        Log.i(TAG, completeFile + " already exists. Skipping.");
                    }
                    checkDownloads();
                    return null;
                }

				if(musicService == null) {
                	musicService = MusicServiceFactory.getMusicService(context);
				}

				downloadAudio(partialFile.length());
				downloadAndSaveCoverArt(musicService);

                if (publishToSharedMusic) {
                    publishToMusic(partialFile);
                } else {
                    finishDownload(partialFile);
                }

            } catch(InterruptedException x) {
				throw x;
			} catch (Exception x) {
				if (!isCancelled()) {
					failed = x instanceof FileNotFoundException ? MAX_FAILURES + 1 : failed + 1;
					failedDownload = true;
					Log.w(TAG, "Failed to download '" + song + "'.", x);
				}
            } finally {
                if (wakeLock != null) {
                    wakeLock.release();
                    Log.i(TAG, "Released wake lock " + wakeLock);
                }
				if (wifiLock != null) {
					wifiLock.release();
				}
			}
			
			// Only run these if not interrupted, ie: cancelled
			DownloadService downloadService = DownloadService.getInstance();
			if(downloadService != null && !isCancelled()) {
				new CacheCleaner(context, downloadService).cleanSpace();
				checkDownloads();
			}

			return null;
        }
        
        private void publishToMusic(File source) throws IOException {
            String extension = FileUtil.getExtension(saveFile.getName());
            String contentType = extension.equalsIgnoreCase(song.getTranscodedSuffix())
                    ? song.getTranscodedContentType() : song.getContentType();
            try {
                SharedMusic.publish(context, sharedMusicKey, source, saveFile,
                        FileUtil.getMusicDirectory(context), contentType, this::isCancelled);
            } catch (IOException | RuntimeException e) {
                if (source.equals(partialFile) && !isCancelled()) {
                    finishDownload(partialFile);
                }
                if (!isCancelled()) {
                    pendingPublication = source;
                    failed++;
                    failedDownload = true;
                    Log.w(TAG, "Failed to save in shared Music", e);
                    if (isFailedMax()) {
                        new Handler(Looper.getMainLooper()).post(
                                () -> Util.toast(context, R.string.settings_shared_music_save_error, false));
                    }
                }
                return;
            }

            pendingPublication = null;
            DownloadService service = DownloadService.getInstance();
            DownloadFile playing = service == null ? null : service.getCurrentPlaying();
            synchronized (playbackLock) {
                pendingPromotion = null;
            }
            SharedMusic.Track track = getSharedTrack();
            if (track != null) {
                preserveSharedCoverArt(track);
                try {
                    SongDBHandler.getHandler(context).updateSharedPath(sharedMusicServer, song.getId(), track.file());
                } catch (RuntimeException e) {
                    Log.w(TAG, "Could not associate shared Music with the server song", e);
                }
            }
            if (!deferStagingRemoval(source) && (playing == null || !playing.deferStagingRemoval(source))) {
                removeStagingFile(source);
            }
        }

        private void checkDownloads() {
        	DownloadService downloadService = DownloadService.getInstance();
        	if(downloadService != null) {
        		downloadService.checkDownloads();
        	}
        }

        @Override
        public String toString() {
            return "DownloadTask (" + song + ")";
        }

		public void setMusicService(MusicService musicService) {
			this.musicService = musicService;
		}

		private void downloadAudio(long offset) throws Exception {
			// Bitrate and duration are estimates. Only the server can tell us where the file ends.
			HttpURLConnection connection = musicService.getDownloadInputStream(context, song, offset, bitRate, this);
			try {
				int status = connection.getResponseCode();
				if (offset > 0 && status == 416) {
					// The partial may belong to a different transcode. Start over once.
					downloadAudio(0);
					return;
				}

				boolean append = status == HttpURLConnection.HTTP_PARTIAL;
				contentLength = responseSize(connection, append, offset);
				try (InputStream in = connection.getInputStream()) {
					activeStream = in;
					if (isCancelled()) throw new InterruptedException();
					try (FileOutputStream out = new FileOutputStream(partialFile, append)) {
						copy(in, out);
					}
				} finally {
					activeStream = null;
				}
				if (isCancelled()) throw new InterruptedException();
				long size = partialFile.length();
				if (size == 0 || (contentLength != null && size != contentLength)) {
					throw new IOException("Incomplete audio file: " + size + " bytes, expected " + contentLength);
				}
			} finally {
				connection.disconnect();
			}
		}

		private Long responseSize(HttpURLConnection connection, boolean partial, long offset) throws IOException {
			long length = connection.getContentLengthLong();
			if (!partial) return length < 0 ? null : length;

			String range = connection.getHeaderField("Content-Range");
			if (range == null) {
				// For an open-ended range, Content-Length only covers the remaining bytes.
				return length < 0 ? null : offset + length;
			}
			Matcher match = CONTENT_RANGE.matcher(range);
			if (!match.matches() || Long.parseLong(match.group(1)) != offset) {
				throw new IOException("Unexpected Content-Range: " + range);
			}
			long end = Long.parseLong(match.group(2));
			long total = "*".equals(match.group(3)) ? end + 1 : Long.parseLong(match.group(3));
			if (end < offset || end >= total || (length >= 0 && end - offset + 1 != length)) {
				throw new IOException("Inconsistent Content-Range: " + range);
			}
			return total;
		}

        private void downloadAndSaveCoverArt(MusicService musicService) throws Exception {
            try {
                if (song.getCoverArt() != null) {
					// Check if album art already exists, don't want to needlessly load into memory
					File coverArtFile = FileUtil.getAlbumArtFile(context, song);
					if(!coverArtFile.exists()) {
						musicService.getCoverArt(context, song, 0, null, null);
					}
					if(!coverArtFile.exists()) {
						return;
					}

					// Keep the art next to the downloaded songs for offline mode and MediaStore
					File albumArtFile = FileUtil.getOfflineAlbumArtFile(context, song);
					if(!albumArtFile.exists()) {
						FileUtil.copyFile(coverArtFile, albumArtFile);
					}

					// Servers with embedded art return a different image per song, which
					// cannot be represented by the single album art file above
					File songArtFile = FileUtil.getOfflineSongArtFile(context, saveFile);
					if(!songArtFile.exists()) {
						FileUtil.copyFile(coverArtFile, songArtFile);
					}
                }
            } catch (Exception x) {
                Log.e(TAG, "Failed to get cover art.", x);
            }
        }

		@Override
		public void cancel() {
			super.cancel();
			// A socket read may ignore interruption. Close it off the calling thread,
			// even if every download worker is currently blocked.
			InputStream stream = activeStream;
			if (stream != null) CANCEL_STREAM.execute(() -> Util.close(stream));
		}

        private void copy(InputStream in, OutputStream out) throws IOException, InterruptedException {
            byte[] buffer = new byte[1024 * 16];
            int n;
            long lastLog = System.currentTimeMillis();
			long lastCount = 0;

			boolean activeLimit = rateLimit;
            while (!isCancelled() && (n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
				lastCount += n;

                long now = System.currentTimeMillis();
                if (now - lastLog > 3000L) {  // Only every so often.
					currentSpeed = lastCount / ((now - lastLog) / 1000L);
                    lastLog = now;
					lastCount = 0;
					
					// Re-establish every few seconds whether screen is on or not
					if(rateLimit) {
						PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
						if(pm.isScreenOn()) {
							activeLimit = true;
						} else {
							activeLimit = false;
						}
					}
                }
                
                // If screen is on and rateLimit is true, stop downloading from exhausting bandwidth
                if(activeLimit) {
                	Thread.sleep(10L);
                }
            }
        }
    }
}
