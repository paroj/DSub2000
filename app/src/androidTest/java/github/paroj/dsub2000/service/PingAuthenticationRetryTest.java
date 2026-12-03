package github.paroj.dsub2000.service;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.Util;

import static org.junit.Assert.assertTrue;

/**
 * A freshly configured server has no cached {@link github.paroj.dsub2000.domain.ServerInfo}, so the
 * first request uses the plain password. Servers that only accept token authentication still have
 * to work on the first test, which means the client has to retry once the error response revealed
 * the server version.
 */
public class PingAuthenticationRetryTest {
    private static final String ERROR_40 =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<subsonic-response xmlns=\"http://subsonic.org/restapi\" status=\"failed\""
                    + " version=\"1.16.1\">"
                    + "<error code=\"40\" message=\"Wrong username or password\"/>"
                    + "</subsonic-response>";
    private static final String OK =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<subsonic-response xmlns=\"http://subsonic.org/restapi\""
                    + " status=\"ok\" version=\"1.16.1\"/>";

    private Context context;
    private SharedPreferences prefs;
    private ServerSocket server;
    private ExecutorService executor;
    private int instance;
    private String cacheName;

    @Before
    public void setUp() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        prefs = Util.getPreferences(context);
        instance = 10000 + new Random().nextInt(50000);

        server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        server.setSoTimeout(5000);
        executor = Executors.newSingleThreadExecutor();

        prefs.edit()
                .putString(Constants.PREFERENCES_KEY_SERVER_URL + instance,
                        "http://127.0.0.1:" + server.getLocalPort())
                .putString(Constants.PREFERENCES_KEY_USERNAME + instance, "testuser")
                .putString(Constants.PREFERENCES_KEY_PASSWORD + instance, "secretpass")
                .putBoolean(Constants.PREFERENCES_KEY_ENCRYPTED_PASSWORD + instance, false)
                .putBoolean(Constants.PREFERENCES_KEY_SERVER_ALLOW_INSECURE + instance, true)
                .commit();

        cacheName = "server2-" + Util.getRestUrl(context, null, instance, false).hashCode() + ".ser";
    }

    @After
    public void tearDown() throws Exception {
        if (server != null) {
            server.close();
        }
        if (executor != null) {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
        if (prefs != null) {
            prefs.edit()
                    .remove(Constants.PREFERENCES_KEY_SERVER_URL + instance)
                    .remove(Constants.PREFERENCES_KEY_USERNAME + instance)
                    .remove(Constants.PREFERENCES_KEY_PASSWORD + instance)
                    .remove(Constants.PREFERENCES_KEY_ENCRYPTED_PASSWORD + instance)
                    .remove(Constants.PREFERENCES_KEY_SERVER_ALLOW_INSECURE + instance)
                    .commit();
        }
        if (cacheName != null) {
            new File(context.getCacheDir(), cacheName).delete();
        }
    }

    @Test
    public void firstPingRetriesWithTokenAfterPasswordWasRejected() throws Exception {
        Future<?> responses = executor.submit(() -> {
            try (Socket client = server.accept()) {
                String request = readRequestLine(client);
                assertTrue("First ping uses the plain password: " + request,
                        request.contains("&p=enc:"));
                respond(client, ERROR_40);
            }

            try (Socket client = server.accept()) {
                String request = readRequestLine(client);
                assertTrue("Retry uses token authentication: " + request,
                        request.contains("&s=") && request.contains("&t="));
                respond(client, OK);
            }
            return null;
        });

        MusicService service = MusicServiceFactory.getMusicService(context, true);
        service.setInstance(instance);
        try {
            service.ping(context, null);
        } finally {
            service.setInstance(null);
        }

        // Propagates any assertion failure from the fixture thread.
        responses.get(10, TimeUnit.SECONDS);
    }

    private static String readRequestLine(Socket client) throws IOException {
        BufferedReader input = new BufferedReader(new InputStreamReader(
                client.getInputStream(), StandardCharsets.US_ASCII));
        String requestLine = input.readLine();
        String line;
        while ((line = input.readLine()) != null && !line.isEmpty()) {
            // skip headers
        }
        return requestLine;
    }

    private static void respond(Socket client, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        client.getOutputStream().write(("HTTP/1.1 200 OK\r\n"
                + "Content-Type: text/xml; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        client.getOutputStream().write(bytes);
    }
}
