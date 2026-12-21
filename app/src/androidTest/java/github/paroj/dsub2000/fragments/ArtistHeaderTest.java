package github.paroj.dsub2000.fragments;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.adapter.EntryGridAdapter;
import github.paroj.dsub2000.service.MusicService;
import github.paroj.dsub2000.service.MusicServiceFactory;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.Util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** Exercise the Library artist header against a local Subsonic endpoint. */
public class ArtistHeaderTest {
    @Rule public ActivityTestRule<SubsonicFragmentActivity> activity =
            new ActivityTestRule<>(SubsonicFragmentActivity.class, true, false);

    private final SelectDirectoryFragment fragment = new SelectDirectoryFragment();
    private ServerSocket server;
    private SharedPreferences prefs;
    private int instance, previousServer;
    private boolean offline;
    private volatile boolean unsupported;
    private volatile String infoMethod;

    @Before
    public void setUp() throws Exception {
        server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        instance = server.getLocalPort();
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        prefs = Util.getPreferences(context);
        previousServer = Util.getMostRecentActiveServer(context);
        offline = Util.isOffline(context);
        prefs.edit().putBoolean(Constants.PREFERENCES_KEY_OFFLINE, false)
                .putInt(Constants.PREFERENCES_KEY_SERVER_INSTANCE, instance)
                .putString(Constants.PREFERENCES_KEY_SERVER_URL + instance, "http://127.0.0.1:" + instance)
                .putString(Constants.PREFERENCES_KEY_USERNAME + instance, "test")
                .putString(Constants.PREFERENCES_KEY_PASSWORD + instance, "test")
                .putBoolean(Constants.PREFERENCES_KEY_SERVER_ALLOW_INSECURE + instance, true).commit();
        new Thread(this::serve, "Artist header fixture").start();
    }

    @After
    public void tearDown() throws Exception {
        prefs.edit().putBoolean(Constants.PREFERENCES_KEY_OFFLINE, offline)
                .putInt(Constants.PREFERENCES_KEY_SERVER_INSTANCE, previousServer)
                .remove(Constants.PREFERENCES_KEY_SERVER_URL + instance)
                .remove(Constants.PREFERENCES_KEY_USERNAME + instance)
                .remove(Constants.PREFERENCES_KEY_PASSWORD + instance)
                .remove(Constants.PREFERENCES_KEY_SERVER_ALLOW_INSECURE + instance)
                .remove(Constants.PREFERENCES_KEY_BROWSE_TAGS + instance).commit();
        server.close();
    }

    @Test
    public void folderArtistShowsBiography() throws Exception {
        assertEquals("Artist biography", loadHeader(false));
        assertEquals("getArtistInfo", infoMethod);
        SubsonicFragmentActivity context = activity.getActivity();
        MusicService service = MusicServiceFactory.getMusicService(context);
        assertNotNull(service.getArtistInfo("42", false, false, context, null));
        prefs.edit().putBoolean(Constants.PREFERENCES_KEY_BROWSE_TAGS + instance, true).commit();
        assertNull("A tag artist with the same ID has a separate cache",
                service.getArtistInfo("42", false, false, context, null));
    }

    @Test
    public void tagArtistShowsBiography() {
        assertEquals("Artist biography", loadHeader(true));
        assertEquals("getArtistInfo2", infoMethod);
    }

    @Test
    public void unsupportedArtistInfoKeepsFolderHeader() {
        unsupported = true;
        assertEquals("", loadHeader(false));
        assertEquals("getArtistInfo", infoMethod);
    }

    private String loadHeader(boolean tags) {
        prefs.edit().putBoolean(Constants.PREFERENCES_KEY_BROWSE_TAGS + instance, tags).commit();
        // Point startup requests at the fixture too, so no workers wait on the demo server.
        activity.launchActivity(null);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Bundle args = new Bundle();
            args.putString(Constants.INTENT_EXTRA_NAME_ID, "42");
            args.putString(Constants.INTENT_EXTRA_NAME_NAME, "Test artist");
            args.putBoolean(Constants.INTENT_EXTRA_NAME_ARTIST, true);
            fragment.setArguments(args);
            fragment.setPrimaryFragment(true);
            activity.getActivity().getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment).commitNow();
        });
        AtomicReference<String> result = new AtomicReference<>();
        long deadline = SystemClock.elapsedRealtime() + 30000;
        while (result.get() == null && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(50);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                EntryGridAdapter adapter = (EntryGridAdapter) fragment.getCurrentAdapter();
                if (adapter == null || adapter.getHeader() == null) return;
                View header = adapter.getHeader();
                if (header.findViewById(R.id.header_progress).getVisibility() == View.VISIBLE) return;
                TextView title = header.findViewById(R.id.select_album_title);
                TextView bio = header.findViewById(R.id.select_album_artist);
                if ("Test artist".contentEquals(title.getText())) {
                    result.set(bio.getVisibility() == View.VISIBLE ? bio.getText().toString() : "");
                }
            });
        }
        assertNotNull("Artist header did not finish loading", result.get());
        return result.get();
    }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket client = server.accept()) {
                client.setSoTimeout(3000);
                BufferedReader input = new BufferedReader(new InputStreamReader(client.getInputStream(),
                        StandardCharsets.US_ASCII));
                String line = input.readLine();
                if (line == null) continue;
                String path = Uri.parse(line.split(" ")[1]).getLastPathSegment();
                while ((line = input.readLine()) != null && !line.isEmpty()) {}
                // The app also checks the server root for redirects at startup.
                String body = path == null ? "" : response(path.replace(".view", ""));
                String status = body.startsWith("<error") ? "failed" : "ok";
                String xml = "<subsonic-response xmlns=\"http://subsonic.org/restapi\" version=\"1.16.1\""
                        + " status=\"" + status + "\">" + body + "</subsonic-response>";
                client.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\n"
                        + "Connection: close\r\nContent-Length: " + xml.length() + "\r\n\r\n" + xml)
                        .getBytes(StandardCharsets.US_ASCII));
            } catch (IOException e) {
                if (!server.isClosed()) throw new AssertionError(e);
            }
        }
    }

    private String response(String method) {
        switch (method) {
            case "getMusicDirectory":
                return "<directory id='42' name='Test artist'><child id='1' parent='42' isDir='true' title='Album'/></directory>";
            case "getArtist":
                return "<artist id='42' name='Test artist'><album id='1' name='Album' artist='Test artist'/></artist>";
            case "getArtistInfo":
            case "getArtistInfo2":
                infoMethod = method;
                if (unsupported) return "<error code='0' message='Unsupported'/>";
                String tag = method.equals("getArtistInfo") ? "artistInfo" : "artistInfo2";
                return "<" + tag + "><biography>Artist biography</biography></" + tag + ">";
            case "getLicense": return "<license valid='true'/>";
            default: return "";
        }
    }
}
