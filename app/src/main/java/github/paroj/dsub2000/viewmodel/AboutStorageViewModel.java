package github.paroj.dsub2000.viewmodel;

import android.app.Application;
import android.content.Context;
import android.os.StatFs;

import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.io.File;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.util.FileUtil;
import github.paroj.dsub2000.util.SilentBackgroundTask;
import github.paroj.dsub2000.util.Util;

/** One music directory scan per open About dialog, including across rotation. */
public class AboutStorageViewModel extends AndroidViewModel {
    public static final class Storage {
        public final long files, kept, usedBytes, availableBytes, totalBytes;
        public final int limitMB;

        Storage(Long[] usage, StatFs volume, int limitMB) {
            files = usage[0];
            kept = usage[1];
            usedBytes = usage[2];
            availableBytes = volume.getAvailableBytes();
            totalBytes = volume.getTotalBytes();
            this.limitMB = limitMB;
        }

        public String formatLimit(Context context) {
            return limitMB == Integer.MAX_VALUE
                    ? context.getString(R.string.settings_max_bitrate_unlimited)
                    : Util.formatLocalizedBytes(limitMB * 1024L * 1024L, context);
        }
    }

    private final MutableLiveData<Storage> storage = new MutableLiveData<>();
    private SilentBackgroundTask<Storage> scan;

    public AboutStorageViewModel(Application application) {
        super(application);
        load();
    }

    /** The first emission finishes loading. A null result allows a retry. */
    public LiveData<Storage> storage() {
        return storage;
    }

    public void load() {
        if (scan != null) return;
        Context context = getApplication();
        scan = new SilentBackgroundTask<Storage>(context) {
            @Override
            protected Storage doInBackground() {
                File root = FileUtil.getMusicDirectory(context);
                return new Storage(FileUtil.getUsedSize(context, root),
                        new StatFs(root.getPath()), Util.getCacheSizeMB(context));
            }

            @Override
            protected void done(Storage result) {
                scan = null;
                storage.setValue(result);
            }

            @Override
            protected void error(Throwable failure) {
                android.util.Log.w("AboutStorage", "Unable to read music storage", failure);
                done(null);
            }
        };
        scan.execute();
    }

    @Override
    protected void onCleared() {
        if (scan != null) scan.cancel();
    }
}
