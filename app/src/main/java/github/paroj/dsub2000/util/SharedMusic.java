package github.paroj.dsub2000.util;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Looper;
import android.provider.MediaStore;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.HashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import github.paroj.dsub2000.domain.MusicDirectory;
import github.paroj.dsub2000.domain.PodcastEpisode;

public final class SharedMusic {
    private static final String DIRECTORY = Environment.DIRECTORY_MUSIC;
    private static final Object LOCK = new Object();
    private static final Map<String, Track> BY_KEY = new ConcurrentHashMap<>();
    private static final Map<Uri, Track> BY_URI = new ConcurrentHashMap<>();
    private static final Map<File, Track> BY_PATH = new ConcurrentHashMap<>();
    private static final Map<String, Track> BY_CACHE_PATH = new ConcurrentHashMap<>();
    private static final Object INITIALIZATION_LOCK = new Object();
    private static volatile CompletableFuture<Void> initialization;
    private static volatile boolean enabled;

    public record Track(String key, Uri uri, File file, String cachePath, long size) {}

    private SharedMusic() {}

    public static boolean shouldPublish(MusicDirectory.Entry song) {
        return enabled && song.isSong() && !song.isVideo()
                && !(song instanceof PodcastEpisode);
    }

    public static CompletableFuture<Void> initialize(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> task = initialization;
        if (task != null) {
            return task;
        }
        synchronized (INITIALIZATION_LOCK) {
            if (initialization == null) {
                Context app = context.getApplicationContext();
                initialization = CompletableFuture.runAsync(() -> load(app)).exceptionally(error -> {
                    Log.w("SharedMusic", "Could not load shared Music", error);
                    return null;
                });
            }
            return initialization;
        }
    }

    public static void awaitLoaded(Context context) {
        CompletableFuture<Void> task = initialize(context);
        if (Looper.myLooper() != Looper.getMainLooper()) {
            task.join();
        }
    }

    private static void load(Context app) {
        SharedPreferences preferences = Util.getPreferences(app);
        preferences.registerOnSharedPreferenceChangeListener(SETTING_LISTENER);
        enabled = preferences.getBoolean(Constants.PREFERENCES_KEY_SAVE_TO_MUSIC, false);
        ContentResolver resolver = app.getContentResolver();
        ContentObserver observer = new ContentObserver(null) {
            @Override
            public void onChange(boolean selfChange, Collection<Uri> uris, int flags) {
                for (Uri uri : uris) {
                    Track track = BY_URI.get(uri);
                    if (track == null) {
                        continue;
                    }
                    if ((flags & ContentResolver.NOTIFY_DELETE) != 0) {
                        forget(app, track);
                    } else if ((flags & ContentResolver.NOTIFY_UPDATE) != 0) {
                        refreshTrack(app, track);
                    }
                }
            }
        };
        resolver.registerContentObserver(collection(), true, observer);
        Set<Uri> visible = visibleMusicUris(app);
        for (Track track : SongDBHandler.getHandler(app).loadSharedMusic()) {
            if (visible == null || visible.contains(track.uri())) {
                index(track);
            }
        }
    }

    private static final SharedPreferences.OnSharedPreferenceChangeListener SETTING_LISTENER = (prefs, key) -> {
        if (Constants.PREFERENCES_KEY_SAVE_TO_MUSIC.equals(key)) {
            enabled = prefs.getBoolean(key, false);
        }
    };

    private static void index(Track track) {
        Track previous = BY_KEY.put(track.key(), track);
        if (previous != null) {
            BY_PATH.remove(previous.file(), previous);
            BY_URI.remove(previous.uri(), previous);
            if (previous.cachePath() != null) {
                BY_CACHE_PATH.remove(previous.cachePath(), previous);
            }
        }
        BY_PATH.put(track.file(), track);
        BY_URI.put(track.uri(), track);
        if (track.cachePath() != null) {
            BY_CACHE_PATH.put(track.cachePath(), track);
        }
    }

    private static void refreshTrack(Context context, Track previous) {
        try {
            Track updated = readTrack(context, previous.key(), previous.uri(), previous.cachePath());
            if (updated == null) {
                forget(context, previous);
            } else if (!previous.equals(updated)) {
                synchronized (LOCK) {
                    if (previous.equals(BY_KEY.get(previous.key()))) {
                        SongDBHandler.getHandler(context).saveSharedMusic(updated);
                        index(updated);
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.w("SharedMusic", "Could not refresh shared Music metadata", e);
        }
    }

    private static Uri collection() {
        return MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    }

    private static Set<Uri> visibleMusicUris(Context context) {
        try (Cursor cursor = context.getContentResolver().query(collection(),
                new String[]{MediaStore.MediaColumns._ID}, MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                new String[]{DIRECTORY + "/%"}, null)) {
            if (cursor == null) {
                return null;
            }
            Set<Uri> visible = new HashSet<>();
            while (cursor.moveToNext()) {
                visible.add(ContentUris.withAppendedId(collection(), cursor.getLong(0)));
            }
            return visible;
        } catch (RuntimeException e) {
            Log.w("SharedMusic", "Could not check shared Music records", e);
            return null;
        }
    }

    private static Track readTrack(Context context, String key, Uri uri, String cachePath) {
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.VOLUME_NAME}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) {
                return null;
            }
            String relative = cursor.getString(0);
            String name = cursor.getString(1);
            if (relative == null || name == null || !MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(cursor.getString(4))) {
                return null;
            }
            File file = new File(directory().getParentFile(), relative + name);
            Uri primaryUri = ContentUris.withAppendedId(collection(), cursor.getLong(3));
            return contains(file) ? new Track(key, primaryUri, file, cachePath, cursor.getLong(2)) : null;
        }
    }

