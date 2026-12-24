package github.paroj.dsub2000.util;

import android.content.Context;
import android.os.Looper;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BackgroundTaskTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    // Other instrumentation tests can leave the app's shared workers waiting for network retries.
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @After
    public void tearDown() {
        worker.shutdownNow();
    }

    @Test
    public void burstsDeliverEverySuccessAndErrorOnMainThread() throws Exception {
        CountDownLatch callbacks = new CountDownLatch(100);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();
        for (int i = 0; i < 100; i++) {
            int index = i;
            new SilentBackgroundTask<Integer>(context, worker) {
                @Override protected Integer doInBackground() throws IOException {
                    if (Looper.myLooper() == Looper.getMainLooper()) throw new AssertionError();
                    if (index % 2 == 0) throw new IOException();
                    return index;
                }
                @Override protected void done(Integer result) {
                    if (Looper.myLooper() == Looper.getMainLooper() && result == index) successes.incrementAndGet();
                    callbacks.countDown();
                }
                @Override protected void error(Throwable failure) {
                    if (Looper.myLooper() == Looper.getMainLooper() && failure instanceof IOException) failures.incrementAndGet();
                    callbacks.countDown();
                }
            }.execute();
        }
        assertTrue(callbacks.await(10, TimeUnit.SECONDS));
        assertEquals(50, successes.get());
        assertEquals(50, failures.get());
    }

    @Test
    public void progressAndResultUseMainEvenWhenSubmittedFromWorker() throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        StringBuilder order = new StringBuilder();
        AtomicBoolean wrongThread = new AtomicBoolean();
        ProgressTask<Void> task = new ProgressTask<Void>(context) {
            private void checkMain() {
                if (Looper.myLooper() != Looper.getMainLooper()) wrongThread.set(true);
            }
            @Override protected boolean canDeliver() { checkMain(); return true; }
            @Override protected void showProgress() { checkMain(); order.append("show"); }
            @Override protected void showMessage(String message) { checkMain(); order.append(message); }
            @Override protected void dismissProgress() { checkMain(); order.append(",hide"); }
            @Override protected Void doInBackground() {
                if (Looper.myLooper() == Looper.getMainLooper()) wrongThread.set(true);
                updateProgress(",progress");
                return null;
            }
            @Override protected void done(Void result) {
                checkMain();
                order.append(",done");
                finished.countDown();
            }
        };
        worker.execute(task::execute);
        assertTrue(finished.await(5, TimeUnit.SECONDS));
        task.updateProgress(",late");
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertFalse(wrongThread.get());
        assertEquals("show,progress,hide,done", order.toString());
    }

    @Test
    public void cancellingProgressFromAWorkerDismissesOnceOnMain() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch dismissed = new CountDownLatch(1);
        AtomicInteger hides = new AtomicInteger();
        ProgressTask<Void> task = new ProgressTask<Void>(context) {
            @Override protected boolean canDeliver() { return true; }
            @Override protected void showProgress() { }
            @Override protected void showMessage(String message) { }
            @Override protected void dismissProgress() {
                if (Looper.myLooper() == Looper.getMainLooper()) hides.incrementAndGet();
                dismissed.countDown();
            }
            @Override protected Void doInBackground() throws InterruptedException {
                started.countDown();
                dismissed.await(5, TimeUnit.SECONDS);
                return null;
            }
            @Override protected void done(Void result) { throw new AssertionError("Cancelled"); }
        };
        task.execute();
        assertTrue(started.await(5, TimeUnit.SECONDS));
        task.cancel();
        task.cancel();
        assertTrue(dismissed.await(5, TimeUnit.SECONDS));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertEquals(1, hides.get());
    }

    @Test
    public void cancellationAfterWorkerCompletionSuppressesQueuedResult() {
        AtomicBoolean delivered = new AtomicBoolean();
        SilentBackgroundTask<Void> task = new SilentBackgroundTask<Void>(context, worker) {
            @Override protected Void doInBackground() { return null; }
            @Override protected void done(Void result) { delivered.set(true); }
        };
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            task.execute();
            // The serial executor's next job runs after the result has been posted.
            try {
                worker.submit(() -> {}).get(3, TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
            assertFalse(task.isRunning());
            task.cancel();
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertFalse(delivered.get());
    }

    @Test
    public void cancellationInterruptsWorkerAndSuppressesCallback() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        AtomicBoolean delivered = new AtomicBoolean();
        SilentBackgroundTask<Void> task = new SilentBackgroundTask<Void>(context, worker) {
            @Override protected Void doInBackground() {
                started.countDown();
                try {
                    Thread.sleep(10000);
                } catch (InterruptedException expected) {
                    interrupted.countDown();
                }
                return null;
            }
            @Override protected void done(Void result) { delivered.set(true); }
            @Override protected void error(Throwable failure) { delivered.set(true); }
        };
        task.execute();
        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertTrue(task.isRunning());
        task.cancel();
        assertTrue(interrupted.await(5, TimeUnit.SECONDS));
        // Wait for the cancelled work to finish posting before draining main-thread callbacks.
        worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertFalse(task.isRunning());
        assertFalse(delivered.get());
    }
}
