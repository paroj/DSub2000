package github.paroj.dsub2000.viewmodel;

import android.content.Context;
import android.os.StatFs;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.util.Util;

import static org.junit.Assert.assertEquals;

public class AboutStorageTest {
    @Test
    public void unlimitedCacheIsNotReportedAsAnEnormousDisk() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        StatFs disk = new StatFs(context.getCacheDir().getPath());
        Long[] usage = {0L, 0L, 0L};
        AboutStorageViewModel.Storage unlimited = new AboutStorageViewModel.Storage(usage, disk, Integer.MAX_VALUE);
        assertEquals(context.getString(R.string.settings_max_bitrate_unlimited), unlimited.formatLimit(context));
        AboutStorageViewModel.Storage limited = new AboutStorageViewModel.Storage(usage, disk, 4096);
        assertEquals(Util.formatLocalizedBytes(4L * 1024 * 1024 * 1024, context), limited.formatLimit(context));
    }
}