    public static File directory() {
        return new File(Environment.getExternalStorageDirectory(), DIRECTORY);
    }

    public static boolean contains(File file) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && file != null
                && file.toPath().toAbsolutePath().normalize().startsWith(directory().toPath().normalize());
    }

    public static Set<File> savedFiles(Context context) {
        awaitLoaded(context);
        return new TreeSet<>(BY_PATH.keySet());
    }

    public static boolean hasTracks(int server) {
        String prefix = server + ":";
        return BY_KEY.keySet().stream().anyMatch(key -> key.startsWith(prefix));
    }

    public static Track track(File file) {
        return file == null ? null : BY_PATH.get(file);
    }

    public static Track track(String key) {
        return BY_KEY.get(key);
    }

    public static Map<File, Set<File>> library(Context context) {
        Map<File, Set<File>> children = new HashMap<>();
        for (File file : savedFiles(context)) {
            File root = directory();
            while (!file.equals(root)) {
                File parent = file.getParentFile();
                children.computeIfAbsent(parent, ignored -> new TreeSet<>()).add(file);
                file = parent;
            }
        }
        return children;
    }

    public static String key(int server, MusicDirectory.Entry song) {
        return server + ":" + song.getId();
    }

    public static File find(Context context, String key) {
        initialize(context);
        Track track = track(key);
        return track == null ? null : track.file();
    }

    public static File findForCachePath(Context context, File cacheFile) {
        awaitLoaded(context);
        Track track = BY_CACHE_PATH.get(cacheFile.getAbsolutePath());
        return track == null ? null : track.file();
    }

    public static boolean remove(Context context, File file) {
        awaitLoaded(context);
        Track track = track(file);
        if (track == null) {
            return false;
        }
        Track current = readTrack(context, track.key(), track.uri(), track.cachePath());
        if (current != null) {
            if (!current.file().equals(file)) {
                return false;
            }
            int count = context.getContentResolver().delete(track.uri(), null, null);
            if (count == 0 && readTrack(context, track.key(), track.uri(), track.cachePath()) != null) {
                return false;
            }
        }
        forget(context, track);
        removeEmptyParents(file);
        return true;
    }

    public static void forget(Context context, Track track) {
        synchronized (LOCK) {
            if (track.equals(BY_KEY.get(track.key()))) {
                SongDBHandler.getHandler(context).removeSharedMusic(track.key());
                BY_KEY.remove(track.key(), track);
                BY_PATH.remove(track.file(), track);
                BY_URI.remove(track.uri(), track);
                if (track.cachePath() != null) {
                    BY_CACHE_PATH.remove(track.cachePath(), track);
                }
            }
        }
    }

    private static void removeEmptyParents(File file) {
        Path root = directory().toPath().toAbsolutePath().normalize();
        for (Path parent = file.toPath().toAbsolutePath().normalize().getParent();
             parent != null && parent.startsWith(root) && !parent.equals(root);
             parent = parent.getParent()) {
            try {
                // A trailing separator requires a directory. The filesystem checks emptiness.
                Os.remove(parent + "/");
            } catch (ErrnoException e) {
                if (e.errno != OsConstants.ENOENT) {
                    return;
                }
            } catch (SecurityException e) {
                return;
            }
        }
    }

    public static void publish(Context context, String key, File source, File target,
                                            File cacheRoot, String contentType, BooleanSupplier cancelled)
            throws IOException {
        awaitLoaded(context);
        if (track(key) != null) {
            return;
        }

        File parent = target.getParentFile();
        String relative = DIRECTORY;
        if (parent != null && parent.toPath().normalize().startsWith(cacheRoot.toPath().normalize())) {
            String subdirectory = cacheRoot.toPath().normalize().relativize(parent.toPath().normalize()).toString();
            if (!subdirectory.isEmpty()) {
                relative += "/" + subdirectory;
            }
        }

        String extension = FileUtil.getExtension(target.getName()).toLowerCase(Locale.ROOT);
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        if (mime == null || !mime.startsWith("audio/")) {
            mime = contentType;
        }
        if (mime == null || !mime.startsWith("audio/")) {
            throw new IOException("Unsupported music format: " + extension);
        }

        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, target.getName());
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, relative + "/");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (uri == null) {
            throw new IOException("Could not create a shared music file");
        }

        boolean saved = false;
        try {
            try (FileInputStream in = new FileInputStream(source); OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) {
                    throw new IOException("Could not open shared music for writing");
                }
                byte[] buffer = new byte[64 * 1024];
                int count;
                while (!cancelled.getAsBoolean() && (count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                }
            }
            if (cancelled.getAsBoolean()) {
                throw new IOException("Shared music save cancelled");
            }

            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) != 1) {
                throw new IOException("Could not publish shared music");
            }

            Track track = readTrack(context, key, uri, target.getAbsolutePath());
            if (track == null) {
                throw new IOException("Could not read published music");
            }

            synchronized (LOCK) {
                if (BY_KEY.containsKey(key)) {
                    return;
                }
                SongDBHandler.getHandler(context).saveSharedMusic(track);
                index(track);
            }
            saved = true;
        } finally {
            if (!saved) {
                try {
                    resolver.delete(uri, null, null);
                } catch (RuntimeException e) {
                    Log.w("SharedMusic", "Could not clean up failed MediaStore save", e);
                }
            }
        }
    }
}
